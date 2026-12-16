package com.teslacamera.android.model

import android.net.Uri

enum class ClipType(val label: String) {
    ALL("所有"),
    SAVED("事件"),
    SENTRY("哨兵"),
    RECENT("记录仪"),
}

enum class CameraAngle(
    val label: String,
    val shortCode: String,
    val fileToken: String,
) {
    FRONT("前", "f", "front"),
    BACK("后", "b", "back"),
    LEFT("左", "l", "left_repeater"),
    RIGHT("右", "r", "right_repeater");

    companion object {
        fun fromShortCode(code: String?): CameraAngle =
            entries.firstOrNull { it.shortCode == code } ?: FRONT
    }
}

enum class PlayerLayoutMode(val label: String) {
    PIP("主视图 + 四角小窗"),
    GRID("2×2 四宫格"),
}

enum class ExportStatus(val label: String) {
    IN_PROGRESS("进行中"),
    SUCCESS("导出成功"),
    FAILED("导出失败"),
}

data class CameraFile(
    val uriString: String,
    val name: String,
    val relativePath: String,
) {
    fun toUri(): Uri = Uri.parse(uriString)
}

data class TeslaEvent(
    val timestampRaw: String,
    val timestampMs: Long,
    val city: String = "",
    val estLat: String = "",
    val estLon: String = "",
    val reason: String = "",
    val camera: String = "",
    val relativeDir: String = "",
)

data class TeslaClip(
    val id: String,
    val title: String,
    val timestampMs: Long,
    val type: ClipType,
    val relativeDir: String,
    val front: CameraFile? = null,
    val back: CameraFile? = null,
    val left: CameraFile? = null,
    val right: CameraFile? = null,
    val event: TeslaEvent? = null,
) {
    fun fileFor(camera: CameraAngle): CameraFile? = when (camera) {
        CameraAngle.FRONT -> front
        CameraAngle.BACK -> back
        CameraAngle.LEFT -> left
        CameraAngle.RIGHT -> right
    }

    fun availableCameras(): List<CameraAngle> =
        CameraAngle.entries.filter { fileFor(it) != null }

    fun firstAvailableCamera(preferred: CameraAngle = CameraAngle.FRONT): CameraAngle =
        if (fileFor(preferred) != null) preferred
        else availableCameras().firstOrNull() ?: CameraAngle.FRONT
}

data class TrimMarker(
    val clipId: String,
    val clipTitle: String,
    val clipTimestampMs: Long,
    val offsetMs: Long,
) {
    val wallClockMs: Long
        get() = clipTimestampMs + offsetMs
}

data class TrimSelection(
    val start: TrimMarker? = null,
    val end: TrimMarker? = null,
) {
    val hasAnyMark: Boolean
        get() = start != null || end != null

    val isCrossClip: Boolean
        get() = start != null && end != null && start.clipId != end.clipId

    fun startOffsetForClip(clipId: String): Long =
        if (start?.clipId == clipId) start.offsetMs else 0L

    fun endOffsetForClip(clipId: String): Long? =
        if (end?.clipId == clipId) end.offsetMs else null

    fun isCustomRangeForClip(clipId: String, durationMs: Long): Boolean {
        if (isCrossClip) return true
        val s = startOffsetForClip(clipId)
        val e = endOffsetForClip(clipId)
        val effectiveEnd = e ?: durationMs
        return s > 0L || (durationMs > 0L && effectiveEnd < durationMs)
    }
}

data class ExportSegmentSpec(
    val clip: TeslaClip,
    val file: CameraFile,
    val clipStartMs: Long = 0L,
    val clipEndMs: Long? = null,
)

data class WatermarkTimelineSegment(
    val outputStartMs: Long,
    val outputEndMs: Long,
    val wallClockStartMs: Long,
)

enum class BitratePreset(
    val id: String,
    val label: String,
    val mbps: Double?,
) {
    MATCH_SOURCE("match_source", "原片码率", null),
    LOW("low", "2 Mbps", 2.0),
    MEDIUM("medium", "4 Mbps", 4.0),
    HIGH("high", "8 Mbps", 8.0),
    CUSTOM("custom", "自定义", null);

    companion object {
        fun fromId(id: String?): BitratePreset =
            entries.firstOrNull { it.id == id } ?: MATCH_SOURCE
    }
}

enum class ExportVideoCodec(
    val id: String,
    val label: String,
    val mimeType: String,
    val ffmpegEncoder: String,
) {
    H264("h264", "H.264", "video/avc", "libx264"),
    H265("h265", "H.265", "video/hevc", "libx265");

    companion object {
        fun fromId(id: String?): ExportVideoCodec =
            entries.firstOrNull { it.id == id } ?: H264
    }
}

data class ExportEncodingConfig(
    val bitratePreset: BitratePreset = BitratePreset.MATCH_SOURCE,
    val customBitrateMbps: Double = 4.0,
    val codec: ExportVideoCodec = ExportVideoCodec.H264,
) {
    fun explicitBitrateBps(): Int? {
        val mbps = when (bitratePreset) {
            BitratePreset.MATCH_SOURCE -> null
            BitratePreset.CUSTOM -> customBitrateMbps
            else -> bitratePreset.mbps
        } ?: return null
        return (mbps.coerceIn(MIN_MBPS, MAX_MBPS) * 1_000_000.0).toInt()
    }

    fun summaryLabel(): String {
        val rateText = when (bitratePreset) {
            BitratePreset.MATCH_SOURCE -> "原片码率"
            BitratePreset.CUSTOM -> "${formatMbps(customBitrateMbps)} Mbps"
            else -> bitratePreset.label
        }
        return "$rateText · ${codec.label}"
    }

    companion object {
        const val MIN_MBPS = 0.5
        const val MAX_MBPS = 50.0

        fun parseCustomMbps(input: String): Double? {
            val value = input.trim().toDoubleOrNull() ?: return null
            if (value.isNaN() || value.isInfinite()) return null
            return value.takeIf { it in MIN_MBPS..MAX_MBPS }
        }

        fun formatMbps(value: Double): String =
            if (value % 1.0 == 0.0) value.toInt().toString() else String.format(java.util.Locale.US, "%.1f", value)
    }
}

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val publishedAt: String,
)

data class ExportTask(
    val id: String,
    val sourceKey: String,
    val fileName: String,
    val camera: CameraAngle,
    val rangeLabel: String = "",
    val encodingLabel: String = "",
    val exportDirLabel: String,
    val outputUriString: String? = null,
    val status: ExportStatus = ExportStatus.IN_PROGRESS,
    val progressPercent: Int = 0,
    val message: String = "",
)
