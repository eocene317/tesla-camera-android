package com.teslacamera.android.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.teslacamera.android.BuildConfig
import com.teslacamera.android.data.AppPreferences
import com.teslacamera.android.data.TeslaCamParser
import com.teslacamera.android.data.TeslaCamScanner
import com.teslacamera.android.export.EnqueueExportResult
import com.teslacamera.android.export.VideoExportManager
import com.teslacamera.android.model.AppReleaseInfo
import com.teslacamera.android.model.BitratePreset
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ClipType
import com.teslacamera.android.model.ExportEncodingConfig
import com.teslacamera.android.model.ExportSegmentSpec
import com.teslacamera.android.model.ExportTask
import com.teslacamera.android.model.ExportVideoCodec
import com.teslacamera.android.model.PlayerLayoutMode
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TrimMarker
import com.teslacamera.android.model.TrimSelection
import com.teslacamera.android.player.MultiCameraPlayerController
import com.teslacamera.android.player.PlaybackUiState
import com.teslacamera.android.update.AppUpdateChecker
import com.teslacamera.android.update.UpdateCheckResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val rootFolderName: String? = null,
    val allClips: List<TeslaClip> = emptyList(),
    val filterType: ClipType = ClipType.ALL,
    val selectedClip: TeslaClip? = null,
    val trimSelection: TrimSelection = TrimSelection(),
    val isScanning: Boolean = false,
    val scannedFileCount: Int = 0,
    val layoutMode: PlayerLayoutMode = PlayerLayoutMode.PIP,
    val exportDirUriString: String? = null,
    val exportDirLabel: String = AppPreferences.DEFAULT_EXPORT_LABEL,
    val preferredExportCamera: CameraAngle = CameraAngle.FRONT,
    val exportBitratePreset: BitratePreset = BitratePreset.MATCH_SOURCE,
    val exportCustomBitrateMbps: String = "4.0",
    val exportVideoCodec: ExportVideoCodec = ExportVideoCodec.H264,
    val ffmpegPath: String = "ffmpeg",
    val ffmpegSourceRoot: String = "",
    val ffmpegExportPath: String = "",
    val ffmpegCrf: String = "20",
    val isCheckingUpdate: Boolean = false,
    val availableUpdate: AppReleaseInfo? = null,
    val showUpdateDialog: Boolean = false,
    val snackbarMessage: String? = null,
) {
    val filteredClips: List<TeslaClip>
        get() = if (filterType == ClipType.ALL) {
            allClips
        } else {
            allClips.filter { it.type == filterType }
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefs = AppPreferences(appContext)
    private val scanner = TeslaCamScanner(appContext)

    val playerController = MultiCameraPlayerController(appContext, viewModelScope)
    private val exportManager = VideoExportManager(
        context = appContext,
        scope = viewModelScope,
        onExportActiveChanged = { active ->
            if (active) {
                playerController.suspendForExport()
            } else {
                playerController.resumeAfterExport()
            }
        },
    )

    private val _uiState = MutableStateFlow(
        MainUiState(
            exportDirUriString = prefs.exportTreeUri,
            exportDirLabel = prefs.exportDirLabel,
            preferredExportCamera = prefs.preferredExportCamera,
            exportBitratePreset = prefs.exportBitratePreset,
            exportCustomBitrateMbps = prefs.exportCustomBitrateMbps,
            exportVideoCodec = prefs.exportVideoCodec,
            ffmpegPath = prefs.ffmpegPath,
            ffmpegSourceRoot = prefs.ffmpegSourceRoot,
            ffmpegExportPath = prefs.ffmpegExportPath,
            ffmpegCrf = prefs.ffmpegCrf,
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val playbackState: StateFlow<PlaybackUiState> = playerController.state
    val exportTasks: StateFlow<List<ExportTask>> = exportManager.tasks

    init {
        restoreSavedDirectory()
        checkForUpdate(manual = false)
    }

    fun checkForUpdate(manual: Boolean) {
        if (_uiState.value.isCheckingUpdate) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdate = true) }
            when (val result = AppUpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val isIgnored = prefs.ignoredUpdateTag == result.release.tagName
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = result.release,
                            showUpdateDialog = manual || !isIgnored,
                        )
                    }
                }

                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = null,
                            snackbarMessage = if (manual) "当前已是最新版本 (v${result.currentVersion})" else it.snackbarMessage,
                        )
                    }
                }

                is UpdateCheckResult.Failed -> {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            snackbarMessage = if (manual) "检查更新失败：${result.message}" else it.snackbarMessage,
                        )
                    }
                }
            }
        }
    }

    fun openUpdateDialog() {
        val update = _uiState.value.availableUpdate
        if (update != null) {
            _uiState.update { it.copy(showUpdateDialog = true) }
        } else {
            checkForUpdate(manual = true)
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun ignoreCurrentUpdate() {
        val tag = _uiState.value.availableUpdate?.tagName
        if (tag != null) {
            prefs.ignoredUpdateTag = tag
        }
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    private fun restoreSavedDirectory() {
        val savedUriStr = prefs.teslaCamTreeUri ?: return
        val uri = runCatching { Uri.parse(savedUriStr) }.getOrNull() ?: return
        val hasPermission = appContext.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (hasPermission) {
            scanDirectory(uri)
        }
    }

    fun onTeslaCamDirectoryPicked(treeUri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        prefs.teslaCamTreeUri = treeUri.toString()
        scanDirectory(treeUri)
    }

    fun refreshCurrentDirectory() {
        val uriStr = prefs.teslaCamTreeUri
        if (uriStr == null) {
            showMessage("请先选择 TeslaCam 目录")
            return
        }
        scanDirectory(Uri.parse(uriStr))
    }

    private fun scanDirectory(treeUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            runCatching {
                scanner.scanTree(treeUri)
            }.onSuccess { result ->
                val currentSelectedId = _uiState.value.selectedClip?.id
                val nextSelected = result.clips.firstOrNull { it.id == currentSelectedId }
                    ?: result.clips.firstOrNull()

                _uiState.update {
                    it.copy(
                        rootFolderName = result.rootName,
                        allClips = result.clips,
                        selectedClip = nextSelected,
                        trimSelection = TrimSelection(),
                        isScanning = false,
                        scannedFileCount = result.scannedFileCount,
                        snackbarMessage = if (result.clips.isEmpty()) {
                            "未在该目录下找到 TeslaCam 视频片段"
                        } else {
                            "已加载 ${result.clips.size} 组视频片段"
                        },
                    )
                }
                playerController.loadClip(nextSelected)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        snackbarMessage = "扫描目录失败：${err.localizedMessage ?: "未知错误"}",
                    )
                }
            }
        }
    }

    fun selectFilter(type: ClipType) {
        _uiState.update { it.copy(filterType = type) }
    }

    fun selectClip(clip: TeslaClip) {
        if (_uiState.value.selectedClip?.id == clip.id) return
        // Preserve trimSelection so users can mark Start on one clip and End on another clip!
        _uiState.update { it.copy(selectedClip = clip) }
        playerController.loadClip(clip)
    }

    fun markTrimStartAtCurrentPosition() {
        val clip = _uiState.value.selectedClip ?: return
        val pos = playbackState.value.currentPositionMs.coerceAtLeast(0L)
        val newStart = TrimMarker(
            clipId = clip.id,
            clipTitle = clip.title,
            clipTimestampMs = clip.timestampMs,
            offsetMs = pos,
        )
        _uiState.update { state ->
            val currentEnd = state.trimSelection.end
            val keepEnd = when {
                currentEnd == null -> null
                currentEnd.clipId == clip.id && currentEnd.offsetMs <= pos + 500L -> null
                else -> currentEnd
            }
            val nextSelection = TrimSelection(start = newStart, end = keepEnd)
            val hint = if (nextSelection.isCrossClip && keepEnd != null) {
                "已设起点 ${TeslaCamParser.formatClockOnly(newStart.wallClockMs)}，已与终点形成跨片段拼接"
            } else {
                "已设起点 ${TeslaCamParser.formatClockOnly(newStart.wallClockMs)}，可在本片段或切换另一视频设终点"
            }
            state.copy(
                trimSelection = nextSelection,
                snackbarMessage = hint,
            )
        }
    }

    fun markTrimEndAtCurrentPosition() {
        val clip = _uiState.value.selectedClip ?: return
        val pos = playbackState.value.currentPositionMs.coerceAtLeast(0L)
        val newEnd = TrimMarker(
            clipId = clip.id,
            clipTitle = clip.title,
            clipTimestampMs = clip.timestampMs,
            offsetMs = pos,
        )
        _uiState.update { state ->
            val currentStart = state.trimSelection.start
            val keepStart = when {
                currentStart == null -> null
                currentStart.clipId == clip.id && pos <= currentStart.offsetMs + 500L -> null
                else -> currentStart
            }
            val nextSelection = TrimSelection(start = keepStart, end = newEnd)
            val hint = if (nextSelection.isCrossClip && keepStart != null) {
                "已设终点 ${TeslaCamParser.formatClockOnly(newEnd.wallClockMs)}，点「拼接导出」即可合并两个视频"
            } else {
                "已设终点 ${TeslaCamParser.formatClockOnly(newEnd.wallClockMs)}"
            }
            state.copy(
                trimSelection = nextSelection,
                snackbarMessage = hint,
            )
        }
    }

    fun updateSingleClipTrim(clip: TeslaClip, startMs: Long, endMs: Long?) {
        val safeStart = startMs.coerceAtLeast(0L)
        val startMarker = if (safeStart > 0L) {
            TrimMarker(clip.id, clip.title, clip.timestampMs, safeStart)
        } else {
            null
        }
        val endMarker = if (endMs != null) {
            TrimMarker(clip.id, clip.title, clip.timestampMs, endMs)
        } else {
            null
        }
        _uiState.update {
            it.copy(trimSelection = TrimSelection(start = startMarker, end = endMarker))
        }
    }

    fun clearTrimSelection() {
        _uiState.update { it.copy(trimSelection = TrimSelection()) }
    }

    fun toggleLayoutMode() {
        _uiState.update { state ->
            val next = if (state.layoutMode == PlayerLayoutMode.PIP) {
                PlayerLayoutMode.GRID
            } else {
                PlayerLayoutMode.PIP
            }
            state.copy(layoutMode = next)
        }
    }

    fun onExportDirectoryPicked(treeUri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val label = DocumentFile.fromTreeUri(appContext, treeUri)?.name ?: treeUri.lastPathSegment ?: "自定义目录"
        prefs.exportTreeUri = treeUri.toString()
        prefs.exportDirLabel = label
        _uiState.update {
            it.copy(
                exportDirUriString = treeUri.toString(),
                exportDirLabel = label,
            )
        }
    }

    fun resetExportDirectoryToDefault() {
        prefs.exportTreeUri = null
        prefs.exportDirLabel = AppPreferences.DEFAULT_EXPORT_LABEL
        _uiState.update {
            it.copy(
                exportDirUriString = null,
                exportDirLabel = AppPreferences.DEFAULT_EXPORT_LABEL,
            )
        }
    }

    fun setPreferredExportCamera(camera: CameraAngle) {
        prefs.preferredExportCamera = camera
        _uiState.update { it.copy(preferredExportCamera = camera) }
    }

    fun updateExportEncodingConfig(
        preset: BitratePreset,
        customBitrateText: String,
        codec: ExportVideoCodec,
    ) {
        prefs.exportBitratePreset = preset
        prefs.exportCustomBitrateMbps = customBitrateText
        prefs.exportVideoCodec = codec
        _uiState.update {
            it.copy(
                exportBitratePreset = preset,
                exportCustomBitrateMbps = customBitrateText,
                exportVideoCodec = codec,
            )
        }
    }

    fun updateFfmpegConfig(ffmpegPath: String, sourceRoot: String, exportPath: String, crf: String) {
        prefs.ffmpegPath = ffmpegPath
        prefs.ffmpegSourceRoot = sourceRoot
        prefs.ffmpegExportPath = exportPath
        prefs.ffmpegCrf = crf
        _uiState.update {
            it.copy(
                ffmpegPath = ffmpegPath,
                ffmpegSourceRoot = sourceRoot,
                ffmpegExportPath = exportPath,
                ffmpegCrf = crf,
            )
        }
    }

    fun startSegmentExport(
        segments: List<ExportSegmentSpec>,
        camera: CameraAngle,
        encodingConfig: ExportEncodingConfig,
    ): Boolean {
        if (segments.isEmpty()) {
            showMessage("所选片段中缺少「${camera.label}」视角视频")
            return false
        }
        setPreferredExportCamera(camera)

        val exportTreeUri = _uiState.value.exportDirUriString?.let { Uri.parse(it) }
        val result = exportManager.enqueueSegmentExport(
            segments = segments,
            camera = camera,
            encodingConfig = encodingConfig,
            exportTreeUri = exportTreeUri,
            exportDirLabel = _uiState.value.exportDirLabel,
        )
        return handleEnqueueResult(result, camera)
    }

    fun startRangeExport(
        clips: List<TeslaClip>,
        camera: CameraAngle,
        firstClipStartMs: Long,
        lastClipEndMs: Long?,
        encodingConfig: ExportEncodingConfig,
    ): Boolean {
        if (clips.isEmpty()) {
            showMessage("请先选择要导出的视频片段")
            return false
        }
        setPreferredExportCamera(camera)

        val exportTreeUri = _uiState.value.exportDirUriString?.let { Uri.parse(it) }
        val result = exportManager.enqueueRangeExport(
            clips = clips,
            camera = camera,
            firstClipStartMs = firstClipStartMs,
            lastClipEndMs = lastClipEndMs,
            encodingConfig = encodingConfig,
            exportTreeUri = exportTreeUri,
            exportDirLabel = _uiState.value.exportDirLabel,
        )
        return handleEnqueueResult(result, camera)
    }

    private fun handleEnqueueResult(
        result: EnqueueExportResult,
        camera: CameraAngle,
    ): Boolean = when (result) {
        is EnqueueExportResult.Started -> {
            showMessage("导出任务已开始（${result.task.rangeLabel}），请耐心等待")
            true
        }

        EnqueueExportResult.AlreadyExists -> {
            showMessage("相同区间的导出任务已存在")
            false
        }

        EnqueueExportResult.CameraMissing -> {
            showMessage("所选片段中缺少「${camera.label}」视角视频")
            false
        }

        EnqueueExportResult.InvalidRange -> {
            showMessage("裁剪区间过短，请确保结束时间晚于开始时间")
            false
        }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun onHostPaused() {
        playerController.pause()
    }

    override fun onCleared() {
        super.onCleared()
        playerController.release()
        exportManager.release()
    }
}
