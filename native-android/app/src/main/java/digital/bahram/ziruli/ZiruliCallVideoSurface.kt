package digital.bahram.ziruli

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun ZiruliCallVideoSurface(
    eglBase: EglBase,
    track: VideoTrack?,
    modifier: Modifier = Modifier,
    mirror: Boolean = false
) {
    var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceViewRenderer(context).also {
                it.init(eglBase.eglBaseContext, null)
                it.setEnableHardwareScaler(true)
                it.setMirror(mirror)
                renderer = it
            }
        },
        update = { view ->
            view.setMirror(mirror)
            renderer = view
        },
        onRelease = { view ->
            renderer = null
            view.release()
        }
    )
    DisposableEffect(track, renderer) {
        val target = renderer
        if (target != null) track?.addSink(target)
        onDispose {
            if (target != null) track?.removeSink(target)
        }
    }
}
