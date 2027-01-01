package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    val localTrack = coordinator.localVideoTrack()

    Dialog(
        onDismissRequest = onHangUp,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (callType == "video") {
                if (remoteVideoTrack != null) {
                    ZiruliCallVideoSurface(
                        eglBase = coordinator.eglBase,
                        track = remoteVideoTrack,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (localTrack != null && cameraEnabled) {
                    // While ringing, show the caller's live camera as the full-screen background.
                    ZiruliCallVideoSurface(
                        eglBase = coordinator.eglBase,
                        track = localTrack,
                        modifier = Modifier.fillMaxSize(),
                        mirror = true
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101714)))
                }

                if (remoteVideoTrack != null) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(top = 68.dp, end = 16.dp)
                            .size(width = 112.dp, height = 164.dp)
                            .background(Color(0xFF101714), RoundedCornerShape(14.dp))
                    ) {
                        if (localTrack != null && cameraEnabled) {
                            ZiruliCallVideoSurface(
                                eglBase = coordinator.eglBase,
                                track = localTrack,
                                modifier = Modifier.fillMaxSize(),
                                mirror = true
                            )
                        } else {
                            Text(
                                "دوربین خاموش است",
                                color = Color.White,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
                } else if (!cameraEnabled) {
                    Text(
                        "دوربین شما خاموش است",
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            } else {
                Box(
                    Modifier.fillMaxSize().background(Color(0xFF101714)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Z", color = Color(0xFF00B887), style = androidx.compose.material3.MaterialTheme.typography.displayLarge)
                        Text("تماس صوتی زیورالی", color = Color.White)
                    }
                }
            }

            Text(
                callStatus.ifBlank { "در حال برقراری تماس…" },
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = 26.dp)
                    .background(Color(0x99000000), RoundedCornerShape(18.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )

            Row(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, bottom = 34.dp, top = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        microphoneEnabled = !microphoneEnabled
                        coordinator.setMicrophoneEnabled(microphoneEnabled)
                    },
                    modifier = Modifier.size(64.dp),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF26332E))
                ) {
                    Text(if (microphoneEnabled) "میکروفون" else "وصل صدا")
                }
                Button(
                    onClick = onHangUp,
                    modifier = Modifier.size(72.dp),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFE53935),
                        contentColor = Color.White
                    )
                ) { Text("قطع") }
                if (callType == "video") {
                    Button(
                        onClick = {
                            cameraEnabled = !cameraEnabled
                            coordinator.setCameraEnabled(cameraEnabled)
                        },
                        modifier = Modifier.size(64.dp),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF26332E))
                    ) {
                        Text(if (cameraEnabled) "دوربین" else "وصل تصویر")
                    }
                } else {
                    Spacer(Modifier.width(64.dp))
                }
            }
        }
    }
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
