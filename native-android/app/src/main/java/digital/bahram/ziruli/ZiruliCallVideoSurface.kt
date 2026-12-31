package digital.bahram.ziruli

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
    var renderer: SurfaceViewRenderer? = null
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceViewRenderer(context).also {
                it.init(eglBase.eglBaseContext, null)
                it.setEnableHardwareScaler(true)
                it.setMirror(mirror)
                renderer = it
                track?.addSink(it)
            }
        },
        update = { view ->
            if (renderer !== view) renderer = view
            track?.addSink(view)
        },
        onRelease = { view ->
            runCatching { track?.removeSink(view) }
            view.release()
            if (renderer === view) renderer = null
        }
    )
}
