package digital.bahram.ziruli

import android.media.MediaPlayer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.io.File

@Composable
fun VoiceRecordingPreview(file: File) {
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    val player = remember(file.absolutePath) { MediaPlayer() }
    var prepared by remember(file.absolutePath) { mutableStateOf(false) }
    DisposableEffect(player, file) {
        player.setOnPreparedListener { prepared = true }
        player.setOnCompletionListener { playing = false; runCatching { player.seekTo(0) } }
        runCatching { player.setDataSource(file.absolutePath); player.prepareAsync() }
        onDispose { runCatching { player.stop() }; player.release() }
    }
    TextButton(enabled = prepared, onClick = {
        if (playing) { player.pause(); playing = false }
        else { if (player.currentPosition > 0 && player.currentPosition >= player.duration) player.seekTo(0); player.start(); playing = true }
    }) { Text(if (playing) "توقف پخش" else "پخش آزمایشی پیام صوتی") }
}
