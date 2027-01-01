package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    onRemoveAvatar: (() -> Unit)? = null,
    onSaveProfile: ((fullName: String, displayName: String, handle: String, bio: String) -> Unit)? = null,
    saving: Boolean = false
) {
    var fullName by remember(profile.id, profile.fullName) { mutableStateOf(profile.fullName) }
    var displayName by remember(profile.id, profile.displayName) { mutableStateOf(profile.displayName.ifBlank { profile.fullName }) }
    var handle by remember(profile.id, profile.handle) { mutableStateOf(profile.handle) }
    var bio by remember(profile.id, profile.bio) { mutableStateOf(profile.bio) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isOwnProfile) "مدیریت پروفایل من" else "پروفایل کاربر") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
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
                        Text(profile.displayName.ifBlank { profile.fullName }.trim().take(1).ifBlank { "Z" }, color = Color(0xFF9FE3C8))
                    }
                }
                if (isOwnProfile) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it.take(80) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("نام حساب") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it.take(80) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("نام نمایشی") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = handle,
                        onValueChange = { handle = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(24) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("نام کاربری") },
                        prefix = { Text("@") },
                        singleLine = true
                    )
                    Text("نام کاربری فقط هر ۷ روز یک‌بار قابل تغییر است.", color = Color.LightGray)
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { bio = it.take(300) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("معرفی کوتاه") },
                        minLines = 2
                    )
                    Text("شناسه کاربری: ${profile.publicCode.ifBlank { profile.id.take(8) }}", color = Color.LightGray)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        onChangeAvatar?.let { action -> Button(onClick = action, enabled = !saving) { Text("تغییر عکس") } }
                        onRemoveAvatar?.let { action -> TextButton(onClick = action, enabled = !saving) { Text("حذف عکس") } }
                    }
                } else {
                    Text(profile.displayName.ifBlank { profile.fullName }.ifBlank { "کاربر زیورالی" }, color = Color.White)
                    if (profile.fullName.isNotBlank() && profile.fullName != profile.displayName) {
                        Text("نام حساب: ${profile.fullName}", color = Color.LightGray)
                    }
                    if (profile.handle.isNotBlank()) Text("@${profile.handle}", color = Color(0xFF9FE3C8))
                    Text("شناسه کاربری: ${profile.publicCode.ifBlank { profile.id.take(8) }}", color = Color.LightGray)
                    if (profile.bio.isNotBlank()) Text(profile.bio, color = Color.White)
                }
            }
        },
        confirmButton = {
            if (isOwnProfile && onSaveProfile != null) {
                Button(
                    enabled = !saving && fullName.trim().length in 2..80 && displayName.length <= 80 &&
                        (displayName.isBlank() || displayName.trim().length in 2..80) &&
                        handle.matches(Regex("[A-Za-z0-9_]{3,24}")) && bio.length <= 300,
                    onClick = { onSaveProfile(fullName.trim(), displayName.trim(), handle.trim(), bio.trim()) }
                ) { Text(if (saving) "در حال ذخیره…" else "ذخیره تغییرات") }
            } else TextButton(onClick = onDismiss) { Text("بستن") }
        },
        dismissButton = {
            if (isOwnProfile) TextButton(onClick = onDismiss, enabled = !saving) { Text("لغو") }
        }
    )
}
