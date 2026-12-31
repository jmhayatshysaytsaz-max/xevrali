package digital.bahram.ziruli
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import android.Manifest
import android.os.Build
import android.content.Intent
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import java.util.UUID
import java.io.File
import androidx.core.content.FileProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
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
fun ChatHomeScreen(userId: String, accessToken: String, onSignOut: () -> Unit, onScreenPrivacyChanged: (Boolean) -> Unit) {
    val client = remember(accessToken) { SupabaseMessagingClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken) }
    var conversations by remember { mutableStateOf<List<ZiruliConversation>>(emptyList()) }
    var messages by remember { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var pendingMessages by remember { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var isOnline by remember { mutableStateOf(false) }
    var realtimeConnected by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ZiruliConversation?>(null) }
    var draft by remember { mutableStateOf("") }
    var editingMessageId by remember { mutableStateOf<String?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var targetUserId by remember { mutableStateOf("") }
    var groupTitle by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var myHandle by remember { mutableStateOf<String?>(null) }
    var profileName by remember { mutableStateOf("") }
    var profileBio by remember { mutableStateOf("") }
    var newHandle by remember { mutableStateOf("") }
    var inviteResult by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("در حال دریافت گفتگوها…") }
    var busy by remember { mutableStateOf(false) }
    var showMoreOptions by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf("chats") }
    var showCreateActions by remember { mutableStateOf(false) }
    var conversationSearch by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val localMessageCache = remember(context) { ZiruliLocalMessageCache(context) }
    val realtimeRef = remember { mutableStateOf<ZiruliRealtimeTransport?>(null) }
    LaunchedEffect(Unit) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        while (true) {
            val network = connectivity.activeNetwork
            val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
            isOnline = capabilities != null &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            delay(1000)
        }
    }
    var showMessagePreview by remember {
        mutableStateOf(context.getSharedPreferences("ziruli_notification_settings", android.content.Context.MODE_PRIVATE)
            .getBoolean("show_preview", true))
    }
    var hideScreenInRecents by remember {
        mutableStateOf(context.getSharedPreferences("ziruli_privacy_settings", Context.MODE_PRIVATE)
            .getBoolean("hide_screen_in_recents", false))
    }
    LaunchedEffect(hideScreenInRecents) {
        onScreenPrivacyChanged(hideScreenInRecents)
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
                    val localFile = withContext(Dispatchers.IO) {
                        val directory = File(context.filesDir, "ziruli-media").apply { mkdirs() }
                        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "attachment" }
                        val output = File(directory, "${UUID.randomUUID()}_$safeName")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            output.outputStream().use { out -> input.copyTo(out) }
                        } ?: throw IllegalStateException("خواندن فایل ممکن نشد.")
                        output
                    }
                    if (localFile.length() !in 1..(20L * 1024L * 1024L)) {
                        localFile.delete()
                        throw IllegalArgumentException("حجم فایل باید حداکثر ۲۰ مگابایت باشد.")
                    }
                    val messageId = UUID.randomUUID().toString()
                    val pending = withContext(Dispatchers.IO) {
                        localMessageCache.enqueuePending(
                            target.id, userId, fileName, messageId, localFile.absolutePath, mimeType
                        ).also { localMessageCache.save(target.id, listOf(it)) }
                    }
                    pendingMessages = pendingMessages + pending
                    messages = (messages + pending).distinctBy { it.id }.sortedBy { it.createdAt }
                    val sent = withContext(Dispatchers.IO) { realtimeRef.value?.sendMessage(pending, target.id) == true }
                    status = if (sent) "فایل فرستاده شد؛ منتظر تأیید دریافت مخاطب هستیم."
                        else "فایل روی گوشی ذخیره شد؛ برای ارسال دوباره اینترنت را وصل کن."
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
                withContext(Dispatchers.IO) { localMessageCache.save(conversation.id, loaded) }
                val cached = withContext(Dispatchers.IO) { localMessageCache.load(conversation.id) }
                val pending = withContext(Dispatchers.IO) { localMessageCache.loadPending(conversation.id) }
                val merged = (loaded + cached).associateBy { it.id }.values.toList().sortedBy { it.createdAt }
                withContext(Dispatchers.IO) { localMessageCache.save(conversation.id, merged) }
                pendingMessages = pending
                messages = (merged + pending).distinctBy { it.id }.sortedBy { it.createdAt }
                try { withContext(Dispatchers.IO) { client.markMessagesRead(loaded, userId) } }
                catch (_: Exception) { }
                status = ""
            } catch (e: Exception) {
                val cached = withContext(Dispatchers.IO) { localMessageCache.load(conversation.id) }
                val pending = withContext(Dispatchers.IO) { localMessageCache.loadPending(conversation.id) }
                pendingMessages = pending
                messages = (cached + pending).sortedBy { it.createdAt }
                if (cached.isNotEmpty() || pending.isNotEmpty()) {
                    status = "اتصال برقرار نیست؛ پیام‌های ذخیره‌شده روی گوشی نمایش داده می‌شوند."
                } else {
                    status = e.message ?: "خطا در دریافت پیام‌ها"
                }
            }
        }
    }
    LaunchedEffect(userId, accessToken) {
        refreshConversations()
        try {
            val profile = withContext(Dispatchers.IO) { client.loadMyProfile(userId) }
            myHandle = profile.handle
            profileName = profile.fullName
            profileBio = profile.bio
        } catch (_: Exception) { }
    }
    val realtime = remember(userId, accessToken) {
        ZiruliRealtimeTransport(
            baseUrl = BuildConfig.SUPABASE_URL,
            publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
            accessToken = accessToken,
            userId = userId,
            mediaDirectory = File(context.filesDir, "ziruli-media"),
            onConnectionChanged = { connected -> scope.launch { realtimeConnected = connected } },
            onEvent = { event, payload ->
                scope.launch {
                    val conversationId = payload.optString("conversation_id")
                    if (conversationId.isBlank()) return@launch
                    when (event) {
                        "ziruli_message" -> {
                            val incoming = ZiruliMessage(
                                id = payload.optString("id"),
                                senderId = payload.optString("sender_id"),
                                body = payload.optString("body"),
                                createdAt = payload.optString("created_at"),
                                ephemeral = true
                            )
                            if (incoming.id.isNotBlank() && incoming.senderId.isNotBlank()) {
                                withContext(Dispatchers.IO) {
                                    val old = localMessageCache.load(conversationId)
                                    localMessageCache.save(conversationId, old.filterNot { it.id == incoming.id } + incoming)
                                }
                                if (selected?.id == conversationId) {
                                    messages = (messages.filterNot { it.id == incoming.id } + incoming)
                                        .distinctBy { it.id }.sortedBy { it.createdAt }
                                }
                                realtimeRef.value?.sendDeliveryAck(incoming.id, conversationId, userId)
                            }
                        }
                        "ziruli_attachment_received" -> {
                            val incoming = ZiruliMessage(
                                id = payload.optString("id"),
                                senderId = payload.optString("sender_id"),
                                body = payload.optString("body"),
                                createdAt = payload.optString("created_at"),
                                attachmentPath = payload.optString("attachment_path"),
                                ephemeral = true,
                                attachmentMimeType = payload.optString("attachment_mime_type")
                            )
                            if (incoming.id.isNotBlank() && incoming.attachmentPath != null) {
                                withContext(Dispatchers.IO) {
                                    val old = localMessageCache.load(conversationId)
                                    localMessageCache.save(conversationId, old.filterNot { it.id == incoming.id } + incoming)
                                }
                                if (selected?.id == conversationId) {
                                    messages = (messages.filterNot { it.id == incoming.id } + incoming)
                                        .distinctBy { it.id }.sortedBy { it.createdAt }
                                }
                                realtimeRef.value?.sendDeliveryAck(incoming.id, conversationId, userId)
                            }
                        }
                        "ziruli_delivery_ack" -> {
                            val messageId = payload.optString("message_id")
                            val receiverId = payload.optString("receiver_id")
                            if (messageId.isNotBlank() && receiverId.isNotBlank() && receiverId != userId) {
                                val own = withContext(Dispatchers.IO) {
                                    localMessageCache.load(conversationId).firstOrNull {
                                        it.id == messageId && it.senderId == userId
                                    }
                                }
                                if (own != null) {
                                    withContext(Dispatchers.IO) {
                                        localMessageCache.removePending(messageId)
                                        localMessageCache.save(conversationId, listOf(own.copy(localOnly = false)))
                                    }
                                    if (selected?.id == conversationId) {
                                        pendingMessages = pendingMessages.filterNot { it.id == messageId }
                                        messages = messages.map { if (it.id == messageId) it.copy(localOnly = false) else it }
                                    }
                                    status = "پیام به مخاطب تحویل شد."
                                }
                            }
                        }
                    }
                }
            }
        )
    }
    SideEffect { realtimeRef.value = realtime }
    LaunchedEffect(realtime, isOnline) {
        if (isOnline) {
            realtime.connect()
            while (isOnline) {
                delay(5000)
                if (!realtime.isConnected && !realtime.isConnecting) realtime.connect()
            }
        } else {
            realtime.disconnect()
            realtimeConnected = false
        }
    }
    LaunchedEffect(realtime, conversations) {
        realtime.subscribeToConversations(conversations.map { it.id })
    }
    DisposableEffect(realtime) {
        onDispose {
            realtime.close()
            realtimeRef.value = null
            realtimeConnected = false
        }
    }
    LaunchedEffect(selected?.id) {
        val conversation = selected
        pendingMessages = if (conversation == null) emptyList() else
            withContext(Dispatchers.IO) { localMessageCache.loadPending(conversation.id) }
        while (selected != null) {
            delay(6000)
            selected?.let { refreshMessages(it) }
        }
    }

    fun retryPendingMessage(message: ZiruliMessage) {
        val target = selected ?: return
        scope.launch {
            if (!isOnline) {
                status = "ابتدا اینترنت را روشن کن."
                return@launch
            }
            try {
                val sent = withContext(Dispatchers.IO) {
                    realtimeRef.value?.sendMessage(message, target.id) == true
                }
                check(sent) { "اتصال زنده برقرار نیست؛ پیام روی گوشی باقی ماند." }
                status = "پیام دوباره فرستاده شد؛ منتظر تأیید مخاطب هستیم."
            } catch (e: Exception) {
                status = e.message ?: "ارسال مجدد ناموفق بود؛ پیام روی گوشی باقی ماند."
            }
        }
    }

    fun cancelPendingMessage(message: ZiruliMessage) {
        scope.launch {
            withContext(Dispatchers.IO) {
                localMessageCache.removePending(message.id)
                selected?.let { localMessageCache.removeMessage(it.id, message.id) }
                message.attachmentPath?.let { File(it).delete() }
            }
            pendingMessages = pendingMessages.filterNot { it.id == message.id }
            messages = messages.filterNot { it.id == message.id }
            status = "ارسال پیام لغو شد."
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF080B0A)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color(0xFF111916),
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("ZIRULI", color = Color(0xFF00C58A), style = MaterialTheme.typography.titleLarge)
                    Text("@" + (myHandle ?: "تنظیم‌نشده"), color = Color(0xFF9AB5A9), style = MaterialTheme.typography.labelSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        showMoreOptions = !showMoreOptions
                        activeTab = if (showMoreOptions) "more" else "chats"
                    }) {
                        Text(if (showMoreOptions) "بازگشت" else "بیشتر")
                    }
                    Button(onClick = onSignOut) { Text("خروج") }
                }
            }
        }
        if (showMoreOptions) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF10251D),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                ) {
                    Surface(
                        modifier = Modifier.padding(bottom = 8.dp),
                        color = Color(0xFF00A878),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(
                            "Z",
                            color = Color(0xFF06130D),
                            style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                        )
                    }
                    Text("تنظیمات", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text("مدیریت حساب و تجربه زیورالی", color = Color(0xFF9ED9BE), style = MaterialTheme.typography.bodySmall)
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF111916),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("اعلان‌ها", color = Color(0xFF00C58A), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp))
            }
            Text("حریم خصوصی صفحه", color = Color.White, modifier = Modifier.padding(top = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("پنهان‌کردن برنامه در صفحه برنامه‌های اخیر", color = Color(0xFFB9E8D6))
                    Text("از نمایش محتوای زیورالی در تصویر برنامه‌های اخیر و اسکرین‌شات جلوگیری می‌کند.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = hideScreenInRecents,
                    onCheckedChange = { enabled ->
                        hideScreenInRecents = enabled
                        context.getSharedPreferences("ziruli_privacy_settings", Context.MODE_PRIVATE)
                            .edit().putBoolean("hide_screen_in_recents", enabled).apply()
                    }
                )
            }
            Text("مجوزهای اعلان، دوربین و میکروفون در اولین اجرای برنامه درخواست می‌شوند.", color = Color(0xFFB9E8D6))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("نمایش متن پیام روی صفحه قفل", color = Color(0xFFB9E8D6))
                Switch(
                    checked = showMessagePreview,
                    onCheckedChange = { enabled ->
                        showMessagePreview = enabled
                        context.getSharedPreferences("ziruli_notification_settings", android.content.Context.MODE_PRIVATE)
                            .edit().putBoolean("show_preview", enabled).apply()
                    }
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF111916),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("پروفایل من", color = Color(0xFF00C58A), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp))
            }
            OutlinedTextField(
                value = profileName, onValueChange = { profileName = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("نام نمایشی") }, singleLine = true
            )
            OutlinedTextField(
                value = profileBio, onValueChange = { profileBio = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("درباره من") }, maxLines = 3
            )
            Button(onClick = {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { client.updateMyProfile(userId, profileName, profileBio) }
                        status = "پروفایل ذخیره شد."
                    } catch (e: Exception) { status = e.message ?: "ذخیره پروفایل ناموفق بود" }
                }
            }, enabled = profileName.length <= 60 && profileBio.length <= 160) { Text("ذخیره پروفایل") }
            OutlinedTextField(value = newHandle, onValueChange = { newHandle = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("شناسه جدید (هر ۷ روز یک‌بار)") }, singleLine = true)
            Button(onClick = {
                val handle = newHandle.trim()
                if (handle.isNotBlank()) scope.launch {
                    try {
                        withContext(Dispatchers.IO) { client.changeMyHandle(handle) }
                        myHandle = handle
                        newHandle = ""
                        status = "شناسه با موفقیت تغییر کرد."
                    } catch (e: Exception) { status = e.message ?: "تغییر شناسه ناموفق بود" }
                }
            }, enabled = newHandle.matches(Regex("[A-Za-z0-9_]{3,24}")) ) { Text("تغییر شناسه") }
    
            Divider(color = Color(0xFF294238), thickness = 1.dp)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF111916),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("درباره ما", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("ZIRULI", color = Color(0xFF00C58A), style = MaterialTheme.typography.headlineSmall)
                    Text("BAHRAM DIGITAL", color = Color(0xFFB9E8D6), style = MaterialTheme.typography.labelLarge)
                    Text("توسعه‌دهنده: Bahram Aslani", color = Color(0xFFB9E8D6), style = MaterialTheme.typography.bodyMedium)
                    Text("زیورالی؛ پیام‌رسانی برای ارتباط خصوصی و گروهی.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                }
            }
            }
        }
        if (showMoreOptions) { /* settings are shown above */ } else if (activeTab == "library") {
            val libraryFiles = remember(activeTab) {
                File(context.filesDir, "ziruli-media").listFiles()
                    ?.filter { it.isFile }
                    ?.sortedByDescending { it.lastModified() }
                    ?: emptyList()
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(Modifier.fillMaxWidth(), color = Color(0xFF10251D), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Text("کتابخانه", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("فایل‌ها و رسانه‌های ذخیره‌شده روی این گوشی", color = Color(0xFF9ED9BE), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Surface(Modifier.fillMaxWidth(), color = Color(0xFF111916), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("رسانه‌های من", color = Color(0xFF00C58A), style = MaterialTheme.typography.titleMedium)
                        if (libraryFiles.isEmpty()) {
                            Text("هنوز فایلی در کتابخانه ذخیره نشده است.", color = Color(0xFF9AB5A9))
                        } else {
                            libraryFiles.forEach { file ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    try {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "*/*")
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                    } catch (e: Exception) { status = e.message ?: "بازکردن فایل ناموفق بود" }
                                }.padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text(file.name.substringAfter("_", file.name), color = Color.White, maxLines = 1)
                                        Text("%.1f KB".format(file.length() / 1024.0), color = Color(0xFF9AB5A9), style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text("بازکردن", color = Color(0xFF00C58A), style = MaterialTheme.typography.labelMedium)
                                }
                                Divider(color = Color(0xFF294238))
                            }
                        }
                    }
                }
            }
        } else if (selected == null) {
            Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("گفتگوها", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Button(onClick = { refreshConversations() }, enabled = !busy) { Text("تازه‌سازی") }
            }
            OutlinedTextField(
                value = conversationSearch,
                onValueChange = { conversationSearch = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                label = { Text("جست‌وجو در گفتگوها") },
                singleLine = true
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(if (isOnline && realtimeConnected) "● متصل" else if (isOnline) "● اینترنت فعال؛ اتصال پیام‌رسان…" else "● آفلاین",
                    color = if (isOnline && realtimeConnected) Color(0xFF00C58A) else Color(0xFFFFB45C),
                    style = MaterialTheme.typography.labelSmall)
                Text("${conversations.size} گفتگو", color = Color(0xFF9AB5A9), style = MaterialTheme.typography.labelSmall)
            }
            Button(onClick = { showCreateActions = !showCreateActions }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showCreateActions) "بستن گزینه‌های ساخت" else "＋ گفتگوی جدید، گروه یا کد دعوت")
            }
            if (showCreateActions) {
            OutlinedTextField(value = targetUserId, onValueChange = { targetUserId = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("شناسه کاربر برای گفتگوی جدید (مثلاً @bahram)") }, singleLine = true)
            Button(onClick = {
                val target = targetUserId.trim()
                if (target.isNotBlank()) scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) { client.createDirectConversationByHandle(target) }
                        targetUserId = ""
                        refreshConversations()
                    } catch (e: Exception) { status = e.message ?: "ساخت گفتگو ناموفق بود" }
                    finally { busy = false }
                }
            }, enabled = targetUserId.isNotBlank() && !busy) { Text("شروع گفتگوی خصوصی") }
            OutlinedTextField(value = groupTitle, onValueChange = { groupTitle = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("نام گروه جدید") }, singleLine = true)
            Button(onClick = {
                val title = groupTitle.trim()
                if (title.isNotBlank()) scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) { client.createGroupConversation(title) }
                        groupTitle = ""
                        refreshConversations()
                    } catch (e: Exception) { status = e.message ?: "ساخت گروه ناموفق بود" }
                    finally { busy = false }
                }
            }, enabled = groupTitle.isNotBlank() && !busy) { Text("ساخت گروه") }
            OutlinedTextField(value = inviteCode, onValueChange = { inviteCode = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("کد دعوت گروه") }, singleLine = true)
            Button(onClick = {
                val code = inviteCode.trim()
                if (code.isNotBlank()) scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) { client.joinConversationByInvite(code) }
                        inviteCode = ""
                        refreshConversations()
                    } catch (e: Exception) { status = e.message ?: "پیوستن به گروه ناموفق بود" }
                    finally { busy = false }
                }
            }, enabled = inviteCode.isNotBlank() && !busy) { Text("پیوستن به گروه") }
            }
            LazyColumn(Modifier.weight(1f)) {
                if (conversations.isEmpty()) {
                    item {
                        Text("هنوز گفتگویی نداری. از گزینهٔ بالا گفتگوی خصوصی یا گروه بساز.",
                            color = Color(0xFF9AB5A9), modifier = Modifier.fillMaxWidth().padding(24.dp))
                    }
                } else if (conversations.none { it.title.contains(conversationSearch.trim(), ignoreCase = true) || it.kind.contains(conversationSearch.trim(), ignoreCase = true) }) {
                    item {
                        Text("گفتگویی با این عبارت پیدا نشد.",
                            color = Color(0xFF9AB5A9), modifier = Modifier.fillMaxWidth().padding(24.dp))
                    }
                }
                items(conversations.filter { it.title.contains(conversationSearch.trim(), ignoreCase = true) || it.kind.contains(conversationSearch.trim(), ignoreCase = true) }, key = { it.id }) { conversation ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clickable { selected = conversation; refreshMessages(conversation) },
                        color = Color(0xFF111916),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 15.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(conversation.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (conversation.kind == "group") "گروه" else "گفتگوی خصوصی",
                                    color = Color(0xFF9AB5A9),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text("›", color = Color(0xFF00C58A), style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF111916),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(selected!!.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (realtimeConnected) "● متصل" else if (isOnline) "● در حال اتصال" else "● آفلاین",
                            color = if (realtimeConnected) Color(0xFF00C58A) else Color(0xFFFFB45C),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { refreshMessages(selected!!) }) { Text("تازه‌سازی") }
                        Button(onClick = { selected = null; messages = emptyList(); refreshConversations() }) { Text("بازگشت") }
                    }
                }
            }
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
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = if (message.senderId == userId) Arrangement.End else Arrangement.Start
                    ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(0.88f),
                        color = if (message.senderId == userId) Color(0xFF123629) else Color(0xFF151C19),
                        shape = RoundedCornerShape(
                            topStart = 16.dp, topEnd = 16.dp,
                            bottomEnd = if (message.senderId == userId) 4.dp else 16.dp,
                            bottomStart = if (message.senderId == userId) 16.dp else 4.dp
                        )
                    ) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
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
                                            val intent = if (message.ephemeral) {
                                                val file = File(message.attachmentPath)
                                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                                Intent(Intent.ACTION_VIEW).setDataAndType(uri, message.attachmentMimeType ?: "*/*")
                                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            } else {
                                                val url = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(message.attachmentPath) }
                                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            }
                                            context.startActivity(intent)
                                        } catch (e: Exception) { status = e.message ?: "بازکردن فایل ناموفق بود" }
                                    }
                                } else Modifier
                            )
                        )
                        if (message.localOnly) {
                            Text("● ارسال نشد", color = Color(0xFFFF5252))
                            if (isOnline) {
                                Row {
                                    Button(onClick = { retryPendingMessage(message) }) { Text("ارسال مجدد") }
                                    Button(onClick = { cancelPendingMessage(message) }) { Text("لغو ارسال") }
                                }
                            }
                        }
                        if (message.deletedAt == null && !message.localOnly && !message.ephemeral) {
                            Button(onClick = {
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { client.toggleReaction(message.id, userId) }
                                        status = "واکنش ثبت شد."
                                    } catch (e: Exception) { status = e.message ?: "ثبت واکنش ناموفق بود" }
                                }
                            }) { Text("❤️") }
                        }
                        if (message.senderId == userId && message.deletedAt == null && !message.localOnly && !message.ephemeral) {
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
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF111916),
                shape = RoundedCornerShape(16.dp)
            ) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f),
                    label = { Text("پیام") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                Button(onClick = { attachmentPicker.launch(arrayOf("*/*")) }) { Text("پیوست") }
                Button(onClick = {
                    val target = selected ?: return@Button
                    val text = draft.trim()
                    if (text.isNotEmpty()) scope.launch {
                        val messageId = UUID.randomUUID().toString()
                        if (!isOnline) {
                            val pending = withContext(Dispatchers.IO) {
                                localMessageCache.enqueuePending(target.id, userId, text, messageId)
                            }
                            withContext(Dispatchers.IO) { localMessageCache.save(target.id, listOf(pending)) }
                            pendingMessages = pendingMessages + pending
                            messages = (messages + pending).distinctBy { it.id }.sortedBy { it.createdAt }
                            draft = ""
                            status = "اینترنت قطع است؛ پیام فقط روی گوشی ذخیره شد."
                        } else {
                            try {
                                val pending = withContext(Dispatchers.IO) {
                                    localMessageCache.enqueuePending(target.id, userId, text, messageId)
                                }
                                withContext(Dispatchers.IO) { localMessageCache.save(target.id, listOf(pending)) }
                                pendingMessages = pendingMessages + pending
                                messages = (messages + pending).distinctBy { it.id }.sortedBy { it.createdAt }
                                val sent = realtimeRef.value?.sendMessage(pending, target.id) == true
                                status = if (sent) "پیام فرستاده شد؛ منتظر تأیید دریافت مخاطب هستیم." else "اتصال زنده برقرار نیست؛ پیام روی گوشی ذخیره شد."
                                draft = ""
                            } catch (e: Exception) {
                                val pending = withContext(Dispatchers.IO) {
                                    localMessageCache.enqueuePending(target.id, userId, text, messageId)
                                }
                                withContext(Dispatchers.IO) { localMessageCache.save(target.id, listOf(pending)) }
                                pendingMessages = pendingMessages + pending
                                messages = (messages + pending).distinctBy { it.id }.sortedBy { it.createdAt }
                                draft = ""
                                status = "ارسال ناموفق بود؛ پیام روی گوشی باقی ماند."
                            }
                        }
                    }
                }, enabled = draft.isNotBlank()) { Text("ارسال") }
            }
        }
        }
        if (selected == null) {
            Surface(Modifier.fillMaxWidth().padding(top = 8.dp), color = Color(0xFF111916), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Button(onClick = { activeTab = "chats"; showMoreOptions = false }) { Text("گفتگوها") }
                    Button(onClick = { activeTab = "library"; showMoreOptions = false }) { Text("کتابخانه") }
                    Button(onClick = { activeTab = "more"; showMoreOptions = true }) { Text("بیشتر") }
                }
            }
        }
        if (status.isNotBlank()) Text(status, color = Color(0xFFB9E8D6), modifier = Modifier.padding(top = 8.dp))
    }
}
