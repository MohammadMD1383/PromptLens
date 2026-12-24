package com.example.ui.components

import android.media.MediaPlayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.data.local.CapturedPhotoEntity
import com.example.export.AgentPromptFormatter
import kotlinx.coroutines.delay

private val PLAYBACK_SPEEDS = listOf(1f, 1.5f, 2f, 0.75f)

private class AudioPlayerState(private val path: String) {
    private var player: MediaPlayer? = null

    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    /** Returns false if the recording can't be opened. */
    fun prepare(): Boolean {
        if (player != null) return true
        val candidate = MediaPlayer()
        return runCatching {
            candidate.setDataSource(path)
            candidate.prepare()
            candidate.setOnCompletionListener {
                isPlaying = false
                positionMs = 0
                it.seekTo(0)
            }
            durationMs = candidate.duration.coerceAtLeast(0)
            player = candidate
        }.onFailure { candidate.release() }.isSuccess
    }

    fun play() {
        val current = player ?: return
        current.start()
        applySpeed()
        isPlaying = true
    }

    fun pause() {
        if (!isPlaying) return
        player?.pause()
        isPlaying = false
    }

    fun seekTo(ms: Int) {
        positionMs = ms.coerceIn(0, durationMs)
        player?.seekTo(positionMs)
    }

    fun cycleSpeed() {
        speed = PLAYBACK_SPEEDS[(PLAYBACK_SPEEDS.indexOf(speed) + 1) % PLAYBACK_SPEEDS.size]
        // Setting a speed on a paused player would start it.
        if (isPlaying) applySpeed()
    }

    private fun applySpeed() {
        val current = player ?: return
        runCatching { current.playbackParams = current.playbackParams.setSpeed(speed) }
    }

    fun syncPosition() {
        player?.let { positionMs = it.currentPosition }
    }

    fun release() {
        player?.release()
        player = null
        isPlaying = false
    }
}

/** Plays a report's recording, with a shortcut to the moment each photo was taken. */
@Composable
fun ReportAudioPlayer(
    audioPath: String,
    photos: List<CapturedPhotoEntity>,
    onError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val player = remember(audioPath) { AudioPlayerState(audioPath) }
    var dragPosition by remember(audioPath) { mutableStateOf<Float?>(null) }

    DisposableEffect(player) {
        player.prepare()
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            player.syncPosition()
            delay(100L)
        }
    }

    fun playFrom(ms: Int?) {
        if (!player.prepare()) {
            onError()
            return
        }
        if (ms != null) player.seekTo(ms)
        player.play()
    }

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_audio_player")
    ) {
        // Time runs left to right, also in a right-to-left layout.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledIconButton(
                        onClick = { if (player.isPlaying) player.pause() else playFrom(null) },
                        modifier = Modifier.testTag("audio_play_button")
                    ) {
                        Icon(
                            imageVector = if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (player.isPlaying) "توقف پخش" else "پخش صدا"
                        )
                    }
                    Slider(
                        value = dragPosition ?: player.positionMs.toFloat(),
                        onValueChange = { dragPosition = it },
                        onValueChangeFinished = {
                            dragPosition?.let { player.seekTo(it.toInt()) }
                            dragPosition = null
                        },
                        valueRange = 0f..player.durationMs.coerceAtLeast(1).toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "موقعیت پخش" }
                    )
                    TextButton(
                        onClick = player::cycleSpeed,
                        modifier = Modifier
                            .testTag("audio_speed_button")
                            .semantics { contentDescription = "سرعت پخش" }
                    ) {
                        Text("${player.speed.toString().removeSuffix(".0")}×")
                    }
                }
                val shownMs = (dragPosition ?: player.positionMs.toFloat()).toLong()
                Text(
                    text = "${AgentPromptFormatter.formatDuration(shownMs)} / " +
                        AgentPromptFormatter.formatDuration(player.durationMs.toLong()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(start = 6.dp)
                )

                val marks = photos.mapNotNull { photo -> photo.recordingPositionMs?.let { photo.tokenIndex to it } }
                if (marks.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        marks.forEach { (index, positionMs) ->
                            AssistChip(
                                onClick = { playFrom((positionMs - PHOTO_LEAD_IN_MS).toInt()) },
                                label = { Text("#$index · ${AgentPromptFormatter.formatDuration(positionMs)}") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.PhotoCamera,
                                        contentDescription = "پخش از لحظه این عکس",
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                modifier = Modifier.testTag("audio_photo_mark_$index")
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Starts a little early, because people describe a thing just before they photograph it. */
private const val PHOTO_LEAD_IN_MS = 2000L
