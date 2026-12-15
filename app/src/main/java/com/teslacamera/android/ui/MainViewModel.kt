package com.teslacamera.android.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.teslacamera.android.data.AppPreferences
import com.teslacamera.android.data.TeslaCamScanner
import com.teslacamera.android.export.EnqueueExportResult
import com.teslacamera.android.export.VideoExportManager
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ClipType
import com.teslacamera.android.model.ExportTask
import com.teslacamera.android.model.PlayerLayoutMode
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TrimSelection
import com.teslacamera.android.player.MultiCameraPlayerController
import com.teslacamera.android.player.PlaybackUiState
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
    val ffmpegPath: String = "ffmpeg",
    val ffmpegSourceRoot: String = "",
    val ffmpegExportPath: String = "",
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
            ffmpegPath = prefs.ffmpegPath,
            ffmpegSourceRoot = prefs.ffmpegSourceRoot,
            ffmpegExportPath = prefs.ffmpegExportPath,
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val playbackState: StateFlow<PlaybackUiState> = playerController.state
    val exportTasks: StateFlow<List<ExportTask>> = exportManager.tasks

    init {
        restoreSavedDirectory()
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
        _uiState.update {
            it.copy(
                selectedClip = clip,
                trimSelection = TrimSelection(),
            )
        }
        playerController.loadClip(clip)
    }

    fun markTrimStartAtCurrentPosition() {
        val pos = playbackState.value.currentPositionMs.coerceAtLeast(0L)
        _uiState.update { state ->
            val currentEnd = state.trimSelection.endMs
            val nextEnd = if (currentEnd != null && currentEnd <= pos + 500L) null else currentEnd
            state.copy(trimSelection = TrimSelection(startMs = pos, endMs = nextEnd))
        }
    }

    fun markTrimEndAtCurrentPosition() {
        val pos = playbackState.value.currentPositionMs.coerceAtLeast(0L)
        _uiState.update { state ->
            val currentStart = state.trimSelection.startMs
            val nextStart = if (pos <= currentStart + 500L) 0L else currentStart
            state.copy(trimSelection = TrimSelection(startMs = nextStart, endMs = pos))
        }
    }

    fun updateTrimSelection(startMs: Long, endMs: Long?) {
        _uiState.update {
            it.copy(trimSelection = TrimSelection(startMs = startMs.coerceAtLeast(0L), endMs = endMs))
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

    fun updateFfmpegConfig(ffmpegPath: String, sourceRoot: String, exportPath: String) {
        prefs.ffmpegPath = ffmpegPath
        prefs.ffmpegSourceRoot = sourceRoot
        prefs.ffmpegExportPath = exportPath
        _uiState.update {
            it.copy(
                ffmpegPath = ffmpegPath,
                ffmpegSourceRoot = sourceRoot,
                ffmpegExportPath = exportPath,
            )
        }
    }

    fun startRangeExport(
        clips: List<TeslaClip>,
        camera: CameraAngle,
        firstClipStartMs: Long,
        lastClipEndMs: Long?,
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
            exportTreeUri = exportTreeUri,
            exportDirLabel = _uiState.value.exportDirLabel,
        )
        return when (result) {
            is EnqueueExportResult.Started -> {
                showMessage("区间导出任务已开始（${result.task.rangeLabel}），请耐心等待")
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
