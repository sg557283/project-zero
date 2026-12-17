package com.zero.assistant

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero.assistant.data.RecordedSessionEntity
import com.zero.assistant.data.RecordingBookmarkEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun BookmarkedRecordingPlayer(
    session: RecordedSessionEntity,
    bookmarks: List<RecordingBookmarkEntity>,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val player = remember(session.id) { MediaPlayer() }
    var ready by remember(session.id) { mutableStateOf(false) }
    var playing by remember(session.id) { mutableStateOf(false) }

    LaunchedEffect(session.id) {
        runCatching {
            withContext(Dispatchers.IO) { player.setDataSource(session.audioPath) }
            player.setOnPreparedListener {
                ready = true
                playing = false
            }
            player.setOnCompletionListener { playing = false }
            player.prepareAsync()
        }.onFailure { onError(it.message ?: "The local recording could not be opened.") }
    }

    DisposableEffect(player) {
        onDispose {
            runCatching { player.stop() }
            player.release()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Capsule Player · ${session.title}", style = MaterialTheme.typography.titleSmall)
        FeatureCapsule(if (playing) "Pause recording" else if (ready) "Play recording" else "Loading player…") {
            if (!ready) return@FeatureCapsule
            if (playing) {
                player.pause()
                playing = false
            } else {
                player.start()
                playing = true
            }
        }
        bookmarks.forEach { bookmark ->
            FeatureCapsule("${formatRecordingOffset(bookmark.timestampMillis)} · ${bookmark.noteTag}") {
                if (!ready) return@FeatureCapsule
                player.seekTo(bookmark.timestampMillis.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
                if (!playing) {
                    player.start()
                    playing = true
                }
            }
            bookmark.transcriptSnippet.takeIf(String::isNotBlank)?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

internal fun formatRecordingOffset(offsetMillis: Long): String {
    val seconds = offsetMillis.coerceAtLeast(0L) / 1_000L
    return "%02d:%02d:%02d".format(seconds / 3_600L, (seconds / 60L) % 60L, seconds % 60L)
}
