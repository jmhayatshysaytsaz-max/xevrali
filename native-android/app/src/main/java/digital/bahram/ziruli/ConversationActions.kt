package digital.bahram.ziruli

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ConversationActionMenu(
    conversation: ZiruliConversation,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onPage: (String) -> Unit,
    onFavorite: () -> Unit,
    onMute: () -> Unit,
    onClear: () -> Unit,
    onLeave: () -> Unit,
    onBlock: () -> Unit,
    onReport: () -> Unit
) {
    val containerLabel = if (conversation.kind == "channel") "کانال" else "گروه"
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (conversation.kind == "group" || conversation.kind == "channel") {
            DropdownMenuItem(text = { Text("افزودن به فهرست") }, onClick = { onDismiss(); onFavorite() })
            DropdownMenuItem(text = { Text("رسانه $containerLabel") }, onClick = { onDismiss(); onPage("media") })
            DropdownMenuItem(text = { Text("اطلاعات $containerLabel") }, onClick = { onDismiss(); onPage("info") })
            DropdownMenuItem(text = { Text("بی‌صدا کردن اعلان‌های این $containerLabel") }, onClick = { onDismiss(); onMute() })
            DropdownMenuItem(text = { Text("تغییر زمینه این گفت‌وگو") }, onClick = { onDismiss(); onPage("theme") })
            DropdownMenuItem(text = { Text("پاک کردن گفت‌وگو") }, onClick = { onDismiss(); onClear() })
            DropdownMenuItem(text = { Text("خروج از $containerLabel") }, onClick = { onDismiss(); onLeave() })
        } else {
            DropdownMenuItem(text = { Text("اطلاعات کاربر") }, onClick = { onDismiss(); onPage("info") })
            DropdownMenuItem(text = { Text("تغییر زمینه این گفت‌وگو") }, onClick = { onDismiss(); onPage("theme") })
            DropdownMenuItem(text = { Text("پاک کردن گفت‌وگو") }, onClick = { onDismiss(); onClear() })
            DropdownMenuItem(text = { Text("مسدود کردن کاربر") }, onClick = { onDismiss(); onBlock() })
            DropdownMenuItem(text = { Text("گزارش کاربر") }, onClick = { onDismiss(); onReport() })
        }
    }
}

@Composable
fun ConversationDetailsPage(
    conversation: ZiruliConversation,
    page: String,
    client: SupabaseMessagingClient,
    userId: String,
    onBack: () -> Unit,
    onStatus: (String) -> Unit,
    onThemeChanged: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val mime = context.contentResolver.getType(uri) ?: throw IllegalStateException("نوع تصویر مشخص نیست.")
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("خواندن تصویر گروه ممکن نشد.")
                }
                withContext(Dispatchers.IO) { client.updateGroupAvatar(conversation.id, userId, mime, bytes) }
                onStatus("تصویر گروه ذخیره شد. برای دیدن آن فهرست گفتگوها را تازه‌سازی کن.")
            } catch (error: Exception) { onStatus(error.message ?: "تغییر تصویر گروه ناموفق بود.") }
        }
    }
    var members by remember(conversation.id) { mutableStateOf<List<ZiruliProfile>>(emptyList()) }
    var media by remember(conversation.id) { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var loading by remember(conversation.id, page) { mutableStateOf(true) }
    var groupTitle by remember(conversation.id) { mutableStateOf(conversation.title) }
    var groupDescription by remember(conversation.id) { mutableStateOf(conversation.description) }

    LaunchedEffect(conversation.id, page) {
        loading = true
        try {
            if (page == "info") members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }
            if (page == "media") media = withContext(Dispatchers.IO) {
                client.loadConversationMedia(conversation.id, 500)
            }
        } catch (error: Exception) {
            onStatus(error.message ?: "بارگذاری اطلاعات ناموفق بود.")
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                when (page) {
                    "info" -> if (conversation.kind == "direct") "اطلاعات کاربر" else "اطلاعات " + if (conversation.kind == "channel") "کانال" else "گروه"
                    "media" -> "رسانه " + if (conversation.kind == "channel") "کانال" else "گروه"
                    else -> "زمینه گفت‌وگو"
                },
                color = Color(0xFF128C7E),
                style = MaterialTheme.typography.titleMedium
            )
            TextButton(onClick = onBack) { Text("بازگشت به چت") }
        }
        if (page == "info" && conversation.kind != "direct") {
            val myRole = members.firstOrNull { it.id == userId }?.role
            if (myRole == "owner" || myRole == "admin") {
                Text("ویرایش مشخصات " + if (conversation.kind == "channel") "کانال" else "گروه", color = Color(0xFF667781))
                OutlinedTextField(value = groupTitle, onValueChange = { groupTitle = it }, modifier = Modifier.fillMaxWidth(), label = { Text(if (conversation.kind == "channel") "نام کانال" else "نام گروه") }, singleLine = true)
                OutlinedTextField(value = groupDescription, onValueChange = { groupDescription = it }, modifier = Modifier.fillMaxWidth(), label = { Text("توضیحات " + if (conversation.kind == "channel") "کانال" else "گروه") }, minLines = 2)
                Button(onClick = { avatarPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }) { Text("تغییر تصویر " + if (conversation.kind == "channel") "کانال" else "گروه") }
                Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.updateGroupDetails(conversation.id, groupTitle, groupDescription) }; onStatus("اطلاعات " + (if (conversation.kind == "channel") "کانال" else "گروه") + " ذخیره شد.") } catch (error: Exception) { onStatus(error.message ?: "ویرایش گروه ناموفق بود.") } } }) { Text("ذخیره مشخصات " + if (conversation.kind == "channel") "کانال" else "گروه") }
            }
        }
        when (page) {
            "info" -> {
                if (loading) Text("در حال دریافت اطلاعات…", color = Color(0xFF667781))
                else LazyColumn {
                    items(members, key = { it.id }) { member ->
                        Surface(
                            color = Color(0xFFFFFFFF),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(member.fullName.ifBlank { member.handle.ifBlank { "کاربر" } }, color = Color(0xFF111B21), fontWeight = FontWeight.SemiBold)
                                if (member.handle.isNotBlank()) Text("@" + member.handle, color = Color(0xFF667781))
                                if (conversation.kind != "direct") {
                                    Text(when (member.role) { "owner" -> "مدیر اصلی"; "admin" -> "مدیر"; else -> "عضو" }, color = Color(0xFF667781))
                                }
                                if (member.bio.isNotBlank()) Text(member.bio, color = Color(0xFF667781))
                                val myRole = members.firstOrNull { it.id == userId }?.role
                                if (conversation.kind != "direct" && member.id != userId && (myRole == "owner" || myRole == "admin")) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.setMemberRestrictions(conversation.id, member.id, userId, true, true, true, true) }; onStatus("محدودیت‌های عضو اعمال شد.") } catch (error: Exception) { onStatus(error.message ?: "اعمال محدودیت ناموفق بود.") } } }) { Text("محدودسازی") }
                                        Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.setMemberRestrictions(conversation.id, member.id, userId, false, false, false, false) }; onStatus("محدودیت‌های عضو برداشته شد.") } catch (error: Exception) { onStatus(error.message ?: "رفع محدودیت ناموفق بود.") } } }) { Text("رفع محدودیت") }
                                        if (myRole == "owner" && member.role == "member") Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, "promote_admin") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus("عضو به مدیر ارتقا یافت.") } catch (error: Exception) { onStatus(error.message ?: "ارتقای مدیر ناموفق بود.") } } }) { Text("ارتقای مدیر") }
                                        if (myRole == "owner" && member.role == "admin") Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, "demote_admin") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus("دسترسی مدیریت عضو برداشته شد.") } catch (error: Exception) { onStatus(error.message ?: "کاهش دسترسی ناموفق بود.") } } }) { Text("عزل مدیر") }
                                        if (member.role != "admin" || myRole == "owner") Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, if (member.bannedAt == null) "ban_member" else "unban_member") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus(if (member.bannedAt == null) "عضو از گروه مسدود شد." else "مسدودیت عضو برداشته شد.") } catch (error: Exception) { onStatus(error.message ?: "تغییر وضعیت مسدودسازی ناموفق بود.") } } }) { Text(if (member.bannedAt == null) "مسدود کردن" else "رفع مسدودیت") }
                                        if (member.role != "admin" || myRole == "owner") Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, "remove_member") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus("عضو از گروه حذف شد.") } catch (error: Exception) { onStatus(error.message ?: "حذف عضو ناموفق بود.") } } }) { Text("حذف عضو") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "media" -> {
                if (loading) Text("در حال دریافت رسانه‌ها…", color = Color(0xFF667781))
                else if (media.isEmpty()) Text("هنوز رسانه‌ای در این گروه ارسال نشده است.", color = Color(0xFF667781))
                else LazyColumn {
                    items(media, key = { it.id }) { item ->
                        Surface(
                            color = Color(0xFFFFFFFF),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                scope.launch {
                                    try {
                                        val url = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(item.attachmentPath!!) }
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    } catch (error: Exception) {
                                        onStatus(error.message ?: "بازکردن رسانه ناموفق بود.")
                                    }
                                }
                            }
                        ) {
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if (item.attachmentMimeType?.startsWith("image/") == true) "▧" else "📎", color = Color(0xFF128C7E))
                                Column {
                                    Text(item.body, color = Color(0xFF111B21))
                                    Text(item.createdAt, color = Color(0xFF667781), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            "theme" -> {
                Text("زمینه موردنظرت را انتخاب کن:", color = Color(0xFF667781))
                listOf(
                    "default" to "زمینه روشن استاندارد"
                ).forEach { (key, label) ->
                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        client.setConversationPreference(conversation.id, userId, theme = key)
                                    }
                                    onStatus("زمینه گفت‌وگو تغییر کرد.")
                                    onThemeChanged(key)
                                    onBack()
                                } catch (error: Exception) {
                                    onStatus(error.message ?: "تغییر زمینه ناموفق بود.")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    ) { Text(label) }
                }
            }
        }
    }
}

@Composable
fun ClearConversationDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    if (visible) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("پاک کردن گفت‌وگو") },
            text = { Text("این گفت‌وگو فقط از فهرست خودت پنهان می‌شود؛ پیام‌های دیگر اعضا حذف نمی‌شوند.") },
            confirmButton = { TextButton(onClick = onConfirm) { Text("پاک کن") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
        )
    }
}
