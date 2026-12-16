package com.teslacamera.android.export

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.MediaCodecInfo
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.teslacamera.android.data.TeslaCamParser
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ExportEncodingConfig
import com.teslacamera.android.model.ExportSegmentSpec
import com.teslacamera.android.model.ExportStatus
import com.teslacamera.android.model.ExportTask
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.WatermarkTimelineSegment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class EnqueueExportResult {
    data class Started(val task: ExportTask) : EnqueueExportResult()
    data object AlreadyExists : EnqueueExportResult()
    data object CameraMissing : EnqueueExportResult()
    data object InvalidRange : EnqueueExportResult()
}

private data class PendingExportRequest(
    val taskId: String,
    val segments: List<ExportSegmentSpec>,
    val encodingConfig: ExportEncodingConfig,
    val fileName: String,
    val exportTreeUri: Uri?,
    val exportDirLabel: String,
)

/**
 * Hardware-accelerated MP4 exporter using AndroidX Media3 Transformer + dynamic TextOverlay
 * to burn the real-time timestamp watermark into exported TeslaCam clips.
 * Supports both single-clip range trimming and multi-clip continuous concatenation.
 */
@OptIn(UnstableApi::class)
class VideoExportManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onExportActiveChanged: (Boolean) -> Unit = {},
) {
    private val appContext = context.applicationContext

    private val _tasks = MutableStateFlow<List<ExportTask>>(emptyList())
    val tasks: StateFlow<List<ExportTask>> = _tasks.asStateFlow()

    private val pendingQueue = ArrayDeque<PendingExportRequest>()
    private var workerJob: Job? = null
    private var activeTransformer: Transformer? = null

    init {
        ensureNotificationChannel()
    }

    /**
     * Enqueues a trimmed single-clip or concatenated multi-clip export with real-time timestamp watermark.
     *
     * @param clips Chronologically ordered list of 1 or more clips to export.
     * @param camera Selected camera angle (e.g. FRONT).
     * @param firstClipStartMs Trim start offset inside the first clip (>= 0).
     * @param lastClipEndMs Optional trim end offset inside the last clip (null = until end of clip).
     */
    fun enqueueRangeExport(
        clips: List<TeslaClip>,
        camera: CameraAngle,
        firstClipStartMs: Long,
        lastClipEndMs: Long?,
        encodingConfig: ExportEncodingConfig = ExportEncodingConfig(),
        exportTreeUri: Uri?,
        exportDirLabel: String,
    ): EnqueueExportResult {
        if (clips.isEmpty()) return EnqueueExportResult.CameraMissing
        val sortedClips = clips.sortedBy { it.timestampMs }
        val safeStartMs = firstClipStartMs.coerceAtLeast(0L)

        val segmentSpecs = sortedClips.mapIndexed { index, clip ->
            val file = clip.fileFor(camera) ?: return EnqueueExportResult.CameraMissing
            val segStart = if (index == 0) safeStartMs else 0L
            val segEnd = if (index == sortedClips.lastIndex) lastClipEndMs else null
            ExportSegmentSpec(
                clip = clip,
                file = file,
                clipStartMs = segStart,
                clipEndMs = segEnd,
            )
        }
        return enqueueSegmentExport(
            segments = segmentSpecs,
            camera = camera,
            encodingConfig = encodingConfig,
            exportTreeUri = exportTreeUri,
            exportDirLabel = exportDirLabel,
        )
    }

    /**
     * Enqueues an ordered list of ExportSegmentSpecs (preserving exact segment order),
     * supporting single-clip trim, contiguous multi-clip stitching, and arbitrary 2-clip stitching.
     */
    fun enqueueSegmentExport(
        segments: List<ExportSegmentSpec>,
        camera: CameraAngle,
        encodingConfig: ExportEncodingConfig = ExportEncodingConfig(),
        exportTreeUri: Uri?,
        exportDirLabel: String,
    ): EnqueueExportResult {
        if (segments.isEmpty()) return EnqueueExportResult.CameraMissing

        val normalizedSegments = segments.map { seg ->
            val safeStart = seg.clipStartMs.coerceAtLeast(0L)
            if (seg.clipEndMs != null && seg.clipEndMs <= safeStart + MIN_TRIM_DURATION_MS) {
                return EnqueueExportResult.InvalidRange
            }
            seg.copy(clipStartMs = safeStart)
        }

        val firstSeg = normalizedSegments.first()
        val lastSeg = normalizedSegments.last()
        val isMultiClip = normalizedSegments.size > 1
        val isTrimmed = firstSeg.clipStartMs > 0L || lastSeg.clipEndMs != null

        val startEpochMs = firstSeg.clip.timestampMs + firstSeg.clipStartMs
        val endEpochMs = lastSeg.clipEndMs?.let { lastSeg.clip.timestampMs + it }

        val outputFileName = TeslaCamParser.buildExportFileName(
            baseFileName = firstSeg.file.name,
            startEpochMs = startEpochMs,
            endEpochMs = endEpochMs,
            isTrimmed = isTrimmed,
            isMultiClip = isMultiClip,
        )

        val sourceKey = normalizedSegments.joinToString("|") {
            "${it.file.relativePath}:${it.clipStartMs}:${it.clipEndMs ?: -1L}"
        } + "@${encodingConfig.summaryLabel()}"
        val duplicate = _tasks.value.any {
            it.sourceKey == sourceKey && it.status != ExportStatus.FAILED
        }
        if (duplicate) {
            return EnqueueExportResult.AlreadyExists
        }

        val rangeLabel = buildString {
            append(TeslaCamParser.formatClockOnly(startEpochMs))
            append(" → ")
            if (endEpochMs != null) {
                append(TeslaCamParser.formatClockOnly(endEpochMs))
            } else {
                append(TeslaCamParser.formatClockOnly(lastSeg.clip.timestampMs + DEFAULT_CLIP_DURATION_MS))
            }
            if (isMultiClip) {
                append(" (${normalizedSegments.size}段拼接)")
            }
        }

        val taskId = UUID.randomUUID().toString()
        val task = ExportTask(
            id = taskId,
            sourceKey = sourceKey,
            fileName = outputFileName,
            camera = camera,
            rangeLabel = rangeLabel,
            encodingLabel = encodingConfig.summaryLabel(),
            exportDirLabel = exportDirLabel,
            status = ExportStatus.IN_PROGRESS,
            progressPercent = 0,
            message = "等待导出...",
        )
        _tasks.update { listOf(task) + it }

        pendingQueue.addLast(
            PendingExportRequest(
                taskId = taskId,
                segments = normalizedSegments,
                encodingConfig = encodingConfig,
                fileName = outputFileName,
                exportTreeUri = exportTreeUri,
                exportDirLabel = exportDirLabel,
            ),
        )
        startWorkerIfNeeded()
        return EnqueueExportResult.Started(task)
    }

    fun release() {
        workerJob?.cancel()
        activeTransformer?.cancel()
        activeTransformer = null
    }

    private fun startWorkerIfNeeded() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch(Dispatchers.Main) {
            onExportActiveChanged(true)
            try {
                while (pendingQueue.isNotEmpty() && isActive) {
                    val request = pendingQueue.removeFirst()
                    processRequest(request)
                }
            } finally {
                onExportActiveChanged(false)
            }
        }
    }

    private suspend fun processRequest(request: PendingExportRequest) {
        val tempFile = File(appContext.cacheDir, "tesla_export_${request.taskId}.mp4")
        try {
            updateTask(request.taskId) {
                it.copy(status = ExportStatus.IN_PROGRESS, message = "正在读取视频时长...")
            }

            val resolvedSegments = withContext(Dispatchers.IO) {
                measureAndNormalizeSegments(request.segments)
            }

            updateTask(request.taskId) {
                it.copy(message = "正在裁剪并烧录时间水印...")
            }

            runTransformer(request.taskId, resolvedSegments, request.encodingConfig, tempFile)

            updateTask(request.taskId) {
                it.copy(progressPercent = 98, message = "正在写入目标目录...")
            }

            val savedUri = withContext(Dispatchers.IO) {
                saveExportedFile(tempFile, request.fileName, request.exportTreeUri)
            }

            updateTask(request.taskId) {
                it.copy(
                    status = ExportStatus.SUCCESS,
                    progressPercent = 100,
                    outputUriString = savedUri.toString(),
                    message = "导出成功",
                )
            }
            sendNotification(
                title = "Tesla Camera 导出成功",
                body = "${request.exportDirLabel}/${request.fileName}",
            )
        } catch (t: Throwable) {
            val errorMsg = t.localizedMessage ?: "导出失败"
            updateTask(request.taskId) {
                it.copy(
                    status = ExportStatus.FAILED,
                    message = errorMsg,
                )
            }
            sendNotification(
                title = "Tesla Camera 导出失败",
                body = "${request.fileName}: $errorMsg",
            )
        } finally {
            withContext(Dispatchers.IO) {
                runCatching { if (tempFile.exists()) tempFile.delete() }
            }
            activeTransformer = null
        }
    }

    private data class ResolvedSegment(
        val spec: ExportSegmentSpec,
        val effectiveStartMs: Long,
        val effectiveEndMs: Long,
        val outputDurationMs: Long,
        val videoWidth: Int,
        val videoHeight: Int,
        val sourceBitrateBps: Int?,
    )

    private data class VideoMetadata(
        val durationMs: Long?,
        val width: Int,
        val height: Int,
        val bitrateBps: Int?,
    )

    private fun measureAndNormalizeSegments(specs: List<ExportSegmentSpec>): List<ResolvedSegment> {
        return specs.map { spec ->
            val meta = queryVideoMetadata(spec.file.toUri())
            val measuredDurationMs = meta.durationMs ?: DEFAULT_CLIP_DURATION_MS
            val safeStart = spec.clipStartMs.coerceIn(0L, (measuredDurationMs - MIN_TRIM_DURATION_MS).coerceAtLeast(0L))
            val safeEnd = (spec.clipEndMs ?: measuredDurationMs)
                .coerceIn((safeStart + MIN_TRIM_DURATION_MS).coerceAtMost(measuredDurationMs), measuredDurationMs)
            val outputDur = (safeEnd - safeStart).coerceAtLeast(1L)
            ResolvedSegment(
                spec = spec,
                effectiveStartMs = safeStart,
                effectiveEndMs = safeEnd,
                outputDurationMs = outputDur,
                videoWidth = meta.width,
                videoHeight = meta.height,
                sourceBitrateBps = meta.bitrateBps,
            )
        }
    }

    private fun queryVideoMetadata(uri: Uri): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
                ?.takeIf { it > 0 } ?: 1280
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
                ?.takeIf { it > 0 } ?: 960
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()
                ?.takeIf { it > 100_000 }
            VideoMetadata(
                durationMs = durationMs,
                width = width,
                height = height,
                bitrateBps = bitrateBps,
            )
        } catch (_: Throwable) {
            VideoMetadata(durationMs = null, width = 1280, height = 960, bitrateBps = null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun runTransformer(
        taskId: String,
        segments: List<ResolvedSegment>,
        encodingConfig: ExportEncodingConfig,
        outputFile: File,
    ) = withContext(Dispatchers.Main) {
        val timelineSegments = mutableListOf<WatermarkTimelineSegment>()
        var cumulativeOutputMs = 0L

        val editedItems = segments.map { seg ->
            val wallClockStart = seg.spec.clip.timestampMs + seg.effectiveStartMs
            timelineSegments.add(
                WatermarkTimelineSegment(
                    outputStartMs = cumulativeOutputMs,
                    outputEndMs = cumulativeOutputMs + seg.outputDurationMs,
                    wallClockStartMs = wallClockStart,
                ),
            )
            cumulativeOutputMs += seg.outputDurationMs

            val mediaItemBuilder = MediaItem.Builder().setUri(seg.spec.file.toUri())
            val needsClip = seg.effectiveStartMs > 0L || seg.spec.clipEndMs != null
            if (needsClip) {
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(seg.effectiveStartMs)
                    .setEndPositionMs(seg.effectiveEndMs)
                    .build()
                mediaItemBuilder.setClippingConfiguration(clipping)
            }

            EditedMediaItem.Builder(mediaItemBuilder.build())
                .setRemoveAudio(true)
                .build()
        }

        val referenceHeight = segments.firstOrNull()?.videoHeight ?: 960
        val watermarkTextSizePx = (referenceHeight * 0.044f).toInt().coerceIn(22, 60)
        val overlay: TextureOverlay = TimestampTextOverlay(
            timelineSegments = timelineSegments,
            textSizePx = watermarkTextSizePx,
        )
        val overlayEffect = OverlayEffect(listOf(overlay))
        val sequence = EditedMediaItemSequence.Builder(editedItems).build()
        val composition = Composition.Builder(sequence)
            .setEffects(Effects(/* audioProcessors= */ emptyList(), listOf(overlayEffect)))
            .build()

        val decoderFactory = DefaultDecoderFactory.Builder(appContext)
            .setEnableDecoderFallback(true)
            .build()
        val assetLoaderFactory = ExoPlayerAssetLoader.Factory(
            appContext,
            decoderFactory,
            androidx.media3.common.util.Clock.DEFAULT,
        )

        val targetBitrateBps = encodingConfig.explicitBitrateBps()
            ?: segments.firstOrNull()?.sourceBitrateBps?.coerceIn(MIN_BITRATE_BPS, MAX_BITRATE_BPS)
            ?: DEFAULT_MATCH_SOURCE_BITRATE_BPS

        val encoderSettings = VideoEncoderSettings.Builder()
            .setBitrate(targetBitrateBps)
            .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(appContext)
            .setRequestedVideoEncoderSettings(encoderSettings)
            .setEnableFallback(true)
            .build()

        val progressHolder = ProgressHolder()
        var progressJob: Job? = null

        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                val transformer = Transformer.Builder(appContext)
                    .setAssetLoaderFactory(assetLoaderFactory)
                    .setEncoderFactory(encoderFactory)
                    .setVideoMimeType(encodingConfig.codec.mimeType)
                    .addListener(
                        object : Transformer.Listener {
                            override fun onCompleted(
                                composition: Composition,
                                exportResult: ExportResult,
                            ) {
                                progressJob?.cancel()
                                if (continuation.isActive) {
                                    continuation.resume(Unit)
                                }
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                progressJob?.cancel()
                                if (continuation.isActive) {
                                    continuation.resumeWithException(exportException)
                                }
                            }
                        },
                    )
                    .build()

                activeTransformer = transformer
                transformer.start(composition, outputFile.absolutePath)

                progressJob = launch {
                    while (isActive) {
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            val pct = progressHolder.progress.coerceIn(0, 97)
                            updateTask(taskId) {
                                it.copy(
                                    progressPercent = pct,
                                    message = "正在导出，请等待 $pct%",
                                )
                            }
                        }
                        delay(250L)
                    }
                }

                continuation.invokeOnCancellation {
                    progressJob?.cancel()
                    transformer.cancel()
                }
            }
        } finally {
            progressJob?.cancel()
        }
    }

    private fun saveExportedFile(
        sourceFile: File,
        fileName: String,
        exportTreeUri: Uri?,
    ): Uri {
        val outputName = if (fileName.endsWith(".mp4", ignoreCase = true)) {
            fileName
        } else {
            "$fileName.mp4"
        }

        if (exportTreeUri != null) {
            val treeDir = DocumentFile.fromTreeUri(appContext, exportTreeUri)
                ?: error("无法访问所选导出目录，请重新选择")
            treeDir.findFile(outputName)?.delete()
            val targetDoc = treeDir.createFile("video/mp4", outputName)
                ?: error("无法在目标目录创建文件")
            appContext.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            } ?: error("无法打开目标文件写入流")
            return targetDoc.uri
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, outputName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/TeslaCamera",
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法写入系统媒体库")
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            } ?: error("无法打开媒体库写入流")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            return itemUri
        }

        val fallbackDir = File(
            appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
            "TeslaCamera",
        ).apply { mkdirs() }
        val fallbackFile = File(fallbackDir, outputName)
        sourceFile.copyTo(fallbackFile, overwrite = true)
        return Uri.fromFile(fallbackFile)
    }

    private fun updateTask(taskId: String, transform: (ExportTask) -> ExportTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    private fun ensureNotificationChannel() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "视频导出通知",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Tesla Camera 时间码视频导出状态通知"
        }
        manager.createNotificationChannel(channel)
    }

    private fun sendNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(appContext)
                .notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        }
    }

    /**
     * Renders a per-frame local timestamp watermark at top-left, resolving the exact wall-clock
     * time across clipped and concatenated timeline segments.
     */
    private class TimestampTextOverlay(
        private val timelineSegments: List<WatermarkTimelineSegment>,
        private val textSizePx: Int,
    ) : TextOverlay() {

        private val topLeftSettings = OverlaySettings.Builder()
            .setBackgroundFrameAnchor(-0.96f, 0.94f)
            .setOverlayFrameAnchor(-1f, 1f)
            .build()

        override fun getText(presentationTimeUs: Long): SpannableString {
            val wallClockMs = TeslaCamParser.resolveWatermarkWallClockMs(
                segments = timelineSegments,
                presentationTimeUs = presentationTimeUs,
            )
            val text = " ${TeslaCamParser.formatWatermarkTimestamp(wallClockMs)} "
            return SpannableString(text).apply {
                setSpan(
                    ForegroundColorSpan(Color.WHITE),
                    0,
                    length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                setSpan(
                    BackgroundColorSpan(Color.argb(153, 0, 0, 0)),
                    0,
                    length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                setSpan(
                    AbsoluteSizeSpan(textSizePx, /* dip= */ false),
                    0,
                    length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                setSpan(
                    TypefaceSpan("monospace"),
                    0,
                    length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
            topLeftSettings
    }

    companion object {
        private const val CHANNEL_ID = "tesla_camera_export"
        private const val DEFAULT_CLIP_DURATION_MS = 60_000L
        private const val MIN_TRIM_DURATION_MS = 500L
        private const val MIN_BITRATE_BPS = 500_000
        private const val MAX_BITRATE_BPS = 50_000_000
        private const val DEFAULT_MATCH_SOURCE_BITRATE_BPS = 4_000_000
    }
}
