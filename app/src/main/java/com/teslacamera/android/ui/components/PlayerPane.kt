package com.teslacamera.android.ui.components

import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.teslacamera.android.R
import com.teslacamera.android.data.TeslaCamParser
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.PlayerLayoutMode
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TrimSelection
import com.teslacamera.android.player.MultiCameraPlayerController
import com.teslacamera.android.player.PlaybackUiState
import com.teslacamera.android.ui.theme.TeslaBorder
import com.teslacamera.android.ui.theme.TeslaDarkSurface
import com.teslacamera.android.ui.theme.TeslaDarkSurfaceVariant
import com.teslacamera.android.ui.theme.TeslaRed
import com.teslacamera.android.ui.theme.TeslaTextSecondary

private val PlaybackSpeeds = listOf(0.5f, 1.0f, 1.5f, 2.0f)

@Composable
fun PlayerPane(
    clip: TeslaClip?,
    playbackState: PlaybackUiState,
    trimSelection: TrimSelection,
    layoutMode: PlayerLayoutMode,
    playerController: MultiCameraPlayerController,
    onPickDirectory: () -> Unit,
    onMarkTrimStart: () -> Unit,
    onMarkTrimEnd: () -> Unit,
    onClearTrim: () -> Unit,
    onOpenExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (clip == null) {
        EmptyPlayerState(
            onPickDirectory = onPickDirectory,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Video stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = true)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .border(1.dp, TeslaBorder, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            key(layoutMode) {
                if (layoutMode == PlayerLayoutMode.PIP) {
                    PipVideoStage(
                        clip = clip,
                        playbackState = playbackState,
                        playerController = playerController,
                    )
                } else {
                    GridVideoStage(
                        clip = clip,
                        playbackState = playbackState,
                        playerController = playerController,
                    )
                }
            }

            // Centered live timestamp overlay (matching Mario34/tesla-camera player.tsx)
            val currentEpochMs = clip.timestampMs + playbackState.currentPositionMs
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = TeslaCamParser.formatTitle(currentEpochMs),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.3.sp,
                )
            }

            // Optional event jump badge if event.json is attached to this clip
            val event = clip.event
            if (event != null) {
                val eventLabel = buildString {
                    append("事件点")
                    if (event.city.isNotBlank()) append(" · ${event.city}")
                    if (event.reason.isNotBlank()) append(" · ${event.reason}")
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(TeslaRed.copy(alpha = 0.88f))
                        .clickable { playerController.jumpToEventOffset(event.timestampMs) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = eventLabel,
                        color = Color.White,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (playbackState.isBuffering) {
                CircularProgressIndicator(
                    color = TeslaRed,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(32.dp),
                )
            }
        }

        // Playback controls & A/B trim bar
        PlaybackControlsBar(
            clip = clip,
            playbackState = playbackState,
            trimSelection = trimSelection,
            onTogglePlayPause = { playerController.togglePlayPause() },
            onSeekChange = { playerController.seekTo(it) },
            onSeekFinished = { playerController.onSeekFinished() },
            onSpeedSelected = { playerController.setPlaybackSpeed(it) },
            onMarkTrimStart = onMarkTrimStart,
            onMarkTrimEnd = onMarkTrimEnd,
            onClearTrim = onClearTrim,
            onOpenExport = onOpenExport,
        )
    }
}

@Composable
private fun PipVideoStage(
    clip: TeslaClip,
    playbackState: PlaybackUiState,
    playerController: MultiCameraPlayerController,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val miniWidth: Dp = (maxWidth * 0.21f).coerceIn(78.dp, 164.dp)
        val miniHeight: Dp = miniWidth * 0.75f
        val cornerPadding: Dp = if (maxWidth > 560.dp) 14.dp else 6.dp

        // Main active camera video
        TexturePlayerView(
            player = playerController.playerFor(playbackState.activeCamera),
            modifier = Modifier
                .fillMaxSize()
                .clickable { playerController.togglePlayPause() },
        )

        // Four corner mini-players: c0=Front(TL), c1=Back(TR), c2=Left(BL), c3=Right(BR)
        val cornerSpecs = listOf(
            CameraAngle.FRONT to Alignment.TopStart,
            CameraAngle.BACK to Alignment.TopEnd,
            CameraAngle.LEFT to Alignment.BottomStart,
            CameraAngle.RIGHT to Alignment.BottomEnd,
        )

        cornerSpecs.forEach { (camera, alignment) ->
            val isActive = playbackState.activeCamera == camera
            val isAvailable = clip.fileFor(camera) != null

            Box(
                modifier = Modifier
                    .align(alignment)
                    .padding(cornerPadding)
                    .size(width = miniWidth, height = miniHeight)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC12151C))
                    .border(
                        width = if (isActive) 2.dp else 1.dp,
                        color = if (isActive) TeslaRed else Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(8.dp),
                    )
                    .clickable(enabled = isAvailable) {
                        playerController.selectCamera(camera)
                    },
            ) {
                when {
                    !isAvailable -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.VideocamOff,
                                contentDescription = null,
                                tint = TeslaTextSecondary.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    isActive -> {
                        // Match mini-player.tsx behavior: active camera hides duplicate video
                        // and avoids attaching a second surface to the same ExoPlayer.
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(TeslaRed.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "主视角",
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    else -> {
                        TexturePlayerView(
                            player = playerController.playerFor(camera),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Corner label badge ("前 / 后 / 左 / 右")
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isActive) TeslaRed else Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = camera.label,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun GridVideoStage(
    clip: TeslaClip,
    playbackState: PlaybackUiState,
    playerController: MultiCameraPlayerController,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val rows = listOf(
            listOf(CameraAngle.FRONT, CameraAngle.BACK),
            listOf(CameraAngle.LEFT, CameraAngle.RIGHT),
        )
        rows.forEach { rowCameras ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rowCameras.forEach { camera ->
                    val isActive = playbackState.activeCamera == camera
                    val isAvailable = clip.fileFor(camera) != null
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF0A0C10))
                            .border(
                                width = if (isActive) 2.dp else 1.dp,
                                color = if (isActive) TeslaRed else TeslaBorder,
                                shape = RoundedCornerShape(6.dp),
                            )
                            .clickable(enabled = isAvailable) {
                                playerController.selectCamera(camera)
                            },
                    ) {
                        if (isAvailable) {
                            TexturePlayerView(
                                player = playerController.playerFor(camera),
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${camera.label} · 无画面",
                                    color = TeslaTextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isActive) TeslaRed else Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = camera.label,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TexturePlayerView(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.view_tesla_player, null) as PlayerView).apply {
                this.player = player
            }
        },
        update = { view ->
            if (view.player !== player) {
                view.player = player
            }
        },
        onRelease = { view ->
            view.player = null
        },
        modifier = modifier,
    )
}

@Composable
private fun PlaybackControlsBar(
    clip: TeslaClip,
    playbackState: PlaybackUiState,
    trimSelection: TrimSelection,
    onTogglePlayPause: () -> Unit,
    onSeekChange: (Long) -> Unit,
    onSeekFinished: () -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onMarkTrimStart: () -> Unit,
    onMarkTrimEnd: () -> Unit,
    onClearTrim: () -> Unit,
    onOpenExport: () -> Unit,
) {
    val duration = playbackState.durationMs.coerceAtLeast(1L)
    val sliderMax = duration.toFloat()
    val sliderPos = playbackState.currentPositionMs.coerceIn(0L, duration).toFloat()

    val startMarker = trimSelection.start
    val endMarker = trimSelection.end
    val isCrossClip = trimSelection.isCrossClip
    val startOnCurrentClip = startMarker?.clipId == clip.id
    val endOnCurrentClip = endMarker?.clipId == clip.id
    val hasAnyMark = trimSelection.hasAnyMark

    // Highlight range on the current clip's timeline bar
    val highlightRange: Pair<Long, Long>? = remember(clip.id, startMarker, endMarker, playbackState.durationMs) {
        if (playbackState.durationMs <= 0L) return@remember null
        when {
            startOnCurrentClip && endOnCurrentClip -> {
                val s = startMarker!!.offsetMs.coerceIn(0L, duration)
                val e = endMarker!!.offsetMs.coerceIn(s, duration)
                s to e
            }
            startOnCurrentClip -> {
                val s = startMarker!!.offsetMs.coerceIn(0L, duration)
                s to duration
            }
            endOnCurrentClip -> {
                val e = endMarker!!.offsetMs.coerceIn(0L, duration)
                0L to e
            }
            else -> null
        }
    }

    // Compute relative event dot marker on timeline if event falls within clip
    val eventFraction = remember(clip.id, clip.event, playbackState.durationMs) {
        val evt = clip.event ?: return@remember null
        if (playbackState.durationMs <= 0L) return@remember null
        val offset = evt.timestampMs - clip.timestampMs
        if (offset in 0L..playbackState.durationMs) {
            offset.toFloat() / playbackState.durationMs.toFloat()
        } else {
            null
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = TeslaDarkSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, TeslaBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "暂停" else "播放",
                        tint = Color.White,
                    )
                }

                Text(
                    text = TeslaCamParser.formatDuration(playbackState.currentPositionMs),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Slider(
                        value = sliderPos,
                        onValueChange = { onSeekChange(it.toLong()) },
                        onValueChangeFinished = onSeekFinished,
                        valueRange = 0f..sliderMax,
                        colors = SliderDefaults.colors(
                            thumbColor = TeslaRed,
                            activeTrackColor = TeslaRed,
                            inactiveTrackColor = TeslaDarkSurfaceVariant,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (highlightRange != null && playbackState.durationMs > 0L) {
                        val startFrac = (highlightRange.first.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                        val endFrac = (highlightRange.second.toFloat() / duration.toFloat()).coerceIn(startFrac, 1f)
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .align(Alignment.BottomStart),
                        ) {
                            val barWidth = (maxWidth * (endFrac - startFrac)).coerceAtLeast(4.dp)
                            Box(
                                modifier = Modifier
                                    .padding(start = maxWidth * startFrac)
                                    .width(barWidth)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0xFF3B82F6)),
                            )
                        }
                    }
                    if (eventFraction != null) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .align(Alignment.TopStart),
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(start = (maxWidth * eventFraction).coerceAtMost(maxWidth - 6.dp))
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(TeslaRed),
                            )
                        }
                    }
                }

                Text(
                    text = TeslaCamParser.formatDuration(playbackState.durationMs),
                    color = TeslaTextSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )

                // Playback speed cycle chip
                val speedLabel = if (playbackState.playbackSpeed % 1f == 0f) {
                    "${playbackState.playbackSpeed.toInt()}x"
                } else {
                    "${playbackState.playbackSpeed}x"
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(TeslaDarkSurfaceVariant)
                        .clickable {
                            val currentIndex = PlaybackSpeeds.indexOfFirst { it == playbackState.playbackSpeed }
                            val nextSpeed = PlaybackSpeeds[(currentIndex + 1) % PlaybackSpeeds.size]
                            onSpeedSelected(nextSpeed)
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = speedLabel,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Compact A/B trim toolbar supporting both single-clip and cross-clip marking
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (startMarker != null) Color(0xFF1D4ED8) else TeslaDarkSurfaceVariant)
                        .clickable(onClick = onMarkTrimStart)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    val label = when {
                        startMarker == null -> "设为起点"
                        startOnCurrentClip -> "起点 ${TeslaCamParser.formatDuration(startMarker.offsetMs)}"
                        else -> "起点 ${TeslaCamParser.formatClockOnly(startMarker.wallClockMs)}"
                    }
                    Text(
                        text = label,
                        color = Color.White,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (endMarker != null) Color(0xFF0E7490) else TeslaDarkSurfaceVariant)
                        .clickable(onClick = onMarkTrimEnd)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    val label = when {
                        endMarker == null -> "设为终点"
                        endOnCurrentClip -> "终点 ${TeslaCamParser.formatDuration(endMarker.offsetMs)}"
                        else -> "终点 ${TeslaCamParser.formatClockOnly(endMarker.wallClockMs)}"
                    }
                    Text(
                        text = label,
                        color = Color.White,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }

                if (hasAnyMark) {
                    val statusText = when {
                        isCrossClip -> "跨片段拼接"
                        startOnCurrentClip && endOnCurrentClip -> {
                            val sec = ((endMarker!!.offsetMs - startMarker!!.offsetMs).coerceAtLeast(0L) / 1000L)
                            "已选 ${sec}s"
                        }
                        startMarker != null && endMarker == null -> "可切视频设终点"
                        else -> "已设终点"
                    }
                    Text(
                        text = statusText,
                        color = Color(0xFF93C5FD),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "清除区间",
                        tint = TeslaTextSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onClearTrim),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(TeslaRed.copy(alpha = if (hasAnyMark) 0.92f else 0.72f))
                        .clickable(onClick = onOpenExport)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCut,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = when {
                            isCrossClip -> "拼接导出"
                            hasAnyMark -> "导出区间"
                            else -> "裁剪导出"
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPlayerState(
    onPickDirectory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Default.FolderOpen,
            contentDescription = null,
            tint = TeslaTextSecondary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "请选择 TeslaCam 目录",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "支持外接车载 U 盘（OTG）或本地拷贝的 TeslaCam 文件夹，自动识别事件、哨兵与行车记录仪四路视频。",
            style = MaterialTheme.typography.bodySmall,
            color = TeslaTextSecondary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onPickDirectory,
            colors = ButtonDefaults.buttonColors(containerColor = TeslaRed),
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("选择 TeslaCam 目录")
        }
    }
}
