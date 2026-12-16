package com.teslacamera.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslacamera.android.data.AppPreferences
import com.teslacamera.android.data.TeslaCamParser
import com.teslacamera.android.model.BitratePreset
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ExportEncodingConfig
import com.teslacamera.android.model.ExportSegmentSpec
import com.teslacamera.android.model.ExportStatus
import com.teslacamera.android.model.ExportTask
import com.teslacamera.android.model.ExportVideoCodec
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TrimSelection
import com.teslacamera.android.ui.theme.TeslaBorder
import com.teslacamera.android.ui.theme.TeslaDarkBackground
import com.teslacamera.android.ui.theme.TeslaDarkSurface
import com.teslacamera.android.ui.theme.TeslaDarkSurfaceVariant
import com.teslacamera.android.ui.theme.TeslaRed
import com.teslacamera.android.ui.theme.TeslaSuccess
import com.teslacamera.android.ui.theme.TeslaTextSecondary

private enum class NativeExportMode {
    MARKED_CROSS_CLIP,
    SINGLE_CLIP,
    SESSION_CONCAT,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportVideoDialog(
    clip: TeslaClip,
    allClips: List<TeslaClip>,
    initialCamera: CameraAngle,
    currentPositionMs: Long,
    clipDurationMs: Long,
    trimSelection: TrimSelection,
    initialBitratePreset: BitratePreset,
    initialCustomBitrateMbps: String,
    initialCodec: ExportVideoCodec,
    exportDirLabel: String,
    hasCustomExportDir: Boolean,
    ffmpegPath: String,
    ffmpegSourceRoot: String,
    ffmpegExportPath: String,
    ffmpegCrf: String,
    onUpdateSingleClipTrim: (TeslaClip, Long, Long?) -> Unit,
    onUpdateEncodingConfig: (BitratePreset, String, ExportVideoCodec) -> Unit,
    onPickExportDir: () -> Unit,
    onResetExportDir: () -> Unit,
    onConfirmSegmentExport: (
        segments: List<ExportSegmentSpec>,
        camera: CameraAngle,
        encodingConfig: ExportEncodingConfig,
    ) -> Unit,
    onConfirmNativeExport: (
        clips: List<TeslaClip>,
        camera: CameraAngle,
        firstClipStartMs: Long,
        lastClipEndMs: Long?,
        encodingConfig: ExportEncodingConfig,
    ) -> Unit,
    onUpdateFfmpegConfig: (String, String, String, String) -> Unit,
    onCopySuccess: () -> Unit,
    onDismiss: () -> Unit,
) {
    val effectiveDurationMs = clipDurationMs.takeIf { it > 1000L } ?: 60_000L

    var activeTab by remember { mutableIntStateOf(0) }
    var selectedCamera by remember(clip.id) {
        mutableStateOf(clip.firstAvailableCamera(initialCamera))
    }

    val hasMarkedCrossClip = trimSelection.isCrossClip &&
        trimSelection.start != null &&
        trimSelection.end != null

    // Contiguous clips in the same folder/session for optional session-concat mode
    val contiguousClips = remember(allClips, clip.id, selectedCamera) {
        TeslaCamParser.findContiguousSessionClips(allClips, clip, selectedCamera)
    }

    var exportMode by remember(clip.id, hasMarkedCrossClip) {
        mutableStateOf(
            if (hasMarkedCrossClip) NativeExportMode.MARKED_CROSS_CLIP else NativeExportMode.SINGLE_CLIP,
        )
    }

    // Cross-clip marked offsets (editable in dialog)
    var markedStartOffsetMs by remember(trimSelection.start) {
        mutableFloatStateOf((trimSelection.start?.offsetMs ?: 0L).coerceIn(0L, 59_000L).toFloat())
    }
    var markedEndOffsetMs by remember(trimSelection.end) {
        mutableFloatStateOf((trimSelection.end?.offsetMs ?: 60_000L).coerceIn(1_000L, 60_000L).toFloat())
    }

    val resolvedMarkedSegments = remember(
        allClips,
        trimSelection,
        selectedCamera,
        markedStartOffsetMs,
        markedEndOffsetMs,
    ) {
        val s = trimSelection.start
        val e = trimSelection.end
        if (s != null && e != null && s.clipId != e.clipId) {
            TeslaCamParser.resolveMarkedExportSegments(
                allClips = allClips,
                start = s.copy(offsetMs = markedStartOffsetMs.toLong()),
                end = e.copy(offsetMs = markedEndOffsetMs.toLong()),
                camera = selectedCamera,
            )
        } else {
            emptyList()
        }
    }

    // Single-clip range state (in ms)
    var singleRange by remember(clip.id, effectiveDurationMs, trimSelection) {
        val start = trimSelection.startOffsetForClip(clip.id).coerceIn(0L, effectiveDurationMs - 500L)
        val end = (trimSelection.endOffsetForClip(clip.id) ?: effectiveDurationMs)
            .coerceIn(start + 500L, effectiveDurationMs)
        mutableStateOf(start.toFloat()..end.toFloat())
    }

    val anchorIndex = remember(contiguousClips, clip.id) {
        contiguousClips.indexOfFirst { it.id == clip.id }.coerceAtLeast(0)
    }
    var startClipIndex by remember(contiguousClips, anchorIndex) { mutableIntStateOf(anchorIndex) }
    var endClipIndex by remember(contiguousClips, anchorIndex) {
        mutableIntStateOf((anchorIndex + 1).coerceAtMost((contiguousClips.size - 1).coerceAtLeast(0)))
    }
    var multiStartOffsetMs by remember(clip.id) {
        mutableFloatStateOf(trimSelection.startOffsetForClip(clip.id).coerceIn(0L, 59_000L).toFloat())
    }
    var multiEndOffsetMs by remember(clip.id) {
        mutableFloatStateOf(60_000f)
    }

    LaunchedEffect(contiguousClips.size) {
        if (contiguousClips.size < 2 && exportMode == NativeExportMode.SESSION_CONCAT) {
            exportMode = if (hasMarkedCrossClip) NativeExportMode.MARKED_CROSS_CLIP else NativeExportMode.SINGLE_CLIP
        } else if (contiguousClips.size >= 2) {
            startClipIndex = startClipIndex.coerceIn(0, contiguousClips.lastIndex)
            endClipIndex = endClipIndex.coerceIn(startClipIndex, contiguousClips.lastIndex)
        }
    }

    var localFfmpegPath by remember(ffmpegPath) { mutableStateOf(ffmpegPath) }
    var localSourceRoot by remember(ffmpegSourceRoot) { mutableStateOf(ffmpegSourceRoot) }
    var localExportPath by remember(ffmpegExportPath) { mutableStateOf(ffmpegExportPath) }
    var localFfmpegCrf by remember(ffmpegCrf) { mutableStateOf(ffmpegCrf) }

    var selectedBitratePreset by remember(initialBitratePreset) { mutableStateOf(initialBitratePreset) }
    var customBitrateText by remember(initialCustomBitrateMbps) { mutableStateOf(initialCustomBitrateMbps) }
    var selectedCodec by remember(initialCodec) { mutableStateOf(initialCodec) }

    val parsedCustomMbps = ExportEncodingConfig.parseCustomMbps(customBitrateText)
    val isCustomBitrateInvalid = selectedBitratePreset == BitratePreset.CUSTOM && parsedCustomMbps == null

    val currentEncodingConfig = ExportEncodingConfig(
        bitratePreset = selectedBitratePreset,
        customBitrateMbps = parsedCustomMbps ?: 4.0,
        codec = selectedCodec,
    )
    val clipboard = LocalClipboardManager.current

    val singleStartMs = singleRange.start.toLong().coerceAtLeast(0L)
    val singleEndMs = singleRange.endInclusive.toLong().coerceAtMost(effectiveDurationMs)
    val singleIsFullClip = singleStartMs == 0L && singleEndMs >= effectiveDurationMs - 250L

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TeslaDarkSurface,
        title = {
            Text(
                text = if (exportMode == NativeExportMode.MARKED_CROSS_CLIP && activeTab == 0) {
                    "跨片段拼接导出 MP4"
                } else {
                    "导出带时间码 MP4"
                },
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TabRow(
                    selectedTabIndex = activeTab,
                    containerColor = TeslaDarkSurface,
                    contentColor = Color.White,
                ) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        text = { Text("原生导出", fontSize = 13.sp) },
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        text = { Text("FFmpeg 命令", fontSize = 13.sp) },
                    )
                }

                // Shared camera selector
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "相机视角",
                        color = TeslaTextSecondary,
                        fontSize = 12.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CameraAngle.entries.forEach { angle ->
                            val enabled = if (exportMode == NativeExportMode.MARKED_CROSS_CLIP) {
                                val sClip = allClips.firstOrNull { it.id == trimSelection.start?.clipId }
                                val eClip = allClips.firstOrNull { it.id == trimSelection.end?.clipId }
                                sClip?.fileFor(angle) != null && eClip?.fileFor(angle) != null
                            } else {
                                clip.fileFor(angle) != null
                            }
                            FilterChip(
                                selected = selectedCamera == angle,
                                onClick = { selectedCamera = angle },
                                enabled = enabled,
                                label = { Text(angle.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TeslaRed,
                                    selectedLabelColor = Color.White,
                                ),
                            )
                        }
                    }
                }

                if (activeTab == 0) {
                    // Export mode switcher chips
                    if (hasMarkedCrossClip || contiguousClips.size >= 2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (hasMarkedCrossClip) {
                                FilterChip(
                                    selected = exportMode == NativeExportMode.MARKED_CROSS_CLIP,
                                    onClick = { exportMode = NativeExportMode.MARKED_CROSS_CLIP },
                                    label = { Text("已标记拼接", fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF1D4ED8),
                                        selectedLabelColor = Color.White,
                                    ),
                                )
                            }
                            FilterChip(
                                selected = exportMode == NativeExportMode.SINGLE_CLIP,
                                onClick = { exportMode = NativeExportMode.SINGLE_CLIP },
                                label = { Text("当前片段", fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF1D4ED8),
                                    selectedLabelColor = Color.White,
                                ),
                            )
                            if (contiguousClips.size >= 2 && !hasMarkedCrossClip) {
                                FilterChip(
                                    selected = exportMode == NativeExportMode.SESSION_CONCAT,
                                    onClick = { exportMode = NativeExportMode.SESSION_CONCAT },
                                    label = { Text("同事件拼接 (${contiguousClips.size}段)", fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF1D4ED8),
                                        selectedLabelColor = Color.White,
                                    ),
                                )
                            }
                        }
                    }

                    when (exportMode) {
                        NativeExportMode.MARKED_CROSS_CLIP -> {
                            val startMark = trimSelection.start!!
                            val endMark = trimSelection.end!!
                            val startWall = startMark.clipTimestampMs + markedStartOffsetMs.toLong()
                            val endWall = endMark.clipTimestampMs + markedEndOffsetMs.toLong()

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = TeslaDarkBackground,
                                border = BorderStroke(1.dp, Color(0xFF1D4ED8)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = if (resolvedMarkedSegments.isEmpty()) {
                                            "所选视角「${selectedCamera.label}」在部分标记片段中缺失"
                                        } else {
                                            "共 ${resolvedMarkedSegments.size} 段拼接 · ${TeslaCamParser.formatClockOnly(startWall)} → ${TeslaCamParser.formatClockOnly(endWall)}"
                                        },
                                        color = if (resolvedMarkedSegments.isEmpty()) Color(0xFFEF4444) else Color.White,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                    )

                                    Column {
                                        Text(
                                            text = "起点视频：${startMark.clipTitle}",
                                            color = Color(0xFF93C5FD),
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = "起点偏移：+${TeslaCamParser.formatDuration(markedStartOffsetMs.toLong())} (${TeslaCamParser.formatClockOnly(startWall)})",
                                            color = TeslaTextSecondary,
                                            fontSize = 11.sp,
                                        )
                                        Slider(
                                            value = markedStartOffsetMs,
                                            onValueChange = { markedStartOffsetMs = it },
                                            valueRange = 0f..59_000f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = Color(0xFF3B82F6),
                                                activeTrackColor = Color(0xFF3B82F6),
                                                inactiveTrackColor = TeslaDarkSurfaceVariant,
                                            ),
                                        )
                                    }

                                    if (resolvedMarkedSegments.size > 2) {
                                        Text(
                                            text = "自动包含中间连续片段：${resolvedMarkedSegments.size - 2} 段（完整保留）",
                                            color = TeslaTextSecondary,
                                            fontSize = 11.sp,
                                        )
                                    }

                                    Column {
                                        Text(
                                            text = "终点视频：${endMark.clipTitle}",
                                            color = Color(0xFF67E8F9),
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = "终点偏移：+${TeslaCamParser.formatDuration(markedEndOffsetMs.toLong())} (${TeslaCamParser.formatClockOnly(endWall)})",
                                            color = TeslaTextSecondary,
                                            fontSize = 11.sp,
                                        )
                                        Slider(
                                            value = markedEndOffsetMs,
                                            onValueChange = { markedEndOffsetMs = it },
                                            valueRange = 1_000f..60_000f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = Color(0xFF06B6D4),
                                                activeTrackColor = Color(0xFF06B6D4),
                                                inactiveTrackColor = TeslaDarkSurfaceVariant,
                                            ),
                                        )
                                    }
                                }
                            }
                        }

                        NativeExportMode.SINGLE_CLIP -> {
                            val startWallClock = TeslaCamParser.formatClockOnly(clip.timestampMs + singleStartMs)
                            val endWallClock = TeslaCamParser.formatClockOnly(clip.timestampMs + singleEndMs)
                            val rangeDurationSec = ((singleEndMs - singleStartMs).coerceAtLeast(0L) / 1000L)

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = TeslaDarkBackground,
                                border = BorderStroke(1.dp, TeslaBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "时间区间",
                                            color = TeslaTextSecondary,
                                            fontSize = 12.sp,
                                        )
                                        Text(
                                            text = "$startWallClock ~ $endWallClock (${rangeDurationSec}s)",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }

                                    RangeSlider(
                                        value = singleRange,
                                        onValueChange = { updated ->
                                            val minGap = 500f
                                            val clampedStart = updated.start.coerceIn(0f, effectiveDurationMs - minGap)
                                            val clampedEnd = updated.endInclusive.coerceIn(clampedStart + minGap, effectiveDurationMs.toFloat())
                                            singleRange = clampedStart..clampedEnd
                                        },
                                        onValueChangeFinished = {
                                            val newStart = singleRange.start.toLong()
                                            val newEnd = singleRange.endInclusive.toLong()
                                            onUpdateSingleClipTrim(
                                                clip,
                                                newStart,
                                                if (newEnd >= effectiveDurationMs - 250L) null else newEnd,
                                            )
                                        },
                                        valueRange = 0f..effectiveDurationMs.toFloat(),
                                        colors = SliderDefaults.colors(
                                            thumbColor = TeslaRed,
                                            activeTrackColor = TeslaRed,
                                            inactiveTrackColor = TeslaDarkSurfaceVariant,
                                        ),
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val pos = currentPositionMs.coerceIn(0L, effectiveDurationMs - 500L)
                                                val newEnd = singleEndMs.coerceAtLeast(pos + 500L).coerceAtMost(effectiveDurationMs)
                                                singleRange = pos.toFloat()..newEnd.toFloat()
                                                onUpdateSingleClipTrim(clip, pos, if (newEnd >= effectiveDurationMs - 250L) null else newEnd)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("起点=当前", fontSize = 11.sp, maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val pos = currentPositionMs.coerceIn(500L, effectiveDurationMs)
                                                val newStart = singleStartMs.coerceAtMost(pos - 500L).coerceAtLeast(0L)
                                                singleRange = newStart.toFloat()..pos.toFloat()
                                                onUpdateSingleClipTrim(clip, newStart, pos)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("终点=当前", fontSize = 11.sp, maxLines = 1)
                                        }
                                        TextButton(
                                            onClick = {
                                                singleRange = 0f..effectiveDurationMs.toFloat()
                                                onUpdateSingleClipTrim(clip, 0L, null)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        ) {
                                            Text("整段", fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        NativeExportMode.SESSION_CONCAT -> {
                            val safeStartIdx = startClipIndex.coerceIn(0, contiguousClips.lastIndex)
                            val safeEndIdx = endClipIndex.coerceIn(safeStartIdx, contiguousClips.lastIndex)
                            val startClip = contiguousClips[safeStartIdx]
                            val endClip = contiguousClips[safeEndIdx]
                            val selectedCount = safeEndIdx - safeStartIdx + 1

                            val startEpoch = startClip.timestampMs + multiStartOffsetMs.toLong()
                            val endEpoch = endClip.timestampMs + multiEndOffsetMs.toLong()
                            val approxSeconds = ((endEpoch - startEpoch).coerceAtLeast(0L) / 1000L)

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = TeslaDarkBackground,
                                border = BorderStroke(1.dp, TeslaBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "已选 $selectedCount 段连续片段 · ${TeslaCamParser.formatClockOnly(startEpoch)} ~ ${TeslaCamParser.formatClockOnly(endEpoch)} (约 ${approxSeconds}s)",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                    )

                                    ClipIndexDropdown(
                                        label = "起始片段",
                                        clips = contiguousClips,
                                        selectedIndex = safeStartIdx,
                                        onSelect = { idx ->
                                            startClipIndex = idx
                                            if (endClipIndex < idx) endClipIndex = idx
                                        },
                                    )

                                    Column {
                                        Text(
                                            text = "首段起点偏移：+${TeslaCamParser.formatDuration(multiStartOffsetMs.toLong())} (${TeslaCamParser.formatClockOnly(startEpoch)})",
                                            color = TeslaTextSecondary,
                                            fontSize = 11.sp,
                                        )
                                        Slider(
                                            value = multiStartOffsetMs,
                                            onValueChange = { multiStartOffsetMs = it },
                                            valueRange = 0f..59_000f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = TeslaRed,
                                                activeTrackColor = TeslaRed,
                                                inactiveTrackColor = TeslaDarkSurfaceVariant,
                                            ),
                                        )
                                    }

                                    ClipIndexDropdown(
                                        label = "结束片段",
                                        clips = contiguousClips,
                                        selectedIndex = safeEndIdx,
                                        minIndex = safeStartIdx,
                                        onSelect = { idx -> endClipIndex = idx },
                                    )

                                    Column {
                                        val endIsFull = multiEndOffsetMs >= 59_500f
                                        Text(
                                            text = if (endIsFull) {
                                                "末段结束偏移：到片段结尾"
                                            } else {
                                                "末段结束偏移：+${TeslaCamParser.formatDuration(multiEndOffsetMs.toLong())} (${TeslaCamParser.formatClockOnly(endEpoch)})"
                                            },
                                            color = TeslaTextSecondary,
                                            fontSize = 11.sp,
                                        )
                                        Slider(
                                            value = multiEndOffsetMs,
                                            onValueChange = { multiEndOffsetMs = it },
                                            valueRange = 1_000f..60_000f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = TeslaRed,
                                                activeTrackColor = TeslaRed,
                                                inactiveTrackColor = TeslaDarkSurfaceVariant,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bitrate & Codec settings section
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = TeslaDarkBackground,
                        border = BorderStroke(1.dp, TeslaBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "导出码率 (VBR)",
                                    color = TeslaTextSecondary,
                                    fontSize = 12.sp,
                                )
                                Text(
                                    text = currentEncodingConfig.summaryLabel(),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                BitratePreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = selectedBitratePreset == preset,
                                        onClick = {
                                            selectedBitratePreset = preset
                                            onUpdateEncodingConfig(preset, customBitrateText, selectedCodec)
                                        },
                                        label = { Text(preset.label, fontSize = 11.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = TeslaRed,
                                            selectedLabelColor = Color.White,
                                        ),
                                    )
                                }
                            }

                            if (selectedBitratePreset == BitratePreset.CUSTOM) {
                                OutlinedTextField(
                                    value = customBitrateText,
                                    onValueChange = { raw ->
                                        val filtered = raw.filter { it.isDigit() || it == '.' }
                                        customBitrateText = filtered
                                        onUpdateEncodingConfig(selectedBitratePreset, filtered, selectedCodec)
                                    },
                                    label = { Text("自定义码率 (Mbps)", fontSize = 11.sp) },
                                    placeholder = { Text("例如 3.5（范围 0.5 ~ 50）", fontSize = 11.sp) },
                                    suffix = { Text("Mbps", fontSize = 12.sp, color = TeslaTextSecondary) },
                                    isError = isCustomBitrateInvalid,
                                    supportingText = {
                                        if (isCustomBitrateInvalid) {
                                            Text(
                                                text = "请输入 0.5 ~ 50.0 之间的数字",
                                                color = Color(0xFFEF4444),
                                                fontSize = 11.sp,
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "编码格式",
                                    color = TeslaTextSecondary,
                                    fontSize = 12.sp,
                                )
                                ExportVideoCodec.entries.forEach { codec ->
                                    FilterChip(
                                        selected = selectedCodec == codec,
                                        onClick = {
                                            selectedCodec = codec
                                            onUpdateEncodingConfig(selectedBitratePreset, customBitrateText, codec)
                                        },
                                        label = { Text(codec.label, fontSize = 11.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(0xFF1D4ED8),
                                            selectedLabelColor = Color.White,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    // Output folder section
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "导出文件目录",
                            color = TeslaTextSecondary,
                            fontSize = 12.sp,
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = TeslaDarkBackground,
                            border = BorderStroke(1.dp, TeslaBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = TeslaTextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = exportDirLabel,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onPickExportDir) {
                                Text("选择目录", fontSize = 12.sp)
                            }
                            if (hasCustomExportDir) {
                                TextButton(onClick = onResetExportDir) {
                                    Text(
                                        text = "恢复默认 (${AppPreferences.DEFAULT_EXPORT_LABEL.substringAfter(" ")})",
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                        Text(
                            text = "将按所选区间裁剪/拼接，并使用 Media3 硬件编码逐帧烧录精确时间水印。",
                            color = TeslaTextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                } else {
                    val parsedCrf = localFfmpegCrf.trim().toIntOrNull()?.takeIf { it in 0..51 }
                    val generatedCmd = TeslaCamParser.buildFfmpegCommand(
                        ffmpegPath = localFfmpegPath,
                        sourceRoot = localSourceRoot,
                        exportPath = localExportPath,
                        clip = clip,
                        camera = selectedCamera,
                        trimStartMs = singleStartMs,
                        trimEndMs = if (singleIsFullClip) null else singleEndMs,
                        codec = selectedCodec,
                        crf = if (selectedBitratePreset == BitratePreset.MATCH_SOURCE) parsedCrf else null,
                        bitrateMbps = if (selectedBitratePreset != BitratePreset.MATCH_SOURCE) {
                            currentEncodingConfig.explicitBitrateBps()?.let { it / 1_000_000.0 }
                        } else {
                            null
                        },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = localSourceRoot,
                            onValueChange = {
                                localSourceRoot = it
                                onUpdateFfmpegConfig(localFfmpegPath, it, localExportPath, localFfmpegCrf)
                            },
                            label = { Text("原始根目录 (../TeslaCam)", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = localFfmpegPath,
                            onValueChange = {
                                localFfmpegPath = it
                                onUpdateFfmpegConfig(it, localSourceRoot, localExportPath, localFfmpegCrf)
                            },
                            label = { Text("ffmpeg 路径", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = localExportPath,
                            onValueChange = {
                                localExportPath = it
                                onUpdateFfmpegConfig(localFfmpegPath, localSourceRoot, it, localFfmpegCrf)
                            },
                            label = { Text("导出目录路径", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = localFfmpegCrf,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(2)
                                localFfmpegCrf = digits
                                onUpdateFfmpegConfig(localFfmpegPath, localSourceRoot, localExportPath, digits)
                            },
                            label = { Text("CRF 画质 (0~51，留空则不设，常用 18~23)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = TeslaDarkBackground,
                            border = BorderStroke(1.dp, TeslaBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = generatedCmd.ifBlank { "当前视角无视频文件" },
                                color = Color.White,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        confirmButton = {
            if (activeTab == 0) {
                val canExport = !isCustomBitrateInvalid && when (exportMode) {
                    NativeExportMode.MARKED_CROSS_CLIP -> resolvedMarkedSegments.isNotEmpty()
                    NativeExportMode.SINGLE_CLIP -> clip.fileFor(selectedCamera) != null
                    NativeExportMode.SESSION_CONCAT -> contiguousClips.size >= 2
                }
                Button(
                    onClick = {
                        when (exportMode) {
                            NativeExportMode.MARKED_CROSS_CLIP -> {
                                onConfirmSegmentExport(resolvedMarkedSegments, selectedCamera, currentEncodingConfig)
                            }

                            NativeExportMode.SESSION_CONCAT -> {
                                val safeStartIdx = startClipIndex.coerceIn(0, contiguousClips.lastIndex)
                                val safeEndIdx = endClipIndex.coerceIn(safeStartIdx, contiguousClips.lastIndex)
                                val chosenClips = contiguousClips.subList(safeStartIdx, safeEndIdx + 1)
                                val startOffset = multiStartOffsetMs.toLong()
                                val endOffset = if (multiEndOffsetMs >= 59_500f) null else multiEndOffsetMs.toLong()
                                onConfirmNativeExport(chosenClips, selectedCamera, startOffset, endOffset, currentEncodingConfig)
                            }

                            NativeExportMode.SINGLE_CLIP -> {
                                onConfirmNativeExport(
                                    listOf(clip),
                                    selectedCamera,
                                    singleStartMs,
                                    if (singleIsFullClip) null else singleEndMs,
                                    currentEncodingConfig,
                                )
                            }
                        }
                    },
                    enabled = canExport,
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaRed),
                ) {
                    Text(if (exportMode == NativeExportMode.MARKED_CROSS_CLIP) "确认拼接导出" else "确认导出")
                }
            } else {
                val parsedCrf = localFfmpegCrf.trim().toIntOrNull()?.takeIf { it in 0..51 }
                val cmd = TeslaCamParser.buildFfmpegCommand(
                    ffmpegPath = localFfmpegPath,
                    sourceRoot = localSourceRoot,
                    exportPath = localExportPath,
                    clip = clip,
                    camera = selectedCamera,
                    trimStartMs = singleStartMs,
                    trimEndMs = if (singleIsFullClip) null else singleEndMs,
                    codec = selectedCodec,
                    crf = if (selectedBitratePreset == BitratePreset.MATCH_SOURCE) parsedCrf else null,
                    bitrateMbps = if (selectedBitratePreset != BitratePreset.MATCH_SOURCE) {
                        currentEncodingConfig.explicitBitrateBps()?.let { it / 1_000_000.0 }
                    } else {
                        null
                    },
                )
                Button(
                    onClick = {
                        if (cmd.isNotBlank()) {
                            clipboard.setText(AnnotatedString(cmd))
                            onCopySuccess()
                        }
                    },
                    enabled = cmd.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaRed),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("复制命令")
                }
            }
        },
    )
}

@Composable
private fun ClipIndexDropdown(
    label: String,
    clips: List<TeslaClip>,
    selectedIndex: Int,
    minIndex: Int = 0,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedClip = clips.getOrNull(selectedIndex) ?: return

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            color = TeslaTextSecondary,
            fontSize = 11.sp,
        )
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "#${selectedIndex + 1} · ${selectedClip.title}",
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            clips.forEachIndexed { idx, item ->
                if (idx >= minIndex) {
                    DropdownMenuItem(
                        text = { Text("#${idx + 1} · ${item.title}", fontSize = 12.sp) },
                        onClick = {
                            expanded = false
                            onSelect(idx)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun ExportTasksDialog(
    tasks: List<ExportTask>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TeslaDarkSurface,
        title = {
            Text(
                text = "导出任务列表",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            if (tasks.isEmpty()) {
                Text(
                    text = "暂无导出任务",
                    color = TeslaTextSecondary,
                    fontSize = 13.sp,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(tasks, key = { it.id }) { task ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = TeslaDarkBackground,
                            border = BorderStroke(1.dp, TeslaBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val (icon, tint) = when (task.status) {
                                        ExportStatus.IN_PROGRESS -> Icons.Default.Movie to TeslaRed
                                        ExportStatus.SUCCESS -> Icons.Default.CheckCircle to TeslaSuccess
                                        ExportStatus.FAILED -> Icons.Default.Error to Color(0xFFEF4444)
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${task.exportDirLabel}/${task.fileName}",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (task.rangeLabel.isNotBlank() || task.encodingLabel.isNotBlank()) {
                                            val meta = buildString {
                                                append("视角：${task.camera.label}")
                                                if (task.encodingLabel.isNotBlank()) append(" · ${task.encodingLabel}")
                                                if (task.rangeLabel.isNotBlank()) append(" · ${task.rangeLabel}")
                                            }
                                            Text(
                                                text = meta,
                                                color = Color(0xFF93C5FD),
                                                fontSize = 11.sp,
                                            )
                                        }
                                    }
                                }

                                LinearProgressIndicator(
                                    progress = {
                                        when (task.status) {
                                            ExportStatus.SUCCESS -> 1f
                                            else -> (task.progressPercent.coerceIn(0, 100) / 100f)
                                        }
                                    },
                                    color = when (task.status) {
                                        ExportStatus.SUCCESS -> TeslaSuccess
                                        ExportStatus.FAILED -> Color(0xFFEF4444)
                                        ExportStatus.IN_PROGRESS -> TeslaRed
                                    },
                                    trackColor = TeslaDarkSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp),
                                )

                                Text(
                                    text = when (task.status) {
                                        ExportStatus.IN_PROGRESS -> task.message.ifBlank {
                                            "正在导出，请等待 ${task.progressPercent}%"
                                        }

                                        ExportStatus.SUCCESS -> ExportStatus.SUCCESS.label
                                        ExportStatus.FAILED -> "${ExportStatus.FAILED.label}: ${task.message}"
                                    },
                                    color = TeslaTextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}
