package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.webrtc.VideoTrack

@Composable
fun ZiruliIncomingCallDialog(
    callerName: String,
    callType: String,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onReject,
        title = { Text("تماس ورودی زیورالی") },
        text = { Text("$callerName با تماس ${if (callType == "video") "تصویری" else "صوتی"} با تو تماس گرفته است.") },
        confirmButton = { Button(onClick = onAccept) { Text("پاسخ") } },
        dismissButton = { TextButton(onClick = onReject) { Text("رد تماس") } }
    )
}

@Composable
fun ZiruliActiveCallDialog(
    callType: String,
    callStatus: String,
    coordinator: WebRtcCallCoordinator,
    remoteVideoTrack: VideoTrack?,
    onHangUp: () -> Unit
) {
    var microphoneEnabled by remember(coordinator) { mutableStateOf(true) }
    var cameraEnabled by remember(coordinator) { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onHangUp,
        title = { Text(if (callType == "video") "تماس تصویری زیورالی" else "تماس صوتی زیورالی") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(callStatus, color = Color(0xFF9FE3C8))
                if (callType == "video") {
                    Box(Modifier.fillMaxWidth().height(220.dp).background(Color.Black, RoundedCornerShape(12.dp))) {
                        ZiruliCallVideoSurface(
                            eglBase = coordinator.eglBase,
                            track = remoteVideoTrack,
                            modifier = Modifier.fillMaxWidth().height(220.dp)
                        )
                    }
                    Text("تصویر دوربین من", color = Color.LightGray)
                    Box(Modifier.fillMaxWidth().height(100.dp).background(Color.Black, RoundedCornerShape(12.dp))) {
                        ZiruliCallVideoSurface(
                            eglBase = coordinator.eglBase,
                            track = coordinator.localVideoTrack(),
                            modifier = Modifier.fillMaxWidth().height(100.dp),
                            mirror = true
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = {
                    microphoneEnabled = !microphoneEnabled
                    coordinator.setMicrophoneEnabled(microphoneEnabled)
                }) { Text(if (microphoneEnabled) "قطع میکروفون" else "وصل میکروفون") }
                if (callType == "video") TextButton(onClick = {
                    cameraEnabled = !cameraEnabled
                    coordinator.setCameraEnabled(cameraEnabled)
                }) { Text(if (cameraEnabled) "خاموش‌کردن دوربین" else "روشن‌کردن دوربین") }
                Button(onClick = onHangUp) { Text("پایان تماس") }
            }
        }
    )
}
