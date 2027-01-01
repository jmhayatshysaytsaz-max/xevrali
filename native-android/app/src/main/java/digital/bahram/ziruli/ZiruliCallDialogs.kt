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


data class ZiruliGroupCallMemberDisplay(
    val userId: String,
    val displayName: String,
    val microphoneMuted: Boolean,
    val connectionState: String
)

@Composable
fun ZiruliGroupCallDialog(
    groupName: String,
    callStatus: String,
    participants: List<ZiruliGroupCallMemberDisplay>,
    currentUserId: String,
    microphoneMuted: Boolean,
    speakerEnabled: Boolean,
    canEndForEveryone: Boolean,
    onToggleMicrophone: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onLeave: () -> Unit,
    onEndForEveryone: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onLeave,
        title = { Text("تماس صوتی گروه · $groupName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(callStatus, color = Color(0xFF9FE3C8))
                Text("شرکت‌کنندگان · ${participants.size}/4", color = Color.White)
                participants.forEach { participant ->
                    Row(
                        modifier = Modifier.fillMaxWidth().background(
                            Color(0xFF14251E),
                            RoundedCornerShape(12.dp)
                        ).height(48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                participant.displayName + if (participant.userId == currentUserId) " · شما" else "",
                                color = Color.White
                            )
                            Text(participant.connectionState, color = Color(0xFF91B7A5))
                        }
                        Text(
                            if (participant.microphoneMuted) "میکروفون خاموش" else "میکروفون روشن",
                            color = if (participant.microphoneMuted) Color(0xFFFFC078) else Color(0xFF9FE3C8)
                        )
                    }
                }
                if (participants.isEmpty()) {
                    Text("در انتظار اتصال اعضای گروه…", color = Color.LightGray)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                TextButton(onClick = onToggleMicrophone) {
                    Text(if (microphoneMuted) "وصل میکروفون" else "قطع میکروفون")
                }
                TextButton(onClick = onToggleSpeaker) {
                    Text(if (speakerEnabled) "صدای گوشی" else "بلندگو")
                }
                if (canEndForEveryone) {
                    Button(onClick = onEndForEveryone) { Text("پایان برای همه") }
                } else {
                    Button(onClick = onLeave) { Text("خروج از تماس") }
                }
            }
        },
        dismissButton = {
            if (canEndForEveryone) TextButton(onClick = onLeave) { Text("فقط خروج") }
        }
    )
}
