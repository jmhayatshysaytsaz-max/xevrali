package digital.bahram.ziruli

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Bitmap.CompressFormat
import java.io.ByteArrayOutputStream
import java.io.File
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import coil.compose.AsyncImage

@Composable
fun ConversationActionMenu(
    conversation: ZiruliConversation,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onPage: (String) -> Unit,
    onSearchMessages: () -> Unit,
    onFavorite: () -> Unit,
    onMute: () -> Unit,
    onClear: () -> Unit,
    onLeave: () -> Unit,
    onBlock: () -> Unit,
    onReport: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("جست‌وجوی پیام‌ها") }, onClick = { onDismiss(); onSearchMessages() })
        if (conversation.kind == "group" || conversation.kind == "channel") {
            DropdownMenuItem(text = { Text("افزودن به فهرست") }, onClick = { onDismiss(); onFavorite() })
            DropdownMenuItem(text = { Text("رسانه گروه") }, onClick = { onDismiss(); onPage("media") })
            DropdownMenuItem(text = { Text("اطلاعات گروه") }, onClick = { onDismiss(); onPage("info") })
            DropdownMenuItem(text = { Text("بی‌صدا کردن اعلان‌های این گروه") }, onClick = { onDismiss(); onMute() })
            DropdownMenuItem(text = { Text("تغییر زمینه این گفت‌وگو") }, onClick = { onDismiss(); onPage("theme") })
            DropdownMenuItem(text = { Text("پاک کردن گفت‌وگو") }, onClick = { onDismiss(); onClear() })
            DropdownMenuItem(text = { Text("خروج از گروه") }, onClick = { onDismiss(); onLeave() })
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
    avatarUrl: String? = null,
    onConversationUpdated: () -> Unit = {},
    onBack: () -> Unit,
    onStatus: (String) -> Unit,
    onThemeChanged: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingGroupAvatar by remember(conversation.id) { mutableStateOf<Bitmap?>(null) }
    var showGroupAvatarCrop by remember(conversation.id) { mutableStateOf(false) }
    var showGroupAvatarPreview by remember(conversation.id) { mutableStateOf(false) }
    var groupAvatarSaving by remember(conversation.id) { mutableStateOf(false) }
    var groupCameraFile by remember(conversation.id) { mutableStateOf<File?>(null) }

    fun stageGroupAvatar(bytes: ByteArray, mime: String) {
        if (mime !in setOf("image/jpeg", "image/png", "image/webp") || bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) {
            onStatus("تصویر گروه باید JPG، PNG یا WebP و حداکثر ۵ مگابایت باشد.")
            return
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (bitmap == null) {
            onStatus("خواندن تصویر انتخاب‌شده ممکن نشد.")
            return
        }
        pendingGroupAvatar = bitmap
        showGroupAvatarCrop = true
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val mime = context.contentResolver.getType(uri) ?: throw IllegalStateException("نوع تصویر مشخص نیست.")
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("خواندن تصویر گروه ممکن نشد.")
                }
                stageGroupAvatar(bytes, mime)
            } catch (error: Exception) { onStatus(error.message ?: "انتخاب تصویر گروه ناموفق بود.") }
        }
    }
    val groupCameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = groupCameraFile
        groupCameraFile = null
        if (success && file != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                stageGroupAvatar(bytes, "image/jpeg")
            } catch (error: Exception) {
                onStatus(error.message ?: "خواندن عکس دوربین گروه ممکن نشد.")
            } finally {
                file.delete()
            }
        } else {
            file?.delete()
            onStatus("گرفتن عکس گروه لغو شد.")
        }
    }

    fun launchGroupCameraCapture() {
        try {
            val folder = File(context.cacheDir, "camera")
            if (!folder.exists() && !folder.mkdirs()) {
                throw IllegalStateException("ساخت پوشه موقت دوربین ممکن نشد.")
            }
            val file = File(folder, "ziruli_group_avatar_${System.currentTimeMillis()}.jpg")
            groupCameraFile = file
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            groupCameraPicker.launch(uri)
        } catch (error: Exception) {
            groupCameraFile?.delete()
            groupCameraFile = null
            onStatus(error.message ?: "آماده‌سازی دوربین گروه ناموفق بود.")
        }
    }

    val groupCameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchGroupCameraCapture()
        else onStatus("برای گرفتن عکس گروه باید مجوز دوربین را بدهی.")
    }
    var members by remember(conversation.id) { mutableStateOf<List<ZiruliProfile>>(emptyList()) }
    var media by remember(conversation.id) { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var loading by remember(conversation.id, page) { mutableStateOf(true) }
    var groupTitle by remember(conversation.id) { mutableStateOf(conversation.title) }
    var groupDescription by remember(conversation.id) { mutableStateOf(conversation.description) }
    var inviteCode by remember(conversation.id) { mutableStateOf("") }
    var groupAllowMessages by remember(conversation.id, conversation.groupAllowMessages) { mutableStateOf(conversation.groupAllowMessages) }
    var groupAllowMedia by remember(conversation.id, conversation.groupAllowMedia) { mutableStateOf(conversation.groupAllowMedia) }
    var groupAllowFiles by remember(conversation.id, conversation.groupAllowFiles) { mutableStateOf(conversation.groupAllowFiles) }
    var groupAllowGroupCalls by remember(conversation.id, conversation.groupAllowGroupCalls) { mutableStateOf(conversation.groupAllowGroupCalls) }
    var groupAllowImages by remember(conversation.id, conversation.groupAllowImages) { mutableStateOf(conversation.groupAllowImages) }
    var groupAllowVideos by remember(conversation.id, conversation.groupAllowVideos) { mutableStateOf(conversation.groupAllowVideos) }
    var groupAllowVoiceMessages by remember(conversation.id, conversation.groupAllowVoiceMessages) { mutableStateOf(conversation.groupAllowVoiceMessages) }
    var groupAllowGroupVideoCalls by remember(conversation.id, conversation.groupAllowGroupVideoCalls) { mutableStateOf(conversation.groupAllowGroupVideoCalls) }
    var groupAllowJoinGroupCalls by remember(conversation.id, conversation.groupAllowJoinGroupCalls) { mutableStateOf(conversation.groupAllowJoinGroupCalls) }

    fun saveGroupPermissionChanges(
        messages: Boolean = groupAllowMessages,
        media: Boolean = groupAllowMedia,
        files: Boolean = groupAllowFiles,
        calls: Boolean = groupAllowGroupCalls,
        images: Boolean = groupAllowImages,
        videos: Boolean = groupAllowVideos,
        voices: Boolean = groupAllowVoiceMessages,
        videoCalls: Boolean = groupAllowGroupVideoCalls,
        joinCalls: Boolean = groupAllowJoinGroupCalls
    ) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.updateGroupPermissions(
                        conversation.id, messages, media, files, calls,
                        images, videos, voices, videoCalls, joinCalls
                    )
                }
                groupAllowMessages = messages
                groupAllowMedia = media
                groupAllowFiles = files
                groupAllowGroupCalls = calls
                groupAllowImages = images
                groupAllowVideos = videos
                groupAllowVoiceMessages = voices
                groupAllowGroupVideoCalls = videoCalls
                groupAllowJoinGroupCalls = joinCalls
                onConversationUpdated()
                onStatus("مجوزهای گروه ذخیره شدند.")
            } catch (error: Exception) {
                onStatus(error.message ?: "ذخیره مجوزهای گروه ناموفق بود.")
            }
        }
    }
    val currentMember = members.firstOrNull { it.id == userId }
    val canManageGroupInvites = currentMember?.role == "owner" ||
        (currentMember?.role == "admin" && (currentMember.adminPermissions["add_members"] ?: true))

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

    if (showGroupAvatarCrop && pendingGroupAvatar != null) {
        AvatarCropDialog(
            sourceBitmap = pendingGroupAvatar!!,
            onDismiss = {
                showGroupAvatarCrop = false
                pendingGroupAvatar = null
            },
            onConfirm = { cropped ->
                pendingGroupAvatar = cropped
                showGroupAvatarCrop = false
                showGroupAvatarPreview = true
            }
        )
    }
    if (showGroupAvatarPreview && pendingGroupAvatar != null) {
        AlertDialog(
            onDismissRequest = {
                if (!groupAvatarSaving) {
                    showGroupAvatarPreview = false
                    pendingGroupAvatar = null
                }
            },
            title = { Text("پیش‌نمایش عکس گروه") },
            text = {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Image(
                        bitmap = pendingGroupAvatar!!.asImageBitmap(),
                        contentDescription = "پیش‌نمایش عکس گروه",
                        modifier = Modifier.size(180.dp).clip(CircleShape)
                    )
                    Text("تصویر مربعی را بررسی کن و سپس ذخیره کن.")
                }
            },
            confirmButton = {
                Button(
                    enabled = !groupAvatarSaving,
                    onClick = {
                        val selectedBitmap = pendingGroupAvatar ?: return@Button
                        scope.launch {
                            groupAvatarSaving = true
                            try {
                                val output = ByteArrayOutputStream()
                                selectedBitmap.compress(CompressFormat.JPEG, 90, output)
                                withContext(Dispatchers.IO) {
                                    client.updateGroupAvatar(conversation.id, userId, "image/jpeg", output.toByteArray(), conversation.avatarPath)
                                }
                                showGroupAvatarPreview = false
                                pendingGroupAvatar = null
                                onConversationUpdated()
                                onStatus("عکس گروه ذخیره و برای اعضا به‌روزرسانی شد.")
                            } catch (error: Exception) {
                                onStatus(error.message ?: "ذخیره عکس گروه ناموفق بود.")
                            } finally { groupAvatarSaving = false }
                        }
                    }
                ) { Text(if (groupAvatarSaving) "در حال ذخیره…" else "تأیید و ذخیره") }
            },
            dismissButton = {
                TextButton(
                    enabled = !groupAvatarSaving,
                    onClick = {
                        showGroupAvatarPreview = false
                        pendingGroupAvatar = null
                    }
                ) { Text("لغو") }
            }
        )
    }

    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                when (page) {
                    "info" -> if (conversation.kind == "direct") "اطلاعات کاربر" else "اطلاعات گروه"
                    "media" -> "رسانه گروه"
                    else -> "زمینه گفت‌وگو"
                },
                color = Color(0xFF00B887),
                style = MaterialTheme.typography.titleMedium
            )
            TextButton(onClick = onBack) { Text("بازگشت به چت") }
        }
        if (page == "info" && conversation.kind != "direct") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                if (!avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = "تصویر گروه",
                        modifier = Modifier.size(72.dp).clip(CircleShape)
                    )
                } else {
                    Surface(
                        color = Color(0xFF174735),
                        shape = CircleShape,
                        modifier = Modifier.size(72.dp)
                    ) {
                        androidx.compose.foundation.layout.Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                            Text(conversation.title.take(1).ifBlank { "Z" }, color = Color(0xFF9FE3C8), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(conversation.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(conversation.description.ifBlank { "توضیحی برای این گروه ثبت نشده است." }, color = Color.LightGray)
                    Text(
                        "اعضا: ${members.size} · مدیران: ${members.count { it.role == "owner" || it.role == "admin" }}",
                        color = Color(0xFF9FE3C8),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            val myRole = currentMember?.role
            val myAdminPermissions = currentMember?.adminPermissions.orEmpty()
            val canChangeGroupName = myRole == "owner" || (myRole == "admin" && (myAdminPermissions["change_group_name"] ?: true))
            val canChangeGroupDescription = myRole == "owner" || (myRole == "admin" && (myAdminPermissions["change_group_description"] ?: true))
            val canChangeGroupPhoto = myRole == "owner" || (myRole == "admin" && (myAdminPermissions["change_group_photo"] ?: true))
            val canManageGroupPermissions = myRole == "owner" || (myRole == "admin" && (myAdminPermissions["manage_group_permissions"] ?: true))
            if (myRole == "owner" || myRole == "admin") {
                if (canChangeGroupName || canChangeGroupDescription) {
                    Text("ویرایش مشخصات گروه", color = Color(0xFF9FE3C8))
                    OutlinedTextField(
                        value = groupTitle,
                        onValueChange = { groupTitle = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("نام گروه") },
                        singleLine = true,
                        enabled = canChangeGroupName
                    )
                    OutlinedTextField(
                        value = groupDescription,
                        onValueChange = { groupDescription = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("توضیحات گروه") },
                        minLines = 2,
                        enabled = canChangeGroupDescription
                    )
                    Button(onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    client.updateGroupDetails(conversation.id, groupTitle, groupDescription)
                                }
                                onConversationUpdated()
                                onStatus("اطلاعات گروه ذخیره و به‌روزرسانی شد.")
                            } catch (error: Exception) {
                                onStatus(error.message ?: "ویرایش گروه ناموفق بود.")
                            }
                        }
                    }) { Text("ذخیره مشخصات گروه") }
                }
                if (canChangeGroupPhoto) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { avatarPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }) { Text("انتخاب از گالری") }
                        Button(onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                launchGroupCameraCapture()
                            } else groupCameraPermission.launch(Manifest.permission.CAMERA)
                        }) { Text("گرفتن عکس") }
                    }
                    if (!conversation.avatarPath.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            client.removeGroupAvatar(conversation.id, conversation.avatarPath)
                                        }
                                        onConversationUpdated()
                                        onStatus("عکس گروه حذف شد.")
                                    } catch (error: Exception) {
                                        onStatus(error.message ?: "حذف عکس گروه ناموفق بود.")
                                    }
                                }
                            }
                        ) { Text("حذف عکس گروه") }
                    }
                }
                if (canManageGroupPermissions) {
                    Text("مجوزهای کلی گروه", color = Color(0xFF9FE3C8), style = MaterialTheme.typography.titleSmall)
                    GroupPermissionSwitch("ارسال پیام متنی", groupAllowMessages) { saveGroupPermissionChanges(messages = it) }
                    GroupPermissionSwitch("ارسال رسانه", groupAllowMedia) { saveGroupPermissionChanges(media = it) }
                    GroupPermissionSwitch("ارسال عکس", groupAllowImages) { saveGroupPermissionChanges(images = it) }
                    GroupPermissionSwitch("ارسال ویدئو", groupAllowVideos) { saveGroupPermissionChanges(videos = it) }
                    GroupPermissionSwitch("ارسال پیام صوتی", groupAllowVoiceMessages) { saveGroupPermissionChanges(voices = it) }
                    GroupPermissionSwitch("ارسال فایل", groupAllowFiles) { saveGroupPermissionChanges(files = it) }
                    GroupPermissionSwitch("شروع تماس صوتی گروهی", groupAllowGroupCalls) { saveGroupPermissionChanges(calls = it) }
                    GroupPermissionSwitch("ورود اعضا به تماس صوتی", groupAllowJoinGroupCalls) { saveGroupPermissionChanges(joinCalls = it) }
                    GroupPermissionSwitch("تماس تصویری گروهی (تا راه‌اندازی رسانه)", groupAllowGroupVideoCalls, enabled = false) { saveGroupPermissionChanges(videoCalls = it) }
                }
            }
        }
        if (page == "info" && conversation.kind != "direct" && canManageGroupInvites) {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)
                    .background(Color(0xFF10261E), RoundedCornerShape(16.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("مدیریت دعوت‌های گروه", color = Color(0xFF9FE3C8), style = MaterialTheme.typography.titleSmall)
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                inviteCode = withContext(Dispatchers.IO) {
                                    client.createConversationInvite(conversation.id, 168)
                                }
                                onStatus("کد دعوت گروه ساخته شد.")
                            } catch (error: Exception) {
                                onStatus(error.message ?: "ساخت کد دعوت ناموفق بود.")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50.dp)
                ) { Text("ساخت کد دعوت · اعتبار ۷ روز") }
                if (inviteCode.isNotBlank()) {
                    Text("کد دعوت: $inviteCode", color = Color.White)
                    Button(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "کد دعوت گروه زیورالی: $inviteCode")
                            context.startActivity(Intent.createChooser(share, "اشتراک‌گذاری دعوت گروه"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50.dp)
                    ) { Text("اشتراک‌گذاری دعوت") }
                }
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.revokeConversationInvites(conversation.id) }
                                inviteCode = ""
                                onStatus("دعوت‌های فعال گروه لغو شدند.")
                            } catch (error: Exception) {
                                onStatus(error.message ?: "لغو دعوت‌ها ناموفق بود.")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50.dp)
                ) { Text("لغو دعوت‌های فعال") }
            }
        } else if (page == "info" && conversation.kind != "direct" && !loading) {
            Text("مدیریت کدهای دعوت فقط در اختیار مدیران گروه است.", color = Color.LightGray)
        }
        when (page) {
            "info" -> {
                if (loading) Text("در حال دریافت اطلاعات…", color = Color.LightGray)
                else LazyColumn {
                    items(members, key = { it.id }) { member ->
                        Surface(
                            color = Color(0xFF14201B),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(member.displayName.ifBlank { member.fullName }.ifBlank { member.handle.ifBlank { "کاربر" } }, color = Color.White, fontWeight = FontWeight.SemiBold)
                                if (member.handle.isNotBlank()) Text("@" + member.handle, color = Color(0xFF9FE3C8))
                                if (conversation.kind != "direct") {
                                    Text(when (member.role) { "owner" -> "مدیر اصلی"; "admin" -> "مدیر"; else -> "عضو" }, color = Color.LightGray)
                                }
                                if (member.bio.isNotBlank()) Text(member.bio, color = Color.LightGray)
                                val myProfile = members.firstOrNull { it.id == userId }
                                val myRole = myProfile?.role
                                val myAdminPermissions = myProfile?.adminPermissions.orEmpty()
                                val canRestrictMembers = myRole == "owner" ||
                                    (myRole == "admin" && (myAdminPermissions["restrict_members"] ?: true))
                                val canRemoveMembers = myRole == "owner" ||
                                    (myRole == "admin" && (myAdminPermissions["remove_members"] ?: true))
                                val canAppointAdmins = myRole == "owner" ||
                                    (myRole == "admin" && (myAdminPermissions["appoint_admin"] ?: true))
                                val canManageTarget = member.id != userId &&
                                    (myRole == "owner" || (myRole == "admin" && member.role == "member" &&
                                        (canRestrictMembers || canRemoveMembers || canAppointAdmins)))
                                if (conversation.kind != "direct" && canManageTarget) {
                                    if (canRestrictMembers) {
                                    Text("مجوزهای مستقل این عضو", color = Color(0xFF9FE3C8), style = MaterialTheme.typography.labelLarge)
                                    fun saveMemberRestrictions(
                                        messages: Boolean = member.canSendMessages,
                                        mediaAllowed: Boolean = member.canSendMedia,
                                        filesAllowed: Boolean = member.canSendFiles,
                                        linksAllowed: Boolean = member.canSendLinks,
                                        imagesAllowed: Boolean = member.canSendImages,
                                        videosAllowed: Boolean = member.canSendVideos,
                                        voiceAllowed: Boolean = member.canSendVoiceMessages,
                                        startCallsAllowed: Boolean = member.canStartGroupCalls,
                                        joinCallsAllowed: Boolean = member.canJoinGroupCalls
                                    ) {
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) {
                                                    client.setMemberRestrictions(
                                                        conversation.id, member.id, userId,
                                                        messages, mediaAllowed, filesAllowed, linksAllowed,
                                                        imagesAllowed, videosAllowed, voiceAllowed,
                                                        startCallsAllowed, joinCallsAllowed
                                                    )
                                                }
                                                members = withContext(Dispatchers.IO) {
                                                    client.loadConversationMembers(conversation.id)
                                                }
                                                onStatus("مجوز عضو به‌روزرسانی شد.")
                                            } catch (error: Exception) {
                                                onStatus(error.message ?: "تغییر مجوز عضو ناموفق بود.")
                                            }
                                        }
                                    }
                                    GroupPermissionSwitch("ارسال پیام", member.canSendMessages) {
                                        saveMemberRestrictions(messages = it)
                                    }
                                    GroupPermissionSwitch("ارسال عکس و رسانه", member.canSendMedia) {
                                        saveMemberRestrictions(mediaAllowed = it)
                                    }
                                    GroupPermissionSwitch("ارسال فایل", member.canSendFiles) {
                                        saveMemberRestrictions(filesAllowed = it)
                                    }
                                    GroupPermissionSwitch("ارسال پیوند", member.canSendLinks) {
                                        saveMemberRestrictions(linksAllowed = it)
                                    }
                                    GroupPermissionSwitch("ارسال عکس", member.canSendImages) {
                                        saveMemberRestrictions(imagesAllowed = it)
                                    }
                                    GroupPermissionSwitch("ارسال ویدئو", member.canSendVideos) {
                                        saveMemberRestrictions(videosAllowed = it)
                                    }
                                    GroupPermissionSwitch("ارسال پیام صوتی", member.canSendVoiceMessages) {
                                        saveMemberRestrictions(voiceAllowed = it)
                                    }
                                    GroupPermissionSwitch("شروع تماس صوتی گروهی", member.canStartGroupCalls) {
                                        saveMemberRestrictions(startCallsAllowed = it)
                                    }
                                    GroupPermissionSwitch("ورود به تماس صوتی گروهی", member.canJoinGroupCalls) {
                                        saveMemberRestrictions(joinCallsAllowed = it)
                                    }
                                    }
                                    if (myRole == "owner" && member.role == "admin") {
                                        Text("اختیارات اختصاصی این مدیر", color = Color(0xFF9FE3C8), style = MaterialTheme.typography.labelLarge)
                                        fun saveAdminPermission(key: String, enabled: Boolean) {
                                            val next = member.adminPermissions.toMutableMap().apply { put(key, enabled) }
                                            scope.launch {
                                                try {
                                                    withContext(Dispatchers.IO) {
                                                        client.setAdminPermissions(conversation.id, member.id, next)
                                                    }
                                                    members = withContext(Dispatchers.IO) {
                                                        client.loadConversationMembers(conversation.id)
                                                    }
                                                    onStatus("اختیار مدیر به‌روزرسانی شد.")
                                                } catch (error: Exception) {
                                                    onStatus(error.message ?: "ذخیره اختیار مدیر ناموفق بود.")
                                                }
                                            }
                                        }
                                        GroupPermissionSwitch("تغییر نام گروه", member.adminPermissions["change_group_name"] ?: true) {
                                            saveAdminPermission("change_group_name", it)
                                        }
                                        GroupPermissionSwitch("تغییر عکس گروه", member.adminPermissions["change_group_photo"] ?: true) {
                                            saveAdminPermission("change_group_photo", it)
                                        }
                                        GroupPermissionSwitch("تغییر توضیحات گروه", member.adminPermissions["change_group_description"] ?: true) {
                                            saveAdminPermission("change_group_description", it)
                                        }
                                        GroupPermissionSwitch("افزودن اعضا / دعوت", member.adminPermissions["add_members"] ?: true) {
                                            saveAdminPermission("add_members", it)
                                        }
                                        GroupPermissionSwitch("حذف و مسدودکردن اعضا", member.adminPermissions["remove_members"] ?: true) {
                                            saveAdminPermission("remove_members", it)
                                        }
                                        GroupPermissionSwitch("تعیین مدیر جدید", member.adminPermissions["appoint_admin"] ?: true) {
                                            saveAdminPermission("appoint_admin", it)
                                        }
                                        GroupPermissionSwitch("محدودکردن اعضا", member.adminPermissions["restrict_members"] ?: true) {
                                            saveAdminPermission("restrict_members", it)
                                        }
                                        GroupPermissionSwitch("مدیریت مجوزهای گروه", member.adminPermissions["manage_group_permissions"] ?: true) {
                                            saveAdminPermission("manage_group_permissions", it)
                                        }
                                        GroupPermissionSwitch("شروع تماس صوتی گروهی", member.adminPermissions["start_group_calls"] ?: true) {
                                            saveAdminPermission("start_group_calls", it)
                                        }
                                        GroupPermissionSwitch("ورود به تماس صوتی گروهی", member.adminPermissions["join_group_calls"] ?: true) {
                                            saveAdminPermission("join_group_calls", it)
                                        }
                                        GroupPermissionSwitch(
                                            "مدیریت شرکت‌کنندگان تماس (هنوز فعال نیست)",
                                            member.adminPermissions["manage_call_participants"] ?: true,
                                            enabled = false
                                        ) { saveAdminPermission("manage_call_participants", it) }
                                    }
                                    if (canAppointAdmins && member.role == "member") {
                                        Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, "promote_admin") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus("عضو به مدیر ارتقا یافت.") } catch (error: Exception) { onStatus(error.message ?: "ارتقای مدیر ناموفق بود.") } } }) { Text("ارتقای مدیر") }
                                    }
                                    if (myRole == "owner" && member.role == "admin") {
                                        Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, "demote_admin") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus("دسترسی مدیریت عضو برداشته شد.") } catch (error: Exception) { onStatus(error.message ?: "کاهش دسترسی ناموفق بود.") } } }) { Text("عزل مدیر") }
                                    }
                                    if (canRemoveMembers) {
                                        Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, if (member.bannedAt == null) "ban_member" else "unban_member") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus(if (member.bannedAt == null) "عضو از گروه مسدود شد." else "مسدودیت عضو برداشته شد.") } catch (error: Exception) { onStatus(error.message ?: "تغییر وضعیت مسدودسازی ناموفق بود.") } } }) { Text(if (member.bannedAt == null) "مسدود کردن" else "رفع مسدودیت") }
                                        Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { client.manageGroupMember(conversation.id, member.id, "remove_member") }; members = withContext(Dispatchers.IO) { client.loadConversationMembers(conversation.id) }; onStatus("عضو از گروه حذف شد.") } catch (error: Exception) { onStatus(error.message ?: "حذف عضو ناموفق بود.") } } }) { Text("حذف عضو") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "media" -> {
                if (loading) Text("در حال دریافت رسانه‌ها…", color = Color.LightGray)
                else if (media.isEmpty()) Text("هنوز رسانه‌ای در این گروه ارسال نشده است.", color = Color.LightGray)
                else LazyColumn {
                    items(media, key = { it.id }) { item ->
                        Surface(
                            color = Color(0xFF14201B),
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
                                Text(if (item.attachmentMimeType?.startsWith("image/") == true) "▧" else "📎", color = Color(0xFF00B887))
                                Column {
                                    Text(item.body, color = Color.White)
                                    Text(item.createdAt, color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            "theme" -> {
                Text("زمینه موردنظرت را انتخاب کن:", color = Color.LightGray)
                listOf(
                    "default" to "پیش‌فرض",
                    "emerald" to "زمردی",
                    "midnight" to "نیمه‌شب",
                    "wood" to "چوبی",
                    "ocean" to "اقیانوسی"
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


@androidx.compose.runtime.Composable
private fun GroupPermissionSwitch(
    label: String,
    allowed: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = allowed, onCheckedChange = onChange, enabled = enabled)
    }
}
