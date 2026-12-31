package digital.bahram.ziruli
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ChatHomeScreen(userId: String, accessToken: String, onSignOut: () -> Unit) {
    val client = remember(accessToken) { SupabaseMessagingClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken) }
    var conversations by remember { mutableStateOf<List<ZiruliConversation>>(emptyList()) }
    var messages by remember { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var selected by remember { mutableStateOf<ZiruliConversation?>(null) }
    var draft by remember { mutableStateOf("") }
    var editingMessageId by remember { mutableStateOf<String?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var targetUserId by remember { mutableStateOf("") }
    var groupTitle by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var myHandle by remember { mutableStateOf<String?>(null) }
    var newHandle by remember { mutableStateOf("") }
    var inviteResult by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("در حال دریافت گفتگوها…") }
    var showMore by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddContact by remember { mutableStateOf(false) }
    var newContactCode by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf("") }
    var publicCode by remember { mutableStateOf("") }
    var newPublicCode by remember { mutableStateOf("") }
    var publicCodeConfirmed by remember { mutableStateOf(false) }
    var avatarUrl by remember { mutableStateOf<String?>(null) }
    var avatarBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var libraryFiles by remember { mutableStateOf<List<Pair<ZiruliConversation, ZiruliMessage>>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val profileComplete = !myHandle.isNullOrBlank() && publicCodeConfirmed
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("خواندن عکس ممکن نشد.")
                }
                avatarUrl = withContext(Dispatchers.IO) { client.uploadProfileAvatar(userId, bytes) }
                status = "عکس پروفایل ذخیره شد."
            } catch (e: Exception) { status = e.message ?: "ذخیره عکس ناموفق بود." }
        }
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = selected
        if (uri != null && target != null) {
            scope.launch {
                try {
                    val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else "attachment" }
                        ?: "attachment"
                    val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("خواندن فایل ممکن نشد.")
                    }
                    withContext(Dispatchers.IO) { client.sendAttachment(target.id, userId, fileName, mimeType, bytes) }
                    val refreshed = withContext(Dispatchers.IO) { client.loadMessages(target.id) }
                    messages = refreshed
                    try { withContext(Dispatchers.IO) { client.markMessagesRead(refreshed, userId) } }
                    catch (_: Exception) { }
                    status = "فایل ارسال شد."
                } catch (e: Exception) { status = e.message ?: "ارسال فایل ناموفق بود" }
            }
        }
    }

    fun refreshConversations() {
        scope.launch {
            busy = true
            try {
                conversations = withContext(Dispatchers.IO) { client.loadConversations(userId) }
                status = if (conversations.isEmpty()) "هنوز گفتگویی نداری." else ""
            } catch (e: Exception) { status = e.message ?: "خطا در دریافت گفتگوها" }
            finally { busy = false }
        }
    }
    fun refreshMessages(conversation: ZiruliConversation) {
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { client.loadMessages(conversation.id) }
                messages = loaded
                try { withContext(Dispatchers.IO) { client.markMessagesRead(loaded, userId) } }
                catch (_: Exception) { }
                status = ""
            } catch (e: Exception) { status = e.message ?: "خطا در دریافت پیام‌ها" }
        }
    }
    LaunchedEffect(userId, accessToken) {
        refreshConversations()
        try {
            val profile = withContext(Dispatchers.IO) { client.loadMyProfile(userId) }
            myHandle = profile.optString("handle").takeIf { it.isNotBlank() && it != "null" }
            profileName = profile.optString("full_name").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            publicCode = profile.optString("public_code").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            publicCodeConfirmed = profile.optBoolean("public_code_confirmed", false)
            newPublicCode = publicCode
            val path = profile.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" }
            if (path != null) avatarUrl = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(path) }
        } catch (_: Exception) { }
    }
    LaunchedEffect(avatarUrl) {
        avatarBitmap = withContext(Dispatchers.IO) {
            runCatching {
                if (avatarUrl.isNullOrBlank()) null else java.net.URL(avatarUrl).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    LaunchedEffect(selectedTab, conversations) {
        if (selectedTab == 1 && conversations.isNotEmpty()) {
            libraryFiles = withContext(Dispatchers.IO) {
                conversations.flatMap { conversation ->
                    runCatching { client.loadMessages(conversation.id).filter { it.attachmentPath != null }.map { conversation to it } }.getOrDefault(emptyList())
                }
            }
        }
    }
    LaunchedEffect(selected?.id) {
        while (selected != null) {
            delay(6000)
            selected?.let { refreshMessages(it) }
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF080B0A)).padding(16.dp)) {
        Row(Modifier.fillMaxWidth().background(Color(0xFF101A16)).padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("ZIRULI", color = Color(0xFF00B887), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showMore = !showMore }) { Text("بیشتر") }
                Button(onClick = onSignOut) { Text("خروج") }
            }
        }
        if (showMore) {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101A16)).padding(12.dp)) {
                Text("تنظیمات حساب", color = Color(0xFF9FE3C8))
                OutlinedTextField(value = newHandle, onValueChange = { newHandle = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("شناسه جدید (هر ۷ روز یک‌بار)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val handle = newHandle.trim()
                        if (handle.isNotBlank()) scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.changeMyHandle(handle) }
                                myHandle = handle
                                newHandle = ""
                                status = "شناسه با موفقیت تغییر کرد."
                                showMore = false
                            } catch (e: Exception) { status = e.message ?: "تغییر شناسه ناموفق بود" }
                        }
                    }, enabled = newHandle.matches(Regex("[A-Za-z0-9_]{3,24}"))) { Text("ذخیره شناسه") }
                    Button(onClick = { showMore = false }) { Text("بستن") }
                }
            }
        }
        if (selected == null) {
            when (selectedTab) {
                0 -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("گفتگوهای من", color = Color.White, style = MaterialTheme.typography.titleLarge)
                        Button(onClick = { if (profileComplete) showAddContact = true else { selectedTab = 2; status = "برای افزودن مخاطب، ابتدا نام کاربری و کد ۸ رقمی را در تنظیمات تکمیل کن." } }) { Text("+ افزودن مخاطب") }
                    }
                    if (conversations.isEmpty()) {
                        Text("هنوز گفتگویی نداری. از دکمه افزودن مخاطب شروع کن.", color = Color.LightGray, modifier = Modifier.padding(vertical = 24.dp))
                    }
                    LazyColumn(Modifier.weight(1f, fill = true)) {
                        items(conversations) { conversation ->
                            Row(Modifier.fillMaxWidth().clickable { selected = conversation; refreshMessages(conversation) }.padding(vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(conversation.title, color = Color.White)
                                    Text(if (conversation.kind == "group") "گروه" else "گفتگوی خصوصی", color = Color.LightGray)
                                }
                                Text("›", color = Color(0xFF00B887))
                            }
                            Divider(color = Color.DarkGray)
                        }
                    }
                }
                1 -> {
                    Text("کتابخانه", color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 12.dp))
                    if (libraryFiles.isEmpty()) Text("فایل‌ها و رسانه‌های گفتگوها اینجا نمایش داده می‌شوند.", color = Color.LightGray)
                    LazyColumn(Modifier.weight(1f, fill = true)) {
                        items(libraryFiles) { item ->
                            val conversation = item.first
                            val message = item.second
                            Row(Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    try {
                                        val url = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(message.attachmentPath!!) }
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    } catch (e: Exception) { status = e.message ?: "بازکردن فایل ناموفق بود." }
                                }
                            }.padding(vertical = 12.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(message.body.ifBlank { "فایل پیوست" }, color = Color.White)
                                    Text(conversation.title, color = Color.LightGray)
                                }
                                Text("بازکردن", color = Color(0xFF00B887))
                            }
                            Divider(color = Color.DarkGray)
                        }
                    }
                }
                else -> {
                    Text("حساب و تنظیمات", color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 12.dp))
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (avatarBitmap != null) Image(bitmap = avatarBitmap!!, contentDescription = "عکس پروفایل", modifier = Modifier.size(64.dp).clip(CircleShape))
                        else Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF18382D)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            Text("Z", color = Color(0xFF00B887), style = MaterialTheme.typography.headlineMedium)
                        }
                        Button(onClick = { avatarPicker.launch("image/*") }) { Text("انتخاب عکس") }
                    }
                    OutlinedTextField(value = profileName, onValueChange = { profileName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نام نمایشی") }, singleLine = true)
                    Button(onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.updateMyProfileName(userId, profileName) }
                                status = "نام نمایشی ذخیره شد."
                            } catch (e: Exception) { status = e.message ?: "ذخیره نام ناموفق بود." }
                        }
                    }, enabled = profileName.isNotBlank()) { Text("ذخیره نام") }
                    Text("کد هشت‌رقمی شما: ${publicCode.ifBlank { "هنوز انتخاب نشده" }}", color = Color(0xFF9FE3C8))
                    OutlinedTextField(value = newPublicCode, onValueChange = { newPublicCode = it.filter(Char::isDigit).take(8) }, modifier = Modifier.fillMaxWidth(), label = { Text("انتخاب کد کاربری ۸ رقمی") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Button(onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.setMyPublicCode(newPublicCode) }
                                publicCode = newPublicCode
                                publicCodeConfirmed = true
                                status = "کد هشت‌رقمی ذخیره شد."
                            } catch (e: Exception) { status = e.message ?: "ذخیره کد ناموفق بود." }
                        }
                    }, enabled = newPublicCode.length == 8) { Text("ذخیره کد هشت‌رقمی") }
                    OutlinedTextField(value = newHandle, onValueChange = { newHandle = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نام کاربری (هر ۷ روز یک‌بار قابل تغییر)") }, singleLine = true)
                    Button(onClick = {
                        val handle = newHandle.trim()
                        if (handle.isNotBlank()) scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.changeMyHandle(handle) }
                                myHandle = handle
                                newHandle = ""
                                status = "نام کاربری با موفقیت ذخیره شد."
                            } catch (e: Exception) { status = e.message ?: "تغییر نام کاربری ناموفق بود." }
                        }
                    }, enabled = newHandle.matches(Regex("[A-Za-z0-9_]{3,24}"))) { Text("ذخیره نام کاربری") }
                    if (!profileComplete) Text("برای شروع گفتگو باید نام کاربری و کد هشت‌رقمی را تکمیل کنی.", color = Color(0xFFFFC46B))
                    OutlinedTextField(value = groupTitle, onValueChange = { groupTitle = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نام گروه جدید") }, singleLine = true)
                    Button(onClick = {
                        val title = groupTitle.trim()
                        if (title.isNotBlank()) scope.launch {
                            busy = true
                            try { withContext(Dispatchers.IO) { client.createGroupConversation(title) }; groupTitle = ""; refreshConversations(); status = "گروه ساخته شد." }
                            catch (e: Exception) { status = e.message ?: "ساخت گروه ناموفق بود" }
                            finally { busy = false }
                        }
                    }, enabled = groupTitle.isNotBlank() && !busy) { Text("ساخت گروه") }
                    OutlinedTextField(value = inviteCode, onValueChange = { inviteCode = it }, modifier = Modifier.fillMaxWidth(), label = { Text("کد دعوت گروه") }, singleLine = true)
                    Button(onClick = {
                        val code = inviteCode.trim()
                        if (code.isNotBlank()) scope.launch {
                            busy = true
                            try { withContext(Dispatchers.IO) { client.joinConversationByInvite(code) }; inviteCode = ""; refreshConversations(); status = "به گروه پیوستی." }
                            catch (e: Exception) { status = e.message ?: "پیوستن به گروه ناموفق بود" }
                            finally { busy = false }
                        }
                    }, enabled = inviteCode.isNotBlank() && !busy) { Text("پیوستن به گروه") }
                    Button(onClick = onSignOut) { Text("خروج از حساب") }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(selected!!.title, color = Color.White)
                Button(onClick = { selected = null; messages = emptyList(); refreshConversations() }) { Text("بازگشت") }
            }
            Button(onClick = { refreshMessages(selected!!) }) { Text("تازه‌سازی پیام‌ها") }
            if (selected!!.kind == "group" || selected!!.kind == "channel") {
                Button(onClick = {
                    val groupId = selected!!.id
                    scope.launch {
                        try {
                            inviteResult = withContext(Dispatchers.IO) { client.createConversationInvite(groupId) }
                            status = "کد دعوت ساخته شد."
                        } catch (e: Exception) { status = e.message ?: "ساخت کد دعوت ناموفق بود" }
                    }
                }) { Text("ساخت کد دعوت") }
                if (inviteResult.isNotBlank()) Text("کد دعوت: $inviteResult", color = Color(0xFF9FE3C8))
            }
            LazyColumn(Modifier.weight(1f, fill = true)) {
                items(messages, key = { it.id }) { message ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        Text(
                            (if (message.senderId == userId) "من: " else "مخاطب: ") +
                                (if (message.deletedAt != null) "این پیام حذف شده است" else
                                    (if (message.attachmentPath != null) "📎 " else "") + message.body) +
                                (if (message.editedAt != null && message.deletedAt == null) "  • ویرایش‌شده" else ""),
                            color = if (message.senderId == userId) Color(0xFF9FE3C8) else Color.White,
                            modifier = Modifier.fillMaxWidth().then(
                                if (message.attachmentPath != null && message.deletedAt == null) Modifier.clickable {
                                    scope.launch {
                                        try {
                                            val url = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(message.attachmentPath) }
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        } catch (e: Exception) { status = e.message ?: "بازکردن فایل ناموفق بود" }
                                    }
                                } else Modifier
                            )
                        )
                        if (message.deletedAt == null) {
                            Button(onClick = {
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { client.toggleReaction(message.id, userId) }
                                        status = "واکنش ثبت شد."
                                    } catch (e: Exception) { status = e.message ?: "ثبت واکنش ناموفق بود" }
                                }
                            }) { Text("❤️") }
                        }
                        if (message.senderId == userId && message.deletedAt == null) {
                            if (editingMessageId == message.id) {
                                OutlinedTextField(
                                    value = editDraft,
                                    onValueChange = { editDraft = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("ویرایش پیام") }
                                )
                                Row {
                                    Button(onClick = {
                                        val updated = editDraft.trim()
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) { client.editMessage(message.id, updated) }
                                                editingMessageId = null
                                                editDraft = ""
                                                refreshMessages(selected!!)
                                                status = "پیام ویرایش شد."
                                            } catch (e: Exception) { status = e.message ?: "ویرایش پیام ناموفق بود" }
                                        }
                                    }, enabled = editDraft.isNotBlank()) { Text("ذخیره") }
                                    Button(onClick = { editingMessageId = null; editDraft = "" }) { Text("لغو") }
                                }
                            } else {
                                Row {
                                    Button(onClick = { editingMessageId = message.id; editDraft = message.body }) { Text("ویرایش") }
                                    Button(onClick = {
                                        scope.launch {
                                            try {
                                                withContext(Dispatchers.IO) { client.deleteMessage(message.id) }
                                                refreshMessages(selected!!)
                                                status = "پیام حذف شد."
                                            } catch (e: Exception) { status = e.message ?: "حذف پیام ناموفق بود" }
                                        }
                                    }) { Text("حذف") }
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f),
                    label = { Text("پیام") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                Button(onClick = { attachmentPicker.launch(arrayOf("*/*")) }) { Text("پیوست") }
                Button(onClick = {
                    val target = selected ?: return@Button
                    val text = draft.trim()
                    if (text.isNotEmpty()) scope.launch {
                        try {
                            withContext(Dispatchers.IO) { client.sendText(target.id, userId, text) }
                            draft = ""
                            refreshMessages(target)
                        } catch (e: Exception) { status = e.message ?: "ارسال ناموفق بود" }
                    }
                }, enabled = draft.isNotBlank() && profileComplete) { Text("ارسال") }
            }
        }
        if (status.isNotBlank()) Text(status, color = Color(0xFFB9E8D6), modifier = Modifier.padding(top = 8.dp))
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF101A16)).padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Button(onClick = { selected = null; selectedTab = 0; messages = emptyList(); refreshConversations() }) { Text("گفتگوها") }
            Button(onClick = { selected = null; selectedTab = 1; messages = emptyList() }) { Text("کتابخانه") }
            Button(onClick = { selected = null; selectedTab = 2; messages = emptyList() }) { Text("بیشتر") }
        }
    }
    if (showAddContact) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showAddContact = false },
            title = { Text("افزودن مخاطب") },
            text = {
                OutlinedTextField(value = newContactCode, onValueChange = { newContactCode = it.filter(Char::isDigit).take(8) },
                    label = { Text("کد هشت‌رقمی کاربر") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                Button(onClick = {
                    val code = newContactCode
                    scope.launch {
                        busy = true
                        try {
                            withContext(Dispatchers.IO) { client.createDirectConversationByPublicCode(code) }
                            newContactCode = ""
                            showAddContact = false
                            selectedTab = 0
                            refreshConversations()
                            status = "مخاطب به گفتگوهای شما اضافه شد."
                        } catch (e: Exception) { status = e.message ?: "افزودن مخاطب ناموفق بود." }
                        finally { busy = false }
                    }
                }, enabled = newContactCode.length == 8 && !busy && profileComplete) { Text("افزودن") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { showAddContact = false }) { Text("انصراف") } }
        )
    }
}
