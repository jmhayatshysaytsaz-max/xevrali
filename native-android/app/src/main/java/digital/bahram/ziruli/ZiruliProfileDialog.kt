package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
fun ZiruliProfileDialog(
    profile: ZiruliProfile,
    avatarUrl: String?,
    isOwnProfile: Boolean,
    onDismiss: () -> Unit,
    onChangeAvatar: (() -> Unit)? = null,
    onRemoveAvatar: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("پروفایل کاربر") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = "تصویر پروفایل",
                        modifier = Modifier.size(104.dp).clip(CircleShape)
                    )
                } else {
                    androidx.compose.foundation.layout.Box(
                        Modifier.size(104.dp).clip(CircleShape).background(Color(0xFF174735)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(profile.fullName.trim().take(1).ifBlank { "Z" }, color = Color(0xFF9FE3C8))
                    }
                }
                Text(profile.fullName.ifBlank { "کاربر زیورالی" }, color = Color.White)
                if (profile.handle.isNotBlank()) Text("@\${profile.handle}", color = Color(0xFF9FE3C8))
                Text("شناسه کاربری: \${profile.publicCode.ifBlank { profile.id.take(8) }}", color = Color.LightGray)
                if (profile.bio.isNotBlank()) Text(profile.bio, color = Color.White)
                if (isOwnProfile) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        onChangeAvatar?.let { action -> Button(onClick = action) { Text("تغییر عکس") } }
                        onRemoveAvatar?.let { action -> TextButton(onClick = action) { Text("حذف عکس") } }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}
