package com.teslacamera.android.data

import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.CameraFile
import com.teslacamera.android.model.ClipType
import com.teslacamera.android.model.ExportEncodingConfig
import com.teslacamera.android.model.ExportSegmentSpec
import com.teslacamera.android.model.ExportVideoCodec
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TeslaEvent
import com.teslacamera.android.model.TrimMarker
import com.teslacamera.android.model.WatermarkTimelineSegment
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ScannedEntry(
    val name: String,
    val uriString: String,
    val relativePath: String,
    val relativeDir: String,
)

/**
 * Pure Kotlin parser mirroring Mario34/tesla-camera's directory scanning,
 * clip grouping, timestamp formatting, and event.json association logic.
 */
object TeslaCamParser {

    private val videoFileRegex =
        Regex("""^(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2})-.+\.mp4$""", RegexOption.IGNORE_CASE)

    private val fileTimestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.US)

    private val titleFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy年MM月dd日 HH:mm:ss", Locale.CHINA)

    private val watermarkFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    private val clockOnlyFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    private val compactClockFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HHmmss", Locale.US)

    fun pathToType(path: String): ClipType = when {
        path.contains("SavedClips", ignoreCase = true) -> ClipType.SAVED
        path.contains("RecentClips", ignoreCase = true) -> ClipType.RECENT
        path.contains("SentryClips", ignoreCase = true) -> ClipType.SENTRY
        else -> ClipType.ALL
    }

    fun parseFileNameTimestamp(
        timePrefix: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long? = runCatching {
        LocalDateTime.parse(timePrefix, fileTimestampFormatter)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    }.getOrNull()

    fun formatTitle(
        timestampMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = Instant.ofEpochMilli(timestampMs)
        .atZone(zoneId)
        .format(titleFormatter)

    fun formatWatermarkTimestamp(
        timestampMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = Instant.ofEpochMilli(timestampMs)
        .atZone(zoneId)
        .format(watermarkFormatter)

    fun formatClockOnly(
        timestampMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = Instant.ofEpochMilli(timestampMs)
        .atZone(zoneId)
        .format(clockOnlyFormatter)

    fun findContiguousSessionClips(
        allClips: List<TeslaClip>,
        anchorClip: TeslaClip,
        camera: CameraAngle,
        maxGapMs: Long = 120_000L,
    ): List<TeslaClip> {
        val sameDirClips = allClips
            .filter { it.relativeDir == anchorClip.relativeDir && it.fileFor(camera) != null }
            .sortedBy { it.timestampMs }

        val anchorIndex = sameDirClips.indexOfFirst { it.id == anchorClip.id }
        if (anchorIndex < 0) return emptyList()

        var startIdx = anchorIndex
        while (startIdx > 0) {
            val gap = sameDirClips[startIdx].timestampMs - sameDirClips[startIdx - 1].timestampMs
            if (gap in 0L..maxGapMs) {
                startIdx--
            } else {
                break
            }
        }

        var endIdx = anchorIndex
        while (endIdx < sameDirClips.lastIndex) {
            val gap = sameDirClips[endIdx + 1].timestampMs - sameDirClips[endIdx].timestampMs
            if (gap in 0L..maxGapMs) {
                endIdx++
            } else {
                break
            }
        }

        return sameDirClips.subList(startIdx, endIdx + 1)
    }

    /**
     * Resolves an explicit Start marker (on clip A) and End marker (on clip B) into export segments.
     * - Same clip: trims [start.offsetMs, end.offsetMs].
     * - Two clips in the same contiguous session with start earlier than end: includes intermediate clips.
     * - Any other two clips (non-contiguous or different folders): stitches [startClip(start..end), endClip(0..end)].
     */
    fun resolveMarkedExportSegments(
        allClips: List<TeslaClip>,
        start: TrimMarker,
        end: TrimMarker,
        camera: CameraAngle,
    ): List<ExportSegmentSpec> {
        val startClip = allClips.firstOrNull { it.id == start.clipId } ?: return emptyList()
        val endClip = allClips.firstOrNull { it.id == end.clipId } ?: return emptyList()
        val startFile = startClip.fileFor(camera) ?: return emptyList()
        val endFile = endClip.fileFor(camera) ?: return emptyList()

        val safeStartOffset = start.offsetMs.coerceAtLeast(0L)
        val safeEndOffset = end.offsetMs.coerceAtLeast(0L)

        if (startClip.id == endClip.id) {
            return listOf(
                ExportSegmentSpec(
                    clip = startClip,
                    file = startFile,
                    clipStartMs = safeStartOffset,
                    clipEndMs = safeEndOffset,
                ),
            )
        }

        val contiguous = findContiguousSessionClips(allClips, startClip, camera)
        val startIdx = contiguous.indexOfFirst { it.id == startClip.id }
        val endIdx = contiguous.indexOfFirst { it.id == endClip.id }

        if (startIdx >= 0 && endIdx > startIdx) {
            val sub = contiguous.subList(startIdx, endIdx + 1)
            return sub.mapIndexed { idx, clip ->
                val file = clip.fileFor(camera) ?: return emptyList()
                ExportSegmentSpec(
                    clip = clip,
                    file = file,
                    clipStartMs = if (idx == 0) safeStartOffset else 0L,
                    clipEndMs = if (idx == sub.lastIndex) safeEndOffset else null,
                )
            }
        }

        // Non-contiguous or arbitrary two clips: stitch start clip tail + end clip head directly
        return listOf(
            ExportSegmentSpec(
                clip = startClip,
                file = startFile,
                clipStartMs = safeStartOffset,
                clipEndMs = null,
            ),
            ExportSegmentSpec(
                clip = endClip,
                file = endFile,
                clipStartMs = 0L,
                clipEndMs = safeEndOffset,
            ),
        )
    }

    fun resolveWatermarkWallClockMs(
        segments: List<WatermarkTimelineSegment>,
        presentationTimeUs: Long,
    ): Long {
        if (segments.isEmpty()) return 0L
        val outputMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
        val matched = segments.firstOrNull { outputMs < it.outputEndMs } ?: segments.last()
        val delta = (outputMs - matched.outputStartMs).coerceAtLeast(0L)
        return matched.wallClockStartMs + delta
    }

    fun buildExportFileName(
        baseFileName: String,
        startEpochMs: Long,
        endEpochMs: Long?,
        isTrimmed: Boolean,
        isMultiClip: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val normalized = if (baseFileName.endsWith(".mp4", ignoreCase = true)) {
            baseFileName
        } else {
            "$baseFileName.mp4"
        }
        if (!isTrimmed && !isMultiClip) return normalized

        val stem = normalized.removeSuffix(".mp4").removeSuffix(".MP4")
        val startTag = Instant.ofEpochMilli(startEpochMs).atZone(zoneId).format(compactClockFormatter)
        val endTag = if (endEpochMs != null && endEpochMs >= startEpochMs) {
            Instant.ofEpochMilli(endEpochMs).atZone(zoneId).format(compactClockFormatter)
        } else {
            "end"
        }
        return "${stem}_${startTag}-${endTag}.mp4"
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    fun parseEventJson(
        jsonText: String,
        relativeDir: String = "",
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TeslaEvent? = runCatching {
        val obj = JSONObject(jsonText)
        val rawTimestamp = obj.optString("timestamp", "").trim()
        val timestampMs = parseEventTimestamp(rawTimestamp, zoneId) ?: return null
        TeslaEvent(
            timestampRaw = rawTimestamp,
            timestampMs = timestampMs,
            city = obj.optString("city", ""),
            estLat = obj.optString("est_lat", ""),
            estLon = obj.optString("est_lon", ""),
            reason = obj.optString("reason", ""),
            camera = obj.optString("camera", ""),
            relativeDir = relativeDir,
        )
    }.getOrNull()

    fun parseEventTimestamp(
        raw: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (raw.isBlank()) return null
        val trimmed = raw.trim()
        runCatching { return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(trimmed).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(trimmed).toEpochMilli() }
        runCatching {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
        }
        runCatching {
            val normalized = trimmed.replace(' ', 'T')
            return LocalDateTime.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
        }
        return null
    }

    fun buildClips(
        entries: List<ScannedEntry>,
        events: List<TeslaEvent> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<TeslaClip> {
        val grouped = LinkedHashMap<String, MutableClipBuilder>()

        for (entry in entries) {
            val match = videoFileRegex.matchEntire(entry.name) ?: continue
            val timePrefix = match.groupValues[1]
            val timestampMs = parseFileNameTimestamp(timePrefix, zoneId) ?: continue
            val groupKey = "${entry.relativeDir}|$timePrefix"

            val builder = grouped.getOrPut(groupKey) {
                MutableClipBuilder(
                    id = groupKey,
                    title = formatTitle(timestampMs, zoneId),
                    timestampMs = timestampMs,
                    type = pathToType(entry.relativePath),
                    relativeDir = entry.relativeDir,
                )
            }

            val cameraFile = CameraFile(
                uriString = entry.uriString,
                name = entry.name,
                relativePath = entry.relativePath,
            )

            val lowerName = entry.name.lowercase(Locale.US)
            when {
                lowerName.contains(CameraAngle.FRONT.fileToken) -> builder.front = cameraFile
                lowerName.contains(CameraAngle.BACK.fileToken) -> builder.back = cameraFile
                lowerName.contains(CameraAngle.LEFT.fileToken) -> builder.left = cameraFile
                lowerName.contains(CameraAngle.RIGHT.fileToken) -> builder.right = cameraFile
            }
        }

        val sortedClips = grouped.values
            .map { it.build() }
            .filter { it.availableCameras().isNotEmpty() }
            .sortedBy { it.timestampMs }
            .toMutableList()

        if (events.isNotEmpty() && sortedClips.isNotEmpty()) {
            attachEvents(sortedClips, events)
        }

        return sortedClips.sortedByDescending { it.timestampMs }
    }

    /**
     * Associates parsed event.json entries to their corresponding TeslaClip.
     * Matches Mario34/tesla-camera semantics (clip immediately preceding event timestamp),
     * while preferring clips in the same relativeDir and supporting events inside the final clip.
     */
    private fun attachEvents(
        sortedAscClips: MutableList<TeslaClip>,
        events: List<TeslaEvent>,
    ) {
        val remainingEvents = events.sortedBy { it.timestampMs }.toMutableList()

        // Pass 1: Match events that have a specific relativeDir to clips in that same folder
        val iterator = remainingEvents.iterator()
        while (iterator.hasNext()) {
            val event = iterator.next()
            if (event.relativeDir.isBlank()) continue
            val dirIndices = sortedAscClips.indices.filter {
                sortedAscClips[it].relativeDir == event.relativeDir
            }
            if (dirIndices.isEmpty()) continue

            val matchedIndex = findBestClipIndexForEvent(sortedAscClips, dirIndices, event.timestampMs)
            if (matchedIndex != null) {
                sortedAscClips[matchedIndex] = sortedAscClips[matchedIndex].copy(event = event)
                iterator.remove()
            }
        }

        // Pass 2: Fallback global matching (matching Mario34/tesla-camera's original behavior)
        val allIndices = sortedAscClips.indices.toList()
        for (event in remainingEvents) {
            val matchedIndex = findBestClipIndexForEvent(sortedAscClips, allIndices, event.timestampMs)
            if (matchedIndex != null && sortedAscClips[matchedIndex].event == null) {
                sortedAscClips[matchedIndex] = sortedAscClips[matchedIndex].copy(event = event)
            }
        }
    }

    private fun findBestClipIndexForEvent(
        clips: List<TeslaClip>,
        candidateIndices: List<Int>,
        eventTimestampMs: Long,
    ): Int? {
        if (candidateIndices.isEmpty()) return null

        // Find first clip starting after eventTimestampMs -> attach to previous clip
        for (pos in candidateIndices.indices) {
            val clipIdx = candidateIndices[pos]
            if (clips[clipIdx].timestampMs > eventTimestampMs) {
                return if (pos > 0) candidateIndices[pos - 1] else null
            }
        }

        // If event occurred during the last clip (typically 60s Tesla segments, allow up to 120s)
        val lastIdx = candidateIndices.last()
        val deltaMs = eventTimestampMs - clips[lastIdx].timestampMs
        return if (deltaMs in 0L..120_000L) lastIdx else null
    }

    fun buildFfmpegCommand(
        ffmpegPath: String,
        sourceRoot: String,
        exportPath: String,
        clip: TeslaClip,
        camera: CameraAngle,
        trimStartMs: Long = 0L,
        trimEndMs: Long? = null,
        codec: ExportVideoCodec = ExportVideoCodec.H264,
        crf: Int? = null,
        bitrateMbps: Double? = null,
    ): String {
        val file = clip.fileFor(camera) ?: return ""
        val cleanFfmpeg = ffmpegPath.ifBlank { "ffmpeg" }
        val cleanRoot = sourceRoot.trimEnd('/')
        val cleanExport = exportPath.trimEnd('/')
        val inputPath = if (cleanRoot.isNotEmpty()) "$cleanRoot${file.relativePath}" else file.relativePath
        val safeStartMs = trimStartMs.coerceAtLeast(0L)
        val hasTrim = safeStartMs > 0L || (trimEndMs != null && trimEndMs > safeStartMs)
        val outputName = buildExportFileName(
            baseFileName = file.name,
            startEpochMs = clip.timestampMs + safeStartMs,
            endEpochMs = trimEndMs?.let { clip.timestampMs + it },
            isTrimmed = hasTrim,
            isMultiClip = false,
        )
        val outputPath = if (cleanExport.isNotEmpty()) "$cleanExport/$outputName" else outputName
        val startEpochSec = (clip.timestampMs + safeStartMs) / 1000L

        val trimArgs = buildString {
            if (safeStartMs > 0L) {
                append(" -ss ")
                append(String.format(Locale.US, "%.2f", safeStartMs / 1000.0))
            }
            if (trimEndMs != null && trimEndMs > safeStartMs) {
                val durationSec = (trimEndMs - safeStartMs) / 1000.0
                append(" -t ")
                append(String.format(Locale.US, "%.2f", durationSec))
            }
        }

        val rateArgs = buildString {
            if (crf != null || bitrateMbps != null || codec != ExportVideoCodec.H264) {
                append(" -c:v ")
                append(codec.ffmpegEncoder)
            }
            when {
                bitrateMbps != null -> {
                    append(" -b:v ")
                    append(ExportEncodingConfig.formatMbps(bitrateMbps))
                    append("M")
                }
                crf != null -> {
                    append(" -crf ")
                    append(crf.coerceIn(0, 51))
                }
            }
        }

        return "$cleanFfmpeg -y$trimArgs -i \"$inputPath\" -vf \"drawtext=fontsize=52:fontcolor=white:box=1:boxborderw=10:x=10:y=10:boxcolor=black@0.4:text='%{pts\\\\:localtime\\\\:$startEpochSec}'\"$rateArgs \"$outputPath\""
    }

    private class MutableClipBuilder(
        val id: String,
        val title: String,
        val timestampMs: Long,
        val type: ClipType,
        val relativeDir: String,
    ) {
        var front: CameraFile? = null
        var back: CameraFile? = null
        var left: CameraFile? = null
        var right: CameraFile? = null

        fun build(): TeslaClip = TeslaClip(
            id = id,
            title = title,
            timestampMs = timestampMs,
            type = type,
            relativeDir = relativeDir,
            front = front,
            back = back,
            left = left,
            right = right,
        )
    }
}
