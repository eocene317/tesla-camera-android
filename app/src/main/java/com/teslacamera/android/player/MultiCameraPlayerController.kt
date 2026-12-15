package com.teslacamera.android.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.TeslaClip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

data class PlaybackUiState(
    val activeCamera: CameraAngle = CameraAngle.FRONT,
    val availableCameras: Set<CameraAngle> = emptySet(),
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isBuffering: Boolean = false,
)

/**
 * Manages 4 synchronized Media3 ExoPlayer instances (Front, Back, Left, Right)
 * corresponding to Mario34/tesla-camera's main + 4 mini-player sync logic.
 */
class MultiCameraPlayerController(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val players: Map<CameraAngle, ExoPlayer> = CameraAngle.entries.associateWith {
        ExoPlayer.Builder(context.applicationContext)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var currentClip: TeslaClip? = null
    private var syncJob: Job? = null
    private var delayPlayJob: Job? = null
    private var resumeAfterScrub: Boolean = false
    private var isScrubbing: Boolean = false
    private var suspendedPositionMs: Long? = null

    private val masterListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val master = activePlayer()
            when (playbackState) {
                Player.STATE_READY -> {
                    val dur = master.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    _state.update { it.copy(durationMs = dur, isBuffering = false) }
                }

                Player.STATE_BUFFERING -> {
                    _state.update { it.copy(isBuffering = true) }
                }

                Player.STATE_ENDED -> {
                    // Match player.tsx onTimeupdate behavior: reset to 0 and pause at end
                    pauseAllInternal()
                    seekAllInternal(0L)
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            currentPositionMs = 0L,
                            isBuffering = false,
                        )
                    }
                }

                Player.STATE_IDLE -> {
                    _state.update { it.copy(isBuffering = false) }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isScrubbing) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }
        }
    }

    init {
        attachMasterListener(CameraAngle.FRONT)
        startSyncLoop()
    }

    fun playerFor(camera: CameraAngle): ExoPlayer = players.getValue(camera)

    fun loadClip(clip: TeslaClip?) {
        delayPlayJob?.cancel()
        pauseAllInternal()
        currentClip = clip

        if (clip == null) {
            players.values.forEach { it.clearMediaItems() }
            _state.value = PlaybackUiState()
            return
        }

        val available = clip.availableCameras().toSet()
        val nextCamera = clip.firstAvailableCamera(_state.value.activeCamera)
        val speed = _state.value.playbackSpeed

        CameraAngle.entries.forEach { angle ->
            val player = players.getValue(angle)
            val file = clip.fileFor(angle)
            if (file != null) {
                player.setMediaItem(MediaItem.fromUri(file.toUri()))
                player.setPlaybackSpeed(speed)
                player.playWhenReady = false
                player.prepare()
                player.seekTo(0L)
            } else {
                player.clearMediaItems()
            }
        }

        attachMasterListener(nextCamera)
        _state.update {
            it.copy(
                activeCamera = nextCamera,
                availableCameras = available,
                isPlaying = false,
                currentPositionMs = 0L,
                durationMs = 0L,
                isBuffering = false,
            )
        }
    }

    fun selectCamera(camera: CameraAngle) {
        val clip = currentClip ?: return
        if (clip.fileFor(camera) == null) return
        if (_state.value.activeCamera == camera) return

        val wasPlaying = _state.value.isPlaying || activePlayer().playWhenReady
        val pos = activePlayer().currentPosition.coerceAtLeast(0L)

        delayPlayJob?.cancel()
        pauseAllInternal()
        attachMasterListener(camera)
        seekAllInternal(pos)

        val newDuration = players.getValue(camera).duration
            .takeIf { it != C.TIME_UNSET && it > 0L }
            ?: _state.value.durationMs

        _state.update {
            it.copy(
                activeCamera = camera,
                currentPositionMs = pos,
                durationMs = newDuration,
            )
        }

        if (wasPlaying) {
            scheduleDelayedPlay()
        }
    }

    fun togglePlayPause() {
        if (currentClip == null) return
        if (_state.value.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        val clip = currentClip ?: return
        delayPlayJob?.cancel()
        val masterPos = activePlayer().currentPosition.coerceAtLeast(0L)
        val duration = _state.value.durationMs
        val targetPos = if (duration > 0L && masterPos >= duration - 100L) 0L else masterPos

        CameraAngle.entries.forEach { angle ->
            if (clip.fileFor(angle) != null) {
                val player = players.getValue(angle)
                if (abs(player.currentPosition - targetPos) > 150L) {
                    player.seekTo(targetPos)
                }
                player.setPlaybackSpeed(_state.value.playbackSpeed)
                player.play()
            }
        }
        _state.update { it.copy(isPlaying = true) }
    }

    fun pause() {
        delayPlayJob?.cancel()
        pauseAllInternal()
        _state.update { it.copy(isPlaying = false) }
    }

    /**
     * Temporarily releases hardware MediaCodec decoders held by the 4 ExoPlayers
     * while Media3 Transformer runs an export job, preventing NO_MEMORY decoder caps.
     */
    fun suspendForExport() {
        val clip = currentClip ?: return
        if (suspendedPositionMs != null) return
        delayPlayJob?.cancel()
        suspendedPositionMs = activePlayer().currentPosition.coerceAtLeast(0L)
        players.values.forEach { player ->
            player.pause()
            player.stop()
        }
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    fun resumeAfterExport() {
        val clip = currentClip ?: return
        val resumePos = suspendedPositionMs ?: return
        suspendedPositionMs = null
        val speed = _state.value.playbackSpeed
        CameraAngle.entries.forEach { angle ->
            val file = clip.fileFor(angle)
            val player = players.getValue(angle)
            if (file != null) {
                player.setPlaybackSpeed(speed)
                player.playWhenReady = false
                player.prepare()
                player.seekTo(resumePos)
            }
        }
        _state.update { it.copy(currentPositionMs = resumePos, isPlaying = false) }
    }

    fun seekTo(positionMs: Long) {
        if (currentClip == null) return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        if (!isScrubbing) {
            isScrubbing = true
            resumeAfterScrub = _state.value.isPlaying
            delayPlayJob?.cancel()
            pauseAllInternal()
        }
        seekAllInternal(clamped)
        _state.update { it.copy(currentPositionMs = clamped) }
    }

    fun onSeekFinished() {
        if (!isScrubbing) return
        isScrubbing = false
        if (resumeAfterScrub) {
            resumeAfterScrub = false
            scheduleDelayedPlay()
        }
    }

    fun jumpToEventOffset(eventTimestampMs: Long) {
        val clip = currentClip ?: return
        val offset = (eventTimestampMs - clip.timestampMs).coerceAtLeast(0L)
        val clamped = if (_state.value.durationMs > 0L) {
            offset.coerceAtMost(_state.value.durationMs)
        } else {
            offset
        }
        val wasPlaying = _state.value.isPlaying
        delayPlayJob?.cancel()
        pauseAllInternal()
        seekAllInternal(clamped)
        _state.update { it.copy(currentPositionMs = clamped) }
        if (wasPlaying) {
            scheduleDelayedPlay()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clip = currentClip
        CameraAngle.entries.forEach { angle ->
            if (clip == null || clip.fileFor(angle) != null) {
                players.getValue(angle).setPlaybackSpeed(speed)
            }
        }
        _state.update { it.copy(playbackSpeed = speed) }
    }

    fun release() {
        syncJob?.cancel()
        delayPlayJob?.cancel()
        players.values.forEach { player ->
            player.removeListener(masterListener)
            player.release()
        }
    }

    private fun scheduleDelayedPlay() {
        delayPlayJob?.cancel()
        delayPlayJob = scope.launch {
            delay(DELAY_PLAY_MS)
            play()
        }
    }

    private fun attachMasterListener(newMaster: CameraAngle) {
        players.values.forEach { it.removeListener(masterListener) }
        players.getValue(newMaster).addListener(masterListener)
    }

    private fun activePlayer(): ExoPlayer = players.getValue(_state.value.activeCamera)

    private fun pauseAllInternal() {
        players.values.forEach { it.pause() }
    }

    private fun seekAllInternal(positionMs: Long) {
        val clip = currentClip ?: return
        CameraAngle.entries.forEach { angle ->
            if (clip.fileFor(angle) != null) {
                players.getValue(angle).seekTo(positionMs)
            }
        }
    }

    private fun startSyncLoop() {
        syncJob?.cancel()
        syncJob = scope.launch {
            while (isActive) {
                val clip = currentClip
                if (clip != null && !isScrubbing) {
                    val masterCamera = _state.value.activeCamera
                    val master = players.getValue(masterCamera)
                    val masterPos = master.currentPosition.coerceAtLeast(0L)
                    val masterDur = master.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                        ?: _state.value.durationMs

                    if (_state.value.currentPositionMs != masterPos || _state.value.durationMs != masterDur) {
                        _state.update {
                            it.copy(
                                currentPositionMs = masterPos,
                                durationMs = masterDur,
                            )
                        }
                    }

                    if (master.isPlaying) {
                        CameraAngle.entries.forEach { angle ->
                            if (angle != masterCamera && clip.fileFor(angle) != null) {
                                val follower = players.getValue(angle)
                                val drift = abs(follower.currentPosition - masterPos)
                                if (drift > DRIFT_THRESHOLD_MS) {
                                    follower.seekTo(masterPos)
                                }
                                if (!follower.isPlaying && follower.playbackState == Player.STATE_READY) {
                                    follower.play()
                                }
                            }
                        }
                    }
                }
                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    companion object {
        private const val DELAY_PLAY_MS = 200L
        private const val SYNC_INTERVAL_MS = 120L
        private const val DRIFT_THRESHOLD_MS = 300L
    }
}
