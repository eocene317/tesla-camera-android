package com.teslacamera.android

import com.teslacamera.android.data.ScannedEntry
import com.teslacamera.android.data.TeslaCamParser
import com.teslacamera.android.model.BitratePreset
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ClipType
import com.teslacamera.android.model.ExportEncodingConfig
import com.teslacamera.android.model.ExportVideoCodec
import com.teslacamera.android.model.TrimMarker
import com.teslacamera.android.model.WatermarkTimelineSegment
import com.teslacamera.android.update.AppUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class TeslaCamParserTest {

    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun pathToType_classifiesAllTeslaFolders() {
        assertEquals(ClipType.SAVED, TeslaCamParser.pathToType("/SavedClips/2024-05-01_12-00-00/a.mp4"))
        assertEquals(ClipType.SENTRY, TeslaCamParser.pathToType("/SentryClips/2024-05-01_12-00-00/a.mp4"))
        assertEquals(ClipType.RECENT, TeslaCamParser.pathToType("/RecentClips/a.mp4"))
        assertEquals(ClipType.ALL, TeslaCamParser.pathToType("/OtherFolder/a.mp4"))
    }

    @Test
    fun buildClips_groupsFourCamerasAndSortsDescending() {
        val entries = listOf(
            ScannedEntry(
                name = "2024-05-01_12-30-00-front.mp4",
                uriString = "content://doc/1",
                relativePath = "/SentryClips/2024-05-01_12-31-00/2024-05-01_12-30-00-front.mp4",
                relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            ),
            ScannedEntry(
                name = "2024-05-01_12-30-00-back.mp4",
                uriString = "content://doc/2",
                relativePath = "/SentryClips/2024-05-01_12-31-00/2024-05-01_12-30-00-back.mp4",
                relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            ),
            ScannedEntry(
                name = "2024-05-01_12-30-00-left_repeater.mp4",
                uriString = "content://doc/3",
                relativePath = "/SentryClips/2024-05-01_12-31-00/2024-05-01_12-30-00-left_repeater.mp4",
                relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            ),
            ScannedEntry(
                name = "2024-05-01_12-30-00-right_repeater.mp4",
                uriString = "content://doc/4",
                relativePath = "/SentryClips/2024-05-01_12-31-00/2024-05-01_12-30-00-right_repeater.mp4",
                relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            ),
            ScannedEntry(
                name = "2024-05-01_12-31-00-front.mp4",
                uriString = "content://doc/5",
                relativePath = "/SentryClips/2024-05-01_12-31-00/2024-05-01_12-31-00-front.mp4",
                relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            ),
            // Non-matching file should be ignored
            ScannedEntry(
                name = "thumb.png",
                uriString = "content://doc/6",
                relativePath = "/SentryClips/2024-05-01_12-31-00/thumb.png",
                relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            ),
        )

        val eventJson = """
            {
              "timestamp": "2024-05-01T12:30:42",
              "city": "Shanghai",
              "est_lat": "31.2304",
              "est_lon": "121.4737",
              "reason": "sentry_aware_object_detection",
              "camera": "0"
            }
        """.trimIndent()
        val event = TeslaCamParser.parseEventJson(
            jsonText = eventJson,
            relativeDir = "/SentryClips/2024-05-01_12-31-00/",
            zoneId = shanghaiZone,
        )
        assertNotNull(event)

        val clips = TeslaCamParser.buildClips(entries, listOf(event!!), zoneId = shanghaiZone)
        assertEquals(2, clips.size)

        // Sorted newest first
        assertEquals("2024年05月01日 12:31:00", clips[0].title)
        assertNull(clips[0].event)

        val eventClip = clips[1]
        assertEquals("2024年05月01日 12:30:00", eventClip.title)
        assertEquals(ClipType.SENTRY, eventClip.type)
        assertEquals(4, eventClip.availableCameras().size)
        assertNotNull(eventClip.event)
        assertEquals("Shanghai", eventClip.event?.city)
        assertEquals("sentry_aware_object_detection", eventClip.event?.reason)
    }

    @Test
    fun buildClips_attachesEventInLastClipWindow() {
        val entries = listOf(
            ScannedEntry(
                name = "2024-05-01_15-00-00-front.mp4",
                uriString = "content://doc/10",
                relativePath = "/SavedClips/2024-05-01_15-00-00/2024-05-01_15-00-00-front.mp4",
                relativeDir = "/SavedClips/2024-05-01_15-00-00/",
            ),
        )
        val event = TeslaCamParser.parseEventJson(
            jsonText = """{"timestamp":"2024-05-01T15:00:35","reason":"user_interaction_honk"}""",
            relativeDir = "/SavedClips/2024-05-01_15-00-00/",
            zoneId = shanghaiZone,
        )
        val clips = TeslaCamParser.buildClips(entries, listOfNotNull(event), zoneId = shanghaiZone)
        assertEquals(1, clips.size)
        assertNotNull(clips[0].event)
        assertEquals("user_interaction_honk", clips[0].event?.reason)
    }

    @Test
    fun formatDuration_formatsMinutesAndZeroPaddedSeconds() {
        assertEquals("0:00", TeslaCamParser.formatDuration(0L))
        assertEquals("0:09", TeslaCamParser.formatDuration(9_000L))
        assertEquals("1:05", TeslaCamParser.formatDuration(65_000L))
    }

    @Test
    fun buildFfmpegCommand_containsLocaltimeDrawtext() {
        val entries = listOf(
            ScannedEntry(
                name = "2024-05-01_12-30-00-front.mp4",
                uriString = "content://doc/1",
                relativePath = "/SavedClips/2024-05-01_12-30-00/2024-05-01_12-30-00-front.mp4",
                relativeDir = "/SavedClips/2024-05-01_12-30-00/",
            ),
        )
        val clip = TeslaCamParser.buildClips(entries, zoneId = shanghaiZone).first()
        val cmd = TeslaCamParser.buildFfmpegCommand(
            ffmpegPath = "/usr/local/bin/ffmpeg",
            sourceRoot = "/Volumes/USB/TeslaCam",
            exportPath = "/Users/demo/Exports",
            clip = clip,
            camera = CameraAngle.FRONT,
        )
        assertTrue(cmd.contains("/usr/local/bin/ffmpeg"))
        assertTrue(cmd.contains("/Volumes/USB/TeslaCam/SavedClips/2024-05-01_12-30-00/2024-05-01_12-30-00-front.mp4"))
        assertTrue(cmd.contains("localtime"))
        assertTrue(cmd.contains("/Users/demo/Exports/2024-05-01_12-30-00-front.mp4"))
    }

    @Test
    fun buildFfmpegCommand_withTrim_addsSsDurationAndShiftedLocaltime() {
        val entries = listOf(
            ScannedEntry(
                name = "2024-05-01_12-30-00-front.mp4",
                uriString = "content://doc/1",
                relativePath = "/SavedClips/2024-05-01_12-30-00/2024-05-01_12-30-00-front.mp4",
                relativeDir = "/SavedClips/2024-05-01_12-30-00/",
            ),
        )
        val clip = TeslaCamParser.buildClips(entries, zoneId = shanghaiZone).first()
        val cmd = TeslaCamParser.buildFfmpegCommand(
            ffmpegPath = "ffmpeg",
            sourceRoot = "/USB/TeslaCam",
            exportPath = "/Exports",
            clip = clip,
            camera = CameraAngle.FRONT,
            trimStartMs = 15_000L,
            trimEndMs = 42_000L,
        )
        val expectedShiftedEpochSec = (clip.timestampMs + 15_000L) / 1000L
        assertTrue(cmd.contains("-ss 15.00"))
        assertTrue(cmd.contains("-t 27.00"))
        assertTrue(cmd.contains("localtime\\\\:$expectedShiftedEpochSec"))
        assertTrue(cmd.contains("_"))
    }

    @Test
    fun findContiguousSessionClips_groupsAdjacentClipsAndStopsAtGaps() {
        val entries = listOf(
            ScannedEntry("2024-05-01_12-29-00-front.mp4", "content://1", "/SavedClips/evt/2024-05-01_12-29-00-front.mp4", "/SavedClips/evt/"),
            ScannedEntry("2024-05-01_12-30-00-front.mp4", "content://2", "/SavedClips/evt/2024-05-01_12-30-00-front.mp4", "/SavedClips/evt/"),
            ScannedEntry("2024-05-01_12-31-00-front.mp4", "content://3", "/SavedClips/evt/2024-05-01_12-31-00-front.mp4", "/SavedClips/evt/"),
            // Large gap (10 minutes later) in same dir should not be merged
            ScannedEntry("2024-05-01_12-45-00-front.mp4", "content://4", "/SavedClips/evt/2024-05-01_12-45-00-front.mp4", "/SavedClips/evt/"),
        )
        val allClips = TeslaCamParser.buildClips(entries, zoneId = shanghaiZone)
        val anchor = allClips.first { it.title == "2024年05月01日 12:30:00" }
        val session = TeslaCamParser.findContiguousSessionClips(allClips, anchor, CameraAngle.FRONT)
        assertEquals(3, session.size)
        assertEquals("2024年05月01日 12:29:00", session[0].title)
        assertEquals("2024年05月01日 12:30:00", session[1].title)
        assertEquals("2024年05月01日 12:31:00", session[2].title)
    }

    @Test
    fun resolveWatermarkWallClockMs_tracksMultiClipTimelineAccurately() {
        val clip1Start = 1_700_000_000_000L
        val clip2Start = clip1Start + 60_000L
        val segments = listOf(
            // Clip 1 trimmed from +45s to +60s -> output 0..15s
            WatermarkTimelineSegment(
                outputStartMs = 0L,
                outputEndMs = 15_000L,
                wallClockStartMs = clip1Start + 45_000L,
            ),
            // Clip 2 trimmed from 0s to +20s -> output 15s..35s
            WatermarkTimelineSegment(
                outputStartMs = 15_000L,
                outputEndMs = 35_000L,
                wallClockStartMs = clip2Start,
            ),
        )
        assertEquals(
            clip1Start + 50_000L,
            TeslaCamParser.resolveWatermarkWallClockMs(segments, presentationTimeUs = 5_000_000L),
        )
        assertEquals(
            clip2Start + 10_000L,
            TeslaCamParser.resolveWatermarkWallClockMs(segments, presentationTimeUs = 25_000_000L),
        )
    }

    @Test
    fun buildExportFileName_appendsRangeTagWhenTrimmed() {
        val startMs = TeslaCamParser.parseFileNameTimestamp("2024-05-01_12-30-15", shanghaiZone)!!
        val endMs = TeslaCamParser.parseFileNameTimestamp("2024-05-01_12-30-42", shanghaiZone)!!

        assertEquals(
            "2024-05-01_12-30-00-front.mp4",
            TeslaCamParser.buildExportFileName(
                baseFileName = "2024-05-01_12-30-00-front.mp4",
                startEpochMs = startMs,
                endEpochMs = endMs,
                isTrimmed = false,
                isMultiClip = false,
                zoneId = shanghaiZone,
            ),
        )
        assertEquals(
            "2024-05-01_12-30-00-front_123015-123042.mp4",
            TeslaCamParser.buildExportFileName(
                baseFileName = "2024-05-01_12-30-00-front.mp4",
                startEpochMs = startMs,
                endEpochMs = endMs,
                isTrimmed = true,
                isMultiClip = false,
                zoneId = shanghaiZone,
            ),
        )
    }

    @Test
    fun resolveMarkedExportSegments_includesMiddleClipWhenContiguous() {
        val entries = listOf(
            ScannedEntry("2024-05-01_12-30-00-front.mp4", "content://1", "/SavedClips/evt/2024-05-01_12-30-00-front.mp4", "/SavedClips/evt/"),
            ScannedEntry("2024-05-01_12-31-00-front.mp4", "content://2", "/SavedClips/evt/2024-05-01_12-31-00-front.mp4", "/SavedClips/evt/"),
            ScannedEntry("2024-05-01_12-32-00-front.mp4", "content://3", "/SavedClips/evt/2024-05-01_12-32-00-front.mp4", "/SavedClips/evt/"),
        )
        val clips = TeslaCamParser.buildClips(entries, zoneId = shanghaiZone)
        val clipA = clips.first { it.title == "2024年05月01日 12:30:00" }
        val clipC = clips.first { it.title == "2024年05月01日 12:32:00" }

        val segments = TeslaCamParser.resolveMarkedExportSegments(
            allClips = clips,
            start = TrimMarker(clipA.id, clipA.title, clipA.timestampMs, 45_000L),
            end = TrimMarker(clipC.id, clipC.title, clipC.timestampMs, 15_000L),
            camera = CameraAngle.FRONT,
        )
        assertEquals(3, segments.size)
        assertEquals(45_000L, segments[0].clipStartMs)
        assertNull(segments[0].clipEndMs)
        assertEquals(0L, segments[1].clipStartMs)
        assertNull(segments[1].clipEndMs)
        assertEquals(0L, segments[2].clipStartMs)
        assertEquals(15_000L, segments[2].clipEndMs)
    }

    @Test
    fun resolveMarkedExportSegments_stitchesTwoNonContiguousClipsDirectly() {
        val entries = listOf(
            ScannedEntry("2024-05-01_09-30-00-front.mp4", "content://1", "/SentryClips/s1/2024-05-01_09-30-00-front.mp4", "/SentryClips/s1/"),
            ScannedEntry("2024-05-01_12-30-00-front.mp4", "content://2", "/SavedClips/e1/2024-05-01_12-30-00-front.mp4", "/SavedClips/e1/"),
        )
        val clips = TeslaCamParser.buildClips(entries, zoneId = shanghaiZone)
        val clipSentry = clips.first { it.title == "2024年05月01日 09:30:00" }
        val clipSaved = clips.first { it.title == "2024年05月01日 12:30:00" }

        val segments = TeslaCamParser.resolveMarkedExportSegments(
            allClips = clips,
            start = TrimMarker(clipSentry.id, clipSentry.title, clipSentry.timestampMs, 10_000L),
            end = TrimMarker(clipSaved.id, clipSaved.title, clipSaved.timestampMs, 25_000L),
            camera = CameraAngle.FRONT,
        )
        assertEquals(2, segments.size)
        assertEquals(clipSentry.id, segments[0].clip.id)
        assertEquals(10_000L, segments[0].clipStartMs)
        assertNull(segments[0].clipEndMs)
        assertEquals(clipSaved.id, segments[1].clip.id)
        assertEquals(0L, segments[1].clipStartMs)
        assertEquals(25_000L, segments[1].clipEndMs)
    }

    @Test
    fun exportEncodingConfig_parsesCustomBitrateAndComputesBps() {
        assertEquals(3.5, ExportEncodingConfig.parseCustomMbps("3.5")!!, 0.001)
        assertNull(ExportEncodingConfig.parseCustomMbps("0.1"))
        assertNull(ExportEncodingConfig.parseCustomMbps("80"))
        assertNull(ExportEncodingConfig.parseCustomMbps("abc"))

        val customConfig = ExportEncodingConfig(
            bitratePreset = BitratePreset.CUSTOM,
            customBitrateMbps = 3.5,
            codec = ExportVideoCodec.H265,
        )
        assertEquals(3_500_000, customConfig.explicitBitrateBps())
        assertEquals("3.5 Mbps · H.265", customConfig.summaryLabel())

        val matchSource = ExportEncodingConfig(bitratePreset = BitratePreset.MATCH_SOURCE)
        assertNull(matchSource.explicitBitrateBps())
    }

    @Test
    fun buildFfmpegCommand_supportsCrfAndCustomBitrate() {
        val entries = listOf(
            ScannedEntry(
                name = "2024-05-01_12-30-00-front.mp4",
                uriString = "content://doc/1",
                relativePath = "/SavedClips/2024-05-01_12-30-00/2024-05-01_12-30-00-front.mp4",
                relativeDir = "/SavedClips/2024-05-01_12-30-00/",
            ),
        )
        val clip = TeslaCamParser.buildClips(entries, zoneId = shanghaiZone).first()

        val crfCmd = TeslaCamParser.buildFfmpegCommand(
            ffmpegPath = "ffmpeg",
            sourceRoot = "/USB/TeslaCam",
            exportPath = "/Exports",
            clip = clip,
            camera = CameraAngle.FRONT,
            codec = ExportVideoCodec.H264,
            crf = 20,
        )
        assertTrue(crfCmd.contains("-c:v libx264 -crf 20"))

        val bitrateCmd = TeslaCamParser.buildFfmpegCommand(
            ffmpegPath = "ffmpeg",
            sourceRoot = "/USB/TeslaCam",
            exportPath = "/Exports",
            clip = clip,
            camera = CameraAngle.FRONT,
            codec = ExportVideoCodec.H265,
            bitrateMbps = 3.5,
        )
        assertTrue(bitrateCmd.contains("-c:v libx265 -b:v 3.5M"))
    }

    @Test
    fun appUpdateChecker_comparesSemverAndParsesReleaseJson() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.2.0", "1.1.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.10.0", "1.2.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.2.0", "1.2.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.1.9", "1.2.0"))

        val sampleJson = """
            {
              "tag_name": "v1.2.0",
              "name": "Tesla Camera Android v1.2.0",
              "body": "Custom bitrate & auto update",
              "html_url": "https://github.com/eocene317/tesla-camera-android/releases/tag/v1.2.0",
              "published_at": "2026-12-16T13:00:00Z",
              "assets": [
                {
                  "name": "tesla-camera-android-v1.2.0-release.apk",
                  "size": 13631488,
                  "browser_download_url": "https://github.com/eocene317/tesla-camera-android/releases/download/v1.2.0/tesla-camera-android-v1.2.0-release.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateChecker.parseLatestReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("v1.2.0", parsed?.tagName)
        assertEquals("1.2.0", parsed?.versionName)
        assertEquals("tesla-camera-android-v1.2.0-release.apk", parsed?.apkFileName)
        assertEquals("13.0 MB", AppUpdateChecker.formatFileSize(parsed!!.apkSizeBytes))
    }
}
