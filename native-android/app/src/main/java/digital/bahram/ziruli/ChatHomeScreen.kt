package digital.bahram.ziruli
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import android.provider.Settings
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Bitmap.CompressFormat
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import androidx.core.content.FileProvider
import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.net.Uri
import android.content.ContentValues
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import org.webrtc.VideoTrack

@Composable
fun ChatHomeScreen(userId: String, accessToken: String, notificationCallId: String?, notificationCallAction: String?, onNotificationCallActionConsumed: () -> Unit, onSignOut: () -> Unit, onChangePassword: suspend (String) -> Unit) {
    val client = remember(accessToken) { SupabaseMessagingClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken) }
    var conversations by remember { mutableStateOf<List<ZiruliConversation>>(emptyList()) }
    var conversationAvatarUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var messages by remember { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var selected by remember { mutableStateOf<ZiruliConversation?>(null) }
    var draft by remember { mutableStateOf("") }
    var conversationSearch by remember { mutableStateOf("") }
    var globalSearchQuery by remember { mutableStateOf("") }
    var globalSearchResults by remember { mutableStateOf<List<ZiruliSearchResult>>(emptyList()) }
    var globalSearchBusy by remember { mutableStateOf(false) }
    var messageSearch by remember { mutableStateOf("") }
    var showMessageSearch by remember { mutableStateOf(false) }
    var editingMessageId by remember { mutableStateOf<String?>(null) }
    var activeMessageMenuId by remember { mutableStateOf<String?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<ZiruliMessage?>(null) }
    var forwardingMessage by remember { mutableStateOf<ZiruliMessage?>(null) }
    var reportTargetId by remember { mutableStateOf<String?>(null) }
    var reportReason by remember { mutableStateOf("") }
    var blockedProfiles by remember { mutableStateOf<List<ZiruliProfile>>(emptyList()) }
    var showBlockedUsers by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var savingAttachment by remember { mutableStateOf<ZiruliMessage?>(null) }
    var targetUserId by remember { mutableStateOf("") }
    var searchedUserProfile by remember { mutableStateOf<ZiruliProfile?>(null) }
    var searchedUserConversation by remember { mutableStateOf<ZiruliConversation?>(null) }
    var searchedPublicCode by remember { mutableStateOf("") }
    var groupTitle by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var myPublicCode by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("در حال دریافت گفتگوها…") }
    var showMore by remember { mutableStateOf(false) }
    var showSettingsPage by remember { mutableStateOf(false) }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var showJoinGroupDialog by remember { mutableStateOf(false) }
    var showChatMenu by remember { mutableStateOf(false) }
    var conversationPage by remember { mutableStateOf("") }
    var clearChatConfirm by remember { mutableStateOf(false) }
    var chatTheme by remember { mutableStateOf("default") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var appInForeground by remember { mutableStateOf(false) }
    var syncedFcmToken by remember(userId) { mutableStateOf("") }
    var pendingCallPermissionAction by remember { mutableStateOf<String?>(null) }
    var callPermissionGranted by remember { mutableStateOf<Boolean?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        callPermissionGranted = results.values.all { it }
    }
    val voiceRecorder = remember(context) { VoiceNoteRecorder(context) }
    val downloadRegistry = remember(userId) { DownloadedAttachmentRegistry(context, userId) }
    var downloadedAttachments by remember(userId) { mutableStateOf(downloadRegistry.load()) }
    var savingConversationId by remember { mutableStateOf<String?>(null) }
    var showStorageManager by remember { mutableStateOf(false) }
    var showAdminReports by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var passwordDraft by remember { mutableStateOf("") }
    var isAdminUser by remember { mutableStateOf(false) }
    var adminReports by remember { mutableStateOf<List<PrivacyAndReportsClient.AdminReport>>(emptyList()) }
    var pendingDeleteDownload by remember { mutableStateOf<DownloadedZiruliAttachment?>(null) }
    var confirmClearAllDownloads by remember { mutableStateOf(false) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var pendingVoiceFile by remember { mutableStateOf<File?>(null) }
    var sendingVoice by remember { mutableStateOf(false) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    var showMediaOptions by remember { mutableStateOf(false) }
    var showAttachmentPreview by remember { mutableStateOf(false) }
    var pendingMediaUri by remember { mutableStateOf<Uri?>(null) }
    var pendingMediaMime by remember { mutableStateOf("") }
    var mediaCameraFile by remember { mutableStateOf<File?>(null) }
    var profileCameraBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var profileCameraFile by remember { mutableStateOf<File?>(null) }
    var pendingAvatarBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingAvatarMime by remember { mutableStateOf<String?>(null) }
    var pendingAvatarBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showAvatarPreview by remember { mutableStateOf(false) }
    var showAvatarCropDialog by remember { mutableStateOf(false) }
    var showAvatarSourceDialog by remember { mutableStateOf(false) }
    var ownProfile by remember { mutableStateOf<ZiruliProfile?>(null) }
    var ownAvatarUrl by remember { mutableStateOf<String?>(null) }
    var selectedPeerProfile by remember { mutableStateOf<ZiruliProfile?>(null) }
    var selectedPeerAvatarUrl by remember { mutableStateOf<String?>(null) }
    var profileDialogProfile by remember { mutableStateOf<ZiruliProfile?>(null) }
    var profileDialogAvatarUrl by remember { mutableStateOf<String?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }
    val callSignaling = remember(accessToken) { CallSignalingClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken) }
    var incomingCall by remember { mutableStateOf<CallSignalingClient.Call?>(null) }
    var incomingCallerName by remember { mutableStateOf("کاربر زیورالی") }
    var activeCallCoordinator by remember { mutableStateOf<WebRtcCallCoordinator?>(null) }
    var activeCallType by remember { mutableStateOf("audio") }
    var callStatus by remember { mutableStateOf("") }
    var remoteVideoTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var activeGroupCallCoordinator by remember { mutableStateOf<ZiruliGroupCallCoordinator?>(null) }
    var activeGroupCallId by remember { mutableStateOf<String?>(null) }
    var groupCallStatus by remember { mutableStateOf("") }
    var groupCallParticipants by remember { mutableStateOf<List<CallSignalingClient.GroupCallParticipant>>(emptyList()) }
    var groupCallProfiles by remember { mutableStateOf<Map<String, ZiruliProfile>>(emptyMap()) }
    var groupCallPeerStates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var groupCallMicMuted by remember { mutableStateOf(false) }
    var groupCallSpeakerEnabled by remember { mutableStateOf(true) }
    var groupCallCanEnd by remember { mutableStateOf(false) }
    DisposableEffect(voiceRecorder) { onDispose { voiceRecorder.cancel() } }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> appInForeground = true
                Lifecycle.Event.ON_STOP -> appInForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        appInForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(appInForeground, userId, accessToken) {
        if (appInForeground) {
            while (true) {
                runCatching { withContext(Dispatchers.IO) { client.updatePresence(userId, true) } }
                delay(60_000)
            }
        } else {
            runCatching { withContext(Dispatchers.IO) { client.updatePresence(userId, false) } }
        }
    }
    LaunchedEffect(appInForeground, userId, accessToken) {
        if (appInForeground) {
            while (true) {
                val token = context.getSharedPreferences("ziruli_push", Context.MODE_PRIVATE).getString("fcm_token", null).orEmpty()
                if (token.isNotBlank() && token != syncedFcmToken) {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            PushNotificationClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken)
                                .registerToken(userId, token, Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty())
                        }
                    }.onSuccess { syncedFcmToken = token }
                }
                delay(60_000)
            }
        }
    }
    LaunchedEffect(appInForeground, userId, accessToken, conversations, selected?.id) {
        if (appInForeground) {
            while (true) {
                val backgroundChats = conversations.filterNot { it.id == selected?.id }
                backgroundChats.forEach { conversation ->
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val latest = client.loadMessages(conversation.id, 20)
                            client.markMessagesDelivered(latest, userId)
                        }
                    }
                }
                delay(45_000)
            }
        }
    }
    val offlineQueue = remember(userId) { OfflineMessageQueue(context, userId) }
    var pendingMessages by remember(userId) { mutableStateOf(offlineQueue.load()) }
    val offlineAttachmentQueue = remember(userId) { OfflineAttachmentQueue(context, userId) }
    var pendingAttachments by remember(userId) { mutableStateOf(offlineAttachmentQueue.load()) }
    var attachmentUploadProgress by remember { mutableStateOf<Float?>(null) }
    var attachmentUploadName by remember { mutableStateOf("") }
    var attachmentTransferTitle by remember { mutableStateOf("در حال ارسال فایل") }
    var cancelAttachmentUpload by remember { mutableStateOf(false) }
    var internetAvailable by remember { mutableStateOf(false) }
    var privacySettings by remember { mutableStateOf(ZiruliPrivacySettings()) }
    var profileFullName by remember { mutableStateOf("") }
    var profileBio by remember { mutableStateOf("") }
    val privacyClient = remember(accessToken) { PrivacyAndReportsClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken) }
    fun stageProfileAvatar(bytes: ByteArray, mimeType: String) {
        if (mimeType !in setOf("image/jpeg", "image/png", "image/webp")) {
            status = "تصویر پروفایل باید JPG، PNG یا WebP باشد."
            return
        }
        if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) {
            status = "حجم تصویر پروفایل باید حداکثر ۵ مگابایت باشد."
            return
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (bitmap == null) {
            status = "خواندن تصویر انتخاب‌شده ممکن نشد."
            return
        }
        pendingAvatarBytes = bytes
        pendingAvatarMime = mimeType
        pendingAvatarBitmap = bitmap
        showAvatarCropDialog = true
    }

    val profileAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val mime = context.contentResolver.getType(uri) ?: throw IllegalStateException("نوع تصویر مشخص نیست.")
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("خواندن تصویر ممکن نشد.")
                }
                stageProfileAvatar(bytes, mime)
            } catch (e: Exception) {
                status = e.message ?: "انتخاب تصویر پروفایل ناموفق بود."
            }
        }
    }

    fun hasValidatedInternet(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun uploadAttachmentBytes(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        requestedMessageType: String = "file"
    ) {
        val target = selected ?: throw IllegalStateException("ابتدا یک گفت‌وگو را باز کن.")
        if (requestedMessageType == "audio" && !mimeType.lowercase().startsWith("audio/") &&
            !fileName.substringAfterLast('.', "").lowercase().let { it in setOf("mp3", "m4a", "aac", "ogg", "wav", "flac") }) {
            throw IllegalStateException("برای ارسال موسیقی، یک فایل صوتی انتخاب کن.")
        }
        val normalizedName = fileName.substringAfterLast('/').ifBlank { "attachment" }
        if (!hasValidatedInternet()) {
            withContext(Dispatchers.IO) {
                offlineAttachmentQueue.add(target.id, normalizedName, mimeType, requestedMessageType, bytes)
            }
            pendingAttachments = offlineAttachmentQueue.load()
            status = "فایل رمزگذاری‌شده فقط روی گوشی در صف ماند؛ برای ارسال دوباره، «ارسال مجدد» را بزن."
            return
        }
        attachmentUploadName = normalizedName
        attachmentTransferTitle = "در حال ارسال فایل"
        cancelAttachmentUpload = false
        attachmentUploadProgress = 0f
        try {
            withContext(Dispatchers.IO) {
                client.sendAttachment(
                    target.id, userId, normalizedName, mimeType, bytes, requestedMessageType,
                    onProgress = { sent, total ->
                        Handler(Looper.getMainLooper()).post {
                            if (!cancelAttachmentUpload) {
                                attachmentUploadProgress = if (total > 0) (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                            }
                        }
                    },
                    shouldCancel = { cancelAttachmentUpload }
                )
            }
        } catch (error: Exception) {
            if (cancelAttachmentUpload) {
                status = "ارسال فایل به درخواست تو لغو شد."
                return
            }
            throw error
        } finally {
            attachmentUploadProgress = null
            attachmentUploadName = ""
            cancelAttachmentUpload = false
        }
        messages = withContext(Dispatchers.IO) { client.loadMessages(target.id) }
        status = "محتوا ارسال شد."
    }

    suspend fun uploadSelectedAttachment(uri: Uri, requestedMessageType: String = "file") {
        val fileName = context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else "attachment"
        } ?: "attachment"
        val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("خواندن فایل ممکن نشد.")
        }
        uploadAttachmentBytes(fileName, mimeType, bytes, requestedMessageType)
    }

    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                uploadSelectedAttachment(uri, "file")
            } catch (e: Exception) {
                status = e.message ?: "ارسال فایل ناموفق بود."
            }
        }
    }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                if (!mime.startsWith("image/") && !mime.startsWith("video/")) {
                    throw IllegalStateException("از بخش رسانه فقط عکس یا ویدیو انتخاب کن.")
                }
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                pendingMediaUri = uri
                pendingMediaMime = mime
                showAttachmentPreview = true
            } catch (e: Exception) {
                status = e.message ?: "انتخاب رسانه ناموفق بود."
            }
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                uploadSelectedAttachment(uri, "audio")
            } catch (e: Exception) {
                status = e.message ?: "ارسال موسیقی ناموفق بود."
            }
        }
    }
    val mediaCameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = mediaCameraFile
        mediaCameraFile = null
        if (success && file != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                uploadAttachmentBytes(file.name, "image/jpeg", bytes, "image")
                status = "عکس دوربین ارسال شد."
            } catch (e: Exception) {
                status = e.message ?: "ارسال عکس دوربین ناموفق بود."
            } finally {
                file.delete()
            }
        } else {
            file?.delete()
            status = "گرفتن عکس لغو شد."
        }
    }
    val videoCameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
        val file = mediaCameraFile
        mediaCameraFile = null
        if (success && file != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                uploadAttachmentBytes(file.name, "video/mp4", bytes, "video")
                status = "ویدیو از دوربین ارسال شد."
            } catch (e: Exception) {
                status = e.message ?: "ارسال ویدیو از دوربین ناموفق بود."
            } finally {
                file.delete()
            }
        } else {
            file?.delete()
            status = "ضبط ویدیو لغو شد."
        }
    }

    fun createCameraFile(extension: String): File {
        val folder = File(context.cacheDir, "camera")
        if (!folder.exists() && !folder.mkdirs()) throw IllegalStateException("ساخت پوشه موقت دوربین ممکن نشد.")
        return File(folder, "ziruli_camera_${System.currentTimeMillis()}.$extension")
    }
    fun launchCameraCapture(video: Boolean) {
        try {
            val file = createCameraFile(if (video) "mp4" else "jpg")
            mediaCameraFile = file
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            if (video) videoCameraPicker.launch(uri) else mediaCameraPicker.launch(uri)
        } catch (e: Exception) {
            mediaCameraFile?.delete()
            mediaCameraFile = null
            status = e.message ?: "آماده‌سازی دوربین ناموفق بود."
        }
    }

    var pendingCameraVideo by remember { mutableStateOf(false) }
    val mediaCameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCameraCapture(pendingCameraVideo)
        else status = "برای استفاده از دوربین باید مجوز دوربین را بدهی."
    }

    fun requestCameraCapture(video: Boolean) {
        pendingCameraVideo = video
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCameraCapture(video)
        } else {
            mediaCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val profileCameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = profileCameraFile
        profileCameraFile = null
        if (success && file != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                stageProfileAvatar(bytes, "image/jpeg")
            } catch (error: Exception) {
                status = error.message ?: "خواندن عکس دوربین ممکن نشد."
            } finally {
                file.delete()
            }
        } else {
            file?.delete()
            status = "گرفتن عکس لغو شد."
        }
    }

    fun launchProfileCameraCapture() {
        try {
            val file = createCameraFile("jpg")
            profileCameraFile = file
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            profileCameraPicker.launch(uri)
        } catch (error: Exception) {
            profileCameraFile?.delete()
            profileCameraFile = null
            status = error.message ?: "آماده‌سازی دوربین پروفایل ناموفق بود."
        }
    }

    val profileCameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchProfileCameraCapture()
        else status = "برای گرفتن عکس پروفایل باید مجوز دوربین را بدهی."
    }

    suspend fun sendCurrentLocation() {
        val target = selected ?: throw IllegalStateException("ابتدا گفت‌وگو را باز کن.")
        if (!hasValidatedInternet()) {
            throw IllegalStateException("برای ارسال موقعیت باید اینترنت وصل باشد.")
        }
        val location = getCurrentDeviceLocation(context)
        withContext(Dispatchers.IO) {
            client.sendLocationMessage(target.id, userId, location.latitude, location.longitude, location.accuracy)
        }
        messages = withContext(Dispatchers.IO) { client.loadMessages(target.id) }
        status = "موقعیت مکانی ارسال شد."
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.any { it }) {
            scope.launch {
                try { sendCurrentLocation() }
                catch (e: Exception) { status = e.message ?: "دریافت یا ارسال موقعیت ناموفق بود." }
            }
        } else status = "مجوز دسترسی به موقعیت داده نشد."
    }

    fun requestCurrentLocation() {
        val granted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            scope.launch {
                try { sendCurrentLocation() }
                catch (e: Exception) { status = e.message ?: "دریافت یا ارسال موقعیت ناموفق بود." }
            }
        } else {
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
    val saveAttachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val item = savingAttachment
        if (uri != null && item?.attachmentPath != null) scope.launch {
            try {
                attachmentTransferTitle = "در حال دریافت فایل"
                attachmentUploadName = item.body
                cancelAttachmentUpload = false
                attachmentUploadProgress = 0f
                val bytes = withContext(Dispatchers.IO) {
                    client.downloadAttachmentBytes(
                        item.attachmentPath,
                        onProgress = { received, total ->
                            Handler(Looper.getMainLooper()).post {
                                if (!cancelAttachmentUpload) {
                                    attachmentUploadProgress = if (total > 0) (received.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                }
                            }
                        },
                        shouldCancel = { cancelAttachmentUpload }
                    )
                }
                if (cancelAttachmentUpload) throw java.io.InterruptedIOException("دریافت فایل لغو شد.")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IllegalStateException("ذخیره فایل در حافظه ممکن نشد.")
                }
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                val conversationId = savingConversationId ?: selected?.id ?: ""
                if (conversationId.isNotBlank()) { downloadRegistry.record(DownloadedZiruliAttachment(uri.toString(), conversationId, item.body, bytes.size.toLong())); downloadedAttachments = downloadRegistry.load() }
                status = "فایل در محل انتخاب‌شده ذخیره شد."
            } catch (e: Exception) {
                status = if (cancelAttachmentUpload) "دریافت فایل به درخواست تو لغو شد." else (e.message ?: "ذخیره فایل ناموفق بود.")
            } finally {
                attachmentUploadProgress = null
                attachmentUploadName = ""
                cancelAttachmentUpload = false
                savingAttachment = null
            }
        } else savingAttachment = null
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
    fun startVoiceRecording() {
        pendingVoiceFile?.delete()
        pendingVoiceFile = null
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingCallPermissionAction = "voice"
            callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        try {
            voiceRecorder.start()
            isRecordingVoice = true
            status = "در حال ضبط پیام صوتی… برای پایان ضبط، دکمهٔ ارسال را بزن."
        } catch (e: Exception) {
            status = e.message ?: "شروع ضبط صدا ناموفق بود."
        }
    }

    fun sendPendingVoice(file: File) {
        if (sendingVoice) return
        val target = selected ?: return
        scope.launch {
            sendingVoice = true
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                val queued = withContext(Dispatchers.IO) {
                    offlineAttachmentQueue.add(target.id, file.name, "audio/mp4", "voice", bytes)
                }
                pendingAttachments = offlineAttachmentQueue.load()
                file.delete()
                pendingVoiceFile = null
                if (hasValidatedInternet()) {
                    try {
                        val queuedBytes = withContext(Dispatchers.IO) { offlineAttachmentQueue.read(queued) }
                        withContext(Dispatchers.IO) {
                            client.sendAttachment(
                                target.id, userId, queued.fileName, queued.mimeType,
                                queuedBytes, "voice", queued.id
                            )
                            offlineAttachmentQueue.remove(queued.id)
                        }
                        pendingAttachments = offlineAttachmentQueue.load()
                        messages = withContext(Dispatchers.IO) { client.loadMessages(target.id) }
                        status = "پیام صوتی ارسال شد."
                    } catch (uploadError: Exception) {
                        pendingAttachments = offlineAttachmentQueue.load()
                        internetAvailable = hasValidatedInternet()
                        status = "ارسال ویس ناموفق بود؛ نسخهٔ رمزگذاری‌شده روی گوشی نگه داشته شد. از «ارسال مجدد» استفاده کن."
                    }
                } else {
                    internetAvailable = false
                    status = "ویس رمزگذاری‌شده فقط روی گوشی در صف ماند؛ ارسال نشد."
                }
            } catch (error: Exception) {
                status = error.message ?: "ذخیره یا ارسال ویس ناموفق بود."
            } finally {
                sendingVoice = false
                if (file.exists() && pendingVoiceFile !== file) file.delete()
                pendingAttachments = runCatching { offlineAttachmentQueue.load() }.getOrDefault(pendingAttachments)
            }
        }
    }
    LaunchedEffect(userId, accessToken) {
        refreshConversations()
        try { myPublicCode = withContext(Dispatchers.IO) { client.ensureMyPublicCode(userId) } }
        catch (e: Exception) { status = e.message ?: "دریافت شناسه کاربری ناموفق بود" }
        try { privacySettings = withContext(Dispatchers.IO) { privacyClient.loadPrivacy(userId) } }
        catch (e: Exception) { status = e.message ?: "دریافت تنظیمات حریم خصوصی ناموفق بود" }
        try { val profile = withContext(Dispatchers.IO) { privacyClient.loadOwnProfile(userId) }; profileFullName = profile.first; profileBio = profile.second }
        catch (e: Exception) { status = e.message ?: "دریافت اطلاعات حساب ناموفق بود" }
        try {
            ownProfile = withContext(Dispatchers.IO) { client.loadProfileCard(userId) }
            ownAvatarUrl = ownProfile?.avatarPath?.let { path ->
                withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(path) }
            }
        } catch (e: Exception) {
            status = e.message ?: "دریافت پروفایل خودت ناموفق بود."
        }
        try { isAdminUser = withContext(Dispatchers.IO) { privacyClient.isAdmin() } }
        catch (_: Exception) { isAdminUser = false }
    }

    LaunchedEffect(userId, accessToken) {
        while (true) {
            if (activeCallCoordinator == null && activeGroupCallCoordinator == null && incomingCall == null) {
                try {
                    val calls = withContext(Dispatchers.IO) { callSignaling.incomingCalls(userId) }
                    incomingCall = calls.firstOrNull()
                } catch (_: Exception) { }
            }
            delay(2200)
        }
    }

    LaunchedEffect(incomingCall?.id, accessToken) {
        val call = incomingCall
        if (call != null) {
            incomingCallerName = try {
                withContext(Dispatchers.IO) {
                    client.loadConversationMembers(call.conversationId)
                        .firstOrNull { it.id == call.callerId }
                        ?.let { profile -> profile.displayName.ifBlank { profile.fullName } }?.takeIf { it.isNotBlank() }
                        ?: "کاربر زیورالی"
                }
            } catch (_: Exception) { "کاربر زیورالی" }
        } else incomingCallerName = "کاربر زیورالی"
    }

    val latestCallCoordinator = rememberUpdatedState(activeCallCoordinator)
    val latestGroupCallCoordinator = rememberUpdatedState(activeGroupCallCoordinator)
    DisposableEffect(Unit) {
        onDispose {
            latestCallCoordinator.value?.close()
            latestGroupCallCoordinator.value?.closeLocal()
            ZiruliCallForegroundService.stop(context)
        }
    }

    fun beginOutgoingCall(type: String) {
        val required = if (type == "video") arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else arrayOf(Manifest.permission.RECORD_AUDIO)
        if (required.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            pendingCallPermissionAction = "outgoing:$type"
            callPermissionLauncher.launch(required)
            return
        }
        val conversation = selected
        if (conversation == null || conversation.kind != "direct") {
            status = "تماس فقط در گفت‌وگوی خصوصی دونفره فعال است."
            return
        }
        scope.launch {
            try {
                val peerId = withContext(Dispatchers.IO) { callSignaling.otherParticipant(conversation.id, userId) }
                activeCallType = type
                callStatus = "در حال آماده‌سازی تماس…"
                remoteVideoTrack = null
                val coordinator = WebRtcCallCoordinator(
                    context = context,
                    signaling = callSignaling,
                    userId = userId,
                    conversationId = conversation.id,
                    callType = type,
                    onRemoteVideo = { track -> Handler(Looper.getMainLooper()).post { remoteVideoTrack = track } },
                    onState = { value -> Handler(Looper.getMainLooper()).post { callStatus = value } }
                )
                activeCallCoordinator = coordinator
                ZiruliCallForegroundService.start(context, type == "video")
                coordinator.startOutgoing(peerId)
                coordinator.close()
                ZiruliCallForegroundService.stop(context)
                activeCallCoordinator = null
                remoteVideoTrack = null
                callStatus = ""
            } catch (e: Exception) {
                activeCallCoordinator?.close()
                ZiruliCallForegroundService.stop(context)
                activeCallCoordinator = null
                remoteVideoTrack = null
                callStatus = ""
                status = e.message ?: "شروع تماس ناموفق بود."
            }
        }
    }

    fun beginGroupCall() {
        val conversation = selected
        if (conversation == null || conversation.kind != "group") {
            status = "تماس صوتی گروهی فقط در گفت‌وگوی گروهی فعال است."
            return
        }
        if (!conversation.groupAllowGroupCalls) {
            status = "مدیر گروه هنوز تماس صوتی گروهی را فعال نکرده است."
            return
        }
        if (activeCallCoordinator != null || activeGroupCallCoordinator != null) {
            status = "پیش از شروع تماس گروهی، تماس فعلی را پایان بده."
            return
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingCallPermissionAction = "group_outgoing"
            callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        scope.launch {
            try {
                groupCallStatus = "در حال ورود به تماس گروهی…"
                val callId = withContext(Dispatchers.IO) {
                    callSignaling.startGroupCall(conversation.id)
                }
                val callInfo = withContext(Dispatchers.IO) { callSignaling.loadGroupCall(callId) }
                val members = withContext(Dispatchers.IO) {
                    client.loadConversationMembers(conversation.id)
                }
                groupCallProfiles = members.associateBy { it.id }
                groupCallParticipants = emptyList()
                groupCallPeerStates = emptyMap()
                groupCallMicMuted = false
                groupCallSpeakerEnabled = true
                val myRole = members.firstOrNull { it.id == userId }?.role
                groupCallCanEnd = callInfo.startedBy == userId || myRole == "owner" || myRole == "admin"
                val coordinator = ZiruliGroupCallCoordinator(
                    context = context,
                    signaling = callSignaling,
                    callId = callId,
                    userId = userId,
                    onParticipants = { participants ->
                        Handler(Looper.getMainLooper()).post {
                            groupCallParticipants = participants
                        }
                    },
                    onPeerState = { peerId, peerState ->
                        Handler(Looper.getMainLooper()).post {
                            groupCallPeerStates = groupCallPeerStates + (peerId to peerState)
                        }
                    },
                    onState = { value ->
                        Handler(Looper.getMainLooper()).post { groupCallStatus = value }
                    }
                )
                activeGroupCallId = callId
                activeGroupCallCoordinator = coordinator
                ZiruliCallForegroundService.start(context, false)
                coordinator.run()
            } catch (error: Exception) {
                status = error.message ?: "شروع تماس صوتی گروهی ناموفق بود."
            } finally {
                ZiruliCallForegroundService.stop(context)
                activeGroupCallCoordinator = null
                activeGroupCallId = null
                groupCallParticipants = emptyList()
                groupCallProfiles = emptyMap()
                groupCallPeerStates = emptyMap()
                groupCallStatus = ""
                groupCallMicMuted = false
                groupCallCanEnd = false
            }
        }
    }

    fun acceptIncomingCall(call: CallSignalingClient.Call) {
        val required = if (call.type == "video") arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else arrayOf(Manifest.permission.RECORD_AUDIO)
        if (required.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            pendingCallPermissionAction = "incoming"
            callPermissionLauncher.launch(required)
            return
        }
        scope.launch {
            try {
                incomingCall = null
                activeCallType = call.type
                callStatus = "در حال اتصال…"
                remoteVideoTrack = null
                val coordinator = WebRtcCallCoordinator(
                    context = context,
                    signaling = callSignaling,
                    userId = userId,
                    conversationId = call.conversationId,
                    callType = call.type,
                    onRemoteVideo = { track -> Handler(Looper.getMainLooper()).post { remoteVideoTrack = track } },
                    onState = { value -> Handler(Looper.getMainLooper()).post { callStatus = value } }
                )
                activeCallCoordinator = coordinator
                ZiruliCallForegroundService.start(context, call.type == "video")
                coordinator.acceptIncoming(call)
                coordinator.close()
                activeCallCoordinator = null
                remoteVideoTrack = null
                callStatus = ""
            } catch (e: Exception) {
                activeCallCoordinator?.close()
                ZiruliCallForegroundService.stop(context)
                activeCallCoordinator = null
                remoteVideoTrack = null
                callStatus = ""
                incomingCall = try {
                    withContext(Dispatchers.IO) {
                        callSignaling.getCall(call.id).takeIf { it.status == "ringing" }
                    }
                } catch (_: Exception) { null }
                status = e.message ?: "پاسخ به تماس ناموفق بود."
            }
        }
    }

    LaunchedEffect(callPermissionGranted, pendingCallPermissionAction) {
        val granted = callPermissionGranted
        val action = pendingCallPermissionAction
        if (granted != null && action != null) {
            callPermissionGranted = null
            pendingCallPermissionAction = null
            if (granted) {
                if (action == "incoming") incomingCall?.let { acceptIncomingCall(it) }
                else if (action == "voice") {
                    try { voiceRecorder.start(); isRecordingVoice = true; status = "در حال ضبط پیام صوتی…" }
                    catch (e: Exception) { status = e.message ?: "شروع ضبط صدا ناموفق بود." }
                }
                else if (action == "group_outgoing") beginGroupCall()
                else if (action.startsWith("outgoing:")) beginOutgoingCall(action.substringAfter(':'))
            } else status = "مجوز لازم برای تماس داده نشد."
        }
    }

    LaunchedEffect(notificationCallId, notificationCallAction, incomingCall?.id) {
        val requestedId = notificationCallId
        val action = notificationCallAction
        val call = incomingCall
        if (!requestedId.isNullOrBlank() && !action.isNullOrBlank() && call?.id == requestedId) {
            when (action) {
                "answer" -> acceptIncomingCall(call)
                "reject" -> {
                    incomingCall = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { callSignaling.setCallStatus(call.id, "rejected") }
                            status = "تماس رد شد."
                        } catch (error: Exception) {
                            status = error.message ?: "رد تماس ناموفق بود."
                        }
                    }
                }
            }
            onNotificationCallActionConsumed()
        }
    }

    LaunchedEffect(conversations, accessToken, userId) {
        val resolved = mutableMapOf<String, String>()
        conversations.forEach { conversation ->
            val photoPath = if (conversation.kind == "direct") {
                runCatching {
                    withContext(Dispatchers.IO) {
                        client.loadConversationMembers(conversation.id).firstOrNull { it.id != userId }?.avatarPath
                    }
                }.getOrNull() ?: conversation.avatarPath
            } else conversation.avatarPath
            if (!photoPath.isNullOrBlank()) {
                runCatching {
                    withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(photoPath) }
                }.onSuccess { resolved[conversation.id] = it }
            }
        }
        conversationAvatarUrls = resolved
    }
    LaunchedEffect(selected?.id, userId, accessToken) {
        selectedPeerProfile = null
        selectedPeerAvatarUrl = null
        val conversation = selected
        if (conversation != null && conversation.kind == "direct") {
            try {
                val peer = withContext(Dispatchers.IO) {
                    client.loadConversationMembers(conversation.id).firstOrNull { it.id != userId }
                }
                selectedPeerProfile = peer
                selectedPeerAvatarUrl = peer?.avatarPath?.let { path ->
                    withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(path) }
                }
            } catch (e: Exception) {
                status = e.message ?: "دریافت پروفایل مخاطب ناموفق بود."
            }
        }
    }
    LaunchedEffect(selected?.id, accessToken) {
        val current = selected
        if (current != null) {
            try { chatTheme = withContext(Dispatchers.IO) { client.loadConversationTheme(current.id, userId) } }
            catch (_: Exception) { chatTheme = "default" }
            internetAvailable = hasValidatedInternet()
            val realtime = SupabaseRealtimeSubscription(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken, current.id) { refreshMessages(current) }
            realtime.connect()
            try {
                while (selected?.id == current.id) {
                    delay(30000)
                    internetAvailable = hasValidatedInternet()
                    if (internetAvailable) refreshMessages(current)
                }
            } finally { realtime.close() }
        }
    }

    Column(Modifier.fillMaxSize().background(when (chatTheme) { "emerald" -> Color(0xFF071D17); "midnight" -> Color(0xFF0B1422); "wood" -> Color(0xFF21170F); "ocean" -> Color(0xFF071923); else -> Color(0xFF080B0A) }).statusBarsPadding().then(if (selected != null || showMore) Modifier.navigationBarsPadding().imePadding() else Modifier).padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 0.dp)) {
        Column(Modifier.fillMaxWidth().weight(1f)) {
        if (selected == null) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF101A16)).padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("ZIRULI", color = Color(0xFF00B887), style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    TextButton(onClick = {
                        targetUserId = ""
                        searchedUserProfile = null
                        searchedUserConversation = null
                        searchedPublicCode = ""
                        showNewChatDialog = true
                    }) { Text("جستجوی کاربر", color = Color(0xFF42D6A7)) }
                    Button(onClick = { showMore = !showMore }) { Text("بیشتر") }
                }
            }
        }
        if (showMore && selected == null) {
            Column(Modifier.fillMaxWidth().weight(1f).background(Color(0xFF101A16))) {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
                if (!showSettingsPage) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("شناسه کاربری من", color = Color(0xFF9FE3C8))
                    TextButton(onClick = {
                        ownProfile?.let { profile ->
                            profileDialogProfile = profile
                            profileDialogAvatarUrl = ownAvatarUrl
                            showProfileDialog = true
                        } ?: run { status = "پروفایل هنوز در حال دریافت است." }
                    }) { Text("مشاهده پروفایل") }
                }
                Text(if (myPublicCode.isBlank()) "در حال دریافت شناسه…" else myPublicCode, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text("برای شروع گفت‌وگوی خصوصی، شناسه ۸ رقمی مخاطب را وارد کن.", color = Color.LightGray)
                OutlinedTextField(
                    value = conversationSearch,
                    onValueChange = { conversationSearch = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    label = { Text("جست‌وجوی گفت‌وگوها") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp)
                )
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showNewChatDialog = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50.dp)) {
                        Text("جست‌وجوی کاربر")
                    }
                    Button(onClick = { showCreateGroupDialog = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50.dp)) {
                        Text("ساخت گروه")
                    }
                    Button(onClick = { showJoinGroupDialog = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50.dp)) {
                        Text("پیوستن به گروه")
                    }
                    Button(onClick = { showSettingsPage = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50.dp)) {
                        Text("تنظیمات")
                    }
                }

            if (showMore) {
            OutlinedTextField(
                value = globalSearchQuery,
                onValueChange = { globalSearchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("جست‌وجو در پیام‌ها، مخاطبان، گروه‌ها و فایل‌ها") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = {
                        val query = globalSearchQuery.trim()
                        if (query.length >= 2) scope.launch {
                            globalSearchBusy = true
                            try {
                                globalSearchResults = withContext(Dispatchers.IO) { client.searchAccount(userId, query) }
                                status = if (globalSearchResults.isEmpty()) "نتیجه‌ای برای این جست‌وجو پیدا نشد." else "${globalSearchResults.size} نتیجه پیدا شد."
                            } catch (e: Exception) {
                                status = e.message ?: "جست‌وجو ناموفق بود."
                                globalSearchResults = emptyList()
                            } finally { globalSearchBusy = false }
                        }
                    },
                    enabled = !globalSearchBusy && globalSearchQuery.trim().length >= 2
                ) { Text(if (globalSearchBusy) "در حال جست‌وجو…" else "جست‌وجو", color = Color(0xFF42D6A7)) }
                TextButton(onClick = { globalSearchQuery = ""; globalSearchResults = emptyList() }) {
                    Text("پاک‌کردن", color = Color(0xFF91A69D))
                }
            }
            if (globalSearchResults.isNotEmpty()) {
                Text("نتایج جست‌وجو", color = Color(0xFF42D6A7), style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                globalSearchResults.forEach { result ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            scope.launch {
                                try {
                                    val targetId = if (result.conversationId.isNotBlank()) result.conversationId
                                        else result.profileId?.let { profileId -> withContext(Dispatchers.IO) { client.createDirectConversation(profileId) } }
                                            ?: throw IllegalStateException("گفت‌وگوی مقصد پیدا نشد.")
                                    val refreshed = withContext(Dispatchers.IO) { client.loadConversations(userId) }
                                    conversations = refreshed
                                    val target = refreshed.firstOrNull { it.id == targetId }
                                        ?: throw IllegalStateException("گفت‌وگو در فهرست حساب پیدا نشد.")
                                    selected = target
                                    conversationPage = ""
                                    messageSearch = ""
                                    refreshMessages(target)
                                } catch (e: Exception) { status = e.message ?: "بازکردن نتیجه جست‌وجو ناموفق بود." }
                            }
                        }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text(when (result.kind) { "person" -> "👤"; "group" -> "👥"; "file" -> "📎"; else -> "💬" })
                        Column(Modifier.weight(1f)) {
                            Text(result.title, color = Color.White, maxLines = 1)
                            Text(result.detail, color = Color(0xFF91A69D), style = MaterialTheme.typography.labelSmall, maxLines = 2)
                        }
                    }
                    Divider(color = Color(0xFF23342D))
                }
            }
            }
                }
                if (showSettingsPage) {
                Text("تنظیمات", color = Color(0xFF42D6A7), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { showSettingsPage = false }) { Text("بازگشت به گزینه‌های بیشتر") }
                if (!ownAvatarUrl.isNullOrBlank()) {
                    AsyncImage(model = ownAvatarUrl, contentDescription = "تصویر پروفایل فعلی", modifier = Modifier.size(84.dp).clip(androidx.compose.foundation.shape.CircleShape))
                }
                Text(ownProfile?.let { it.displayName.ifBlank { it.fullName } }?.ifBlank { "کاربر زیورالی" } ?: "در حال دریافت پروفایل…", color = Color.White)
                Text("حساب کاربری", color = Color(0xFF9FE3C8), modifier = Modifier.padding(top = 12.dp))
                Button(
                    onClick = {
                        ownProfile?.let { profile ->
                            profileDialogProfile = profile
                            profileDialogAvatarUrl = ownAvatarUrl
                            showProfileDialog = true
                        } ?: run { status = "پروفایل هنوز در حال دریافت است." }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("مشاهده و ویرایش پروفایل") }
                Text("حریم خصوصی", color = Color(0xFF9FE3C8), modifier = Modifier.padding(top = 12.dp))
                @Suppress("UNUSED_VARIABLE")
                val privacyChoices = listOf("everyone", "contacts", "nobody")
                @Suppress("UNUSED_VARIABLE")
                val privacyLabels = mapOf("everyone" to "همه", "contacts" to "مخاطبان", "nobody" to "هیچ‌کس")
                @Composable
                fun privacyControl(label: String, current: String, update: (String) -> ZiruliPrivacySettings) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("$label: ${privacyLabels[current] ?: "همه"}", color = Color.White)
                        Button(onClick = {
                            val next = privacyChoices[(privacyChoices.indexOf(current).coerceAtLeast(0) + 1) % privacyChoices.size]
                            val changed = update(next)
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { privacyClient.savePrivacy(userId, changed) }
                                    privacySettings = changed
                                    status = "تنظیم حریم خصوصی ذخیره شد."
                                } catch (e: Exception) { status = e.message ?: "ذخیره حریم خصوصی ناموفق بود" }
                            }
                        }) { Text("تغییر") }
                    }
                }
                privacyControl("عکس پروفایل", privacySettings.profilePhoto) { privacySettings.copy(profilePhoto = it) }
                privacyControl("آخرین بازدید", privacySettings.lastSeen) { privacySettings.copy(lastSeen = it) }
                privacyControl("آنلاین بودن", privacySettings.onlineStatus) { privacySettings.copy(onlineStatus = it) }

                Button(onClick = {
                    val changed = privacySettings.copy(notifications = !privacySettings.notifications)
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { privacyClient.savePrivacy(userId, changed) }
                            privacySettings = changed
                            status = if (!changed.notifications) "اعلان‌ها غیرفعال شدند." else if (BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.FIREBASE_API_KEY.isNotBlank() && BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() && BuildConfig.FIREBASE_SENDER_ID.isNotBlank()) "تنظیم اعلان ذخیره شد؛ تحویل زنده به پیکربندی کلید سرور FCM وابسته است." else "تنظیم ذخیره شد؛ اعلان بیرون برنامه تا پیکربندی Firebase فعال نمی‌شود."
                        } catch (e: Exception) { status = e.message ?: "ذخیره تنظیم اعلان ناموفق بود." }
                    }
                }) { Text(if (privacySettings.notifications) "اعلان پیام‌ها: روشن" else "اعلان پیام‌ها: خاموش") }
                Text(
                    if (BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.FIREBASE_API_KEY.isNotBlank() && BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() && BuildConfig.FIREBASE_SENDER_ID.isNotBlank())
                        "پیکربندی Firebase در این نسخه موجود است؛ فعال‌بودن ارسال نهایی به کلید سرور FCM وابسته است."
                    else "اعلان‌های بیرون برنامه هنوز فعال نیستند؛ پیکربندی Firebase این نسخه کامل نشده است.",
                    color = Color(0xFFFFC078), modifier = Modifier.padding(vertical = 4.dp)
                )
                Button(onClick = {
                    val changed = privacySettings.copy(showMessagePreview = !privacySettings.showMessagePreview)
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { privacyClient.savePrivacy(userId, changed) }
                            privacySettings = changed
                            status = if (changed.showMessagePreview) "پیش‌نمایش متن پیام در اعلان فعال شد." else "پیش‌نمایش متن پیام مخفی شد."
                        } catch (e: Exception) { status = e.message ?: "ذخیره تنظیم پیش‌نمایش ناموفق بود." }
                    }
                }) { Text(if (privacySettings.showMessagePreview) "متن پیام در اعلان: نمایش داده شود" else "متن پیام در اعلان: مخفی") }
                Button(onClick = {
                    val changed = privacySettings.copy(lockScreenNotifications = !privacySettings.lockScreenNotifications)
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { privacyClient.savePrivacy(userId, changed) }
                            privacySettings = changed
                            status = if (changed.lockScreenNotifications) "اعلان‌ها روی صفحه قفل با محتوای خصوصی نمایش داده می‌شوند." else "محتوای اعلان‌ها روی صفحه قفل پنهان شد."
                        } catch (e: Exception) { status = e.message ?: "ذخیره حریم خصوصی اعلان ناموفق بود." }
                    }
                }) { Text(if (privacySettings.lockScreenNotifications) "صفحه قفل: اعلان خصوصی" else "صفحه قفل: محتوای اعلان مخفی") }
                if (isAdminUser) {
                Button(onClick = {
                    scope.launch {
                        try {
                            adminReports = withContext(Dispatchers.IO) { privacyClient.loadAdminReports("open", 100) }
                            showAdminReports = true
                        } catch (e: Exception) {
                            status = e.message ?: "دسترسی به صف گزارش‌های مدیریتی ممکن نیست."
                        }
                    }
                }) { Text("صف بررسی گزارش‌ها · فقط مدیر") }
                }
                Button(onClick = { showBlockedUsers = !showBlockedUsers; if (!showBlockedUsers) scope.launch { try { blockedProfiles = withContext(Dispatchers.IO) { client.loadBlockedUsers(userId) } } catch (e: Exception) { status = e.message ?: "دریافت کاربران مسدود ناموفق بود." } } }) { Text("مدیریت کاربران مسدود") }
                if (showBlockedUsers) {
                    if (blockedProfiles.isEmpty()) Text("فهرست کاربران مسدود خالی است.", color = Color.LightGray)
                    blockedProfiles.forEach { blocked ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(blocked.displayName.ifBlank { blocked.fullName }.ifBlank { blocked.handle.ifBlank { blocked.id.take(8) } }, color = Color.White)
                            TextButton(onClick = { scope.launch { try { withContext(Dispatchers.IO) { privacyClient.unblockUser(userId, blocked.id) }; blockedProfiles = blockedProfiles.filterNot { it.id == blocked.id }; status = "مسدودسازی کاربر برداشته شد." } catch (e: Exception) { status = e.message ?: "رفع مسدودسازی ناموفق بود." } } }) { Text("رفع مسدودیت") }
                        }
                    }
                }
                Button(onClick = { showPasswordDialog = true }) { Text("تغییر رمز عبور") }
                Button(onClick = { showMore = false; onSignOut() }) { Text("خروج از حساب کاربری") }
                Button(onClick = { showAbout = true }) { Text("درباره زیورالی") }
                Button(onClick = { showStorageManager = true; downloadedAttachments = downloadRegistry.load() }) { Text("مدیریت حافظه") }
                }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Button(onClick = {
                        if (showSettingsPage) showSettingsPage = false else showMore = false
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showSettingsPage) "بازگشت" else "× بستن")
                    }
                }
            }
        }
        if (selected == null) {
            if (!showMore) {
            Row(
                Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("گفت‌وگوها", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                    Text("پیام‌ها و گروه‌های تو", color = Color(0xFF91A69D), style = MaterialTheme.typography.bodySmall)
                }
                Text(" ", color = Color.Transparent)
            }
            Text("همه گفت‌وگوها", color = Color(0xFF9FE3C8), style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            if (conversations.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(top = 18.dp).background(Color(0xFF101A16), RoundedCornerShape(22.dp)).padding(24.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        Text("💬", style = MaterialTheme.typography.displaySmall)
                        Text("هنوز گفت‌وگویی نداری", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("با دکمه + یک گفت‌وگوی خصوصی شروع کن.", color = Color(0xFF91A69D), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { showNewChatDialog = true }) { Text("شروع گفت‌وگوی جدید", color = Color(0xFF42D6A7)) }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(conversations.filter { it.title.contains(conversationSearch.trim(), ignoreCase = true) }) { conversation ->
                        Row(
                            Modifier.fillMaxWidth().background(Color(0xFF101A16), RoundedCornerShape(17.dp))
                                .clickable { selected = conversation; refreshMessages(conversation) }
                                .padding(horizontal = 12.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            if (conversationAvatarUrls[conversation.id] != null) {
                                AsyncImage(
                                    model = conversationAvatarUrls[conversation.id],
                                    contentDescription = "تصویر ${conversation.title}",
                                    modifier = Modifier.size(50.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                )
                            } else {
                                Box(
                                    Modifier.size(50.dp).background(Color(0xFF174735), androidx.compose.foundation.shape.CircleShape),
                                    contentAlignment = androidx.compose.ui.Alignment.Center
                                ) {
                                    Text(conversation.title.take(1).ifBlank { "Z" }, color = Color(0xFF8DE5C4),
                                        style = MaterialTheme.typography.titleLarge)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(conversation.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                Text(if (conversation.kind == "group") "گروه" else "گفت‌وگوی خصوصی",
                                    color = Color(0xFF91A69D), style = MaterialTheme.typography.bodySmall)
                            }
                            Text("›", color = Color(0xFF42D6A7), style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
            }
            }
            if (showNewChatDialog) AlertDialog(
                onDismissRequest = {
                    showNewChatDialog = false
                    targetUserId = ""
                    searchedUserProfile = null
                    searchedUserConversation = null
                    searchedPublicCode = ""
                },
                title = { Text("جستجوی کاربر با شناسه") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = targetUserId,
                            onValueChange = {
                                targetUserId = it.filter(Char::isDigit).take(8)
                                searchedUserProfile = null
                                searchedUserConversation = null
                                searchedPublicCode = ""
                            },
                            label = { Text("شناسه ۸ رقمی کاربر") },
                            singleLine = true
                        )
                        if (searchedUserProfile != null && searchedPublicCode == targetUserId) {
                            Surface(color = Color(0xFF102D23), shape = RoundedCornerShape(14.dp)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text("کاربر پیدا شد", color = Color(0xFF42D6A7), style = MaterialTheme.typography.labelMedium)
                                    Text(searchedUserProfile!!.displayName.ifBlank { searchedUserProfile!!.fullName }.ifBlank { "کاربر زیورالی" }, color = Color.White, style = MaterialTheme.typography.titleMedium)
                                    Text(if (searchedUserProfile!!.handle.isBlank()) "شناسه: $searchedPublicCode" else "@" + searchedUserProfile!!.handle, color = Color(0xFF9FE3C8))
                                    Text("شناسه کاربر: $searchedPublicCode", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        } else if (searchedPublicCode == targetUserId && targetUserId.length == 8) {
                            Text("کاربری با این شناسه پیدا نشد.", color = Color(0xFFFFC078))
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !busy && (searchedUserProfile != null && searchedUserConversation != null || targetUserId.length == 8),
                        onClick = {
                            val foundConversation = searchedUserConversation
                            if (foundConversation != null && searchedPublicCode == targetUserId) {
                                showNewChatDialog = false
                                targetUserId = ""
                                searchedUserProfile = null
                                searchedUserConversation = null
                                searchedPublicCode = ""
                                selected = foundConversation
                                conversationPage = ""
                                refreshMessages(foundConversation)
                            } else {
                                val code = targetUserId
                                scope.launch {
                                    busy = true
                                    searchedPublicCode = ""
                                    searchedUserProfile = null
                                    searchedUserConversation = null
                                    try {
                                        val conversationId = withContext(Dispatchers.IO) { client.createDirectConversationByPublicCode(code) }
                                        val refreshed = withContext(Dispatchers.IO) { client.loadConversations(userId) }
                                        val conversation = refreshed.firstOrNull { it.id == conversationId }
                                            ?: throw IllegalStateException("گفت‌وگوی کاربر پیدا شد اما در فهرست گفتگوها قابل بارگذاری نیست.")
                                        val profile = withContext(Dispatchers.IO) {
                                            client.loadConversationMembers(conversationId).firstOrNull { it.id != userId }
                                        } ?: throw IllegalStateException("حساب کاربر پیدا شد، اما اطلاعات نمایشی آن دریافت نشد.")
                                        conversations = refreshed
                                        searchedUserProfile = profile
                                        searchedUserConversation = conversation
                                        searchedPublicCode = code
                                        status = "کاربر با موفقیت پیدا شد."
                                    } catch (e: Exception) {
                                        searchedPublicCode = code
                                        status = e.message ?: "جستجوی کاربر ناموفق بود."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                    ) { Text(if (searchedUserProfile != null && searchedUserConversation != null && searchedPublicCode == targetUserId) "شروع گفتگو" else if (busy) "در حال جستجو…" else "جستجو") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showNewChatDialog = false
                        targetUserId = ""
                        searchedUserProfile = null
                        searchedUserConversation = null
                        searchedPublicCode = ""
                    }) { Text("بستن") }
                }
            )
            if (showCreateGroupDialog) AlertDialog(
                onDismissRequest = { showCreateGroupDialog = false; groupTitle = "" },
                title = { Text("ساخت گروه جدید") },
                text = { OutlinedTextField(value = groupTitle, onValueChange = { groupTitle = it }, label = { Text("نام گروه") }, singleLine = true) },
                confirmButton = { TextButton(enabled = groupTitle.isNotBlank() && !busy, onClick = {
                    val title = groupTitle.trim()
                    showCreateGroupDialog = false
                    scope.launch {
                        busy = true
                        try { withContext(Dispatchers.IO) { client.createGroupConversation(title) }; groupTitle = ""; refreshConversations() }
                        catch (e: Exception) { status = e.message ?: "ساخت گروه ناموفق بود." }
                        finally { busy = false }
                    }
                }) { Text("ساخت گروه") } },
                dismissButton = { TextButton(onClick = { showCreateGroupDialog = false; groupTitle = "" }) { Text("انصراف") } }
            )
            if (showJoinGroupDialog) AlertDialog(
                onDismissRequest = { showJoinGroupDialog = false; inviteCode = "" },
                title = { Text("پیوستن به گروه") },
                text = { OutlinedTextField(value = inviteCode, onValueChange = { inviteCode = it }, label = { Text("کد دعوت گروه") }, singleLine = true) },
                confirmButton = { TextButton(enabled = inviteCode.isNotBlank() && !busy, onClick = {
                    val code = inviteCode.trim()
                    showJoinGroupDialog = false
                    scope.launch {
                        busy = true
                        try { withContext(Dispatchers.IO) { client.joinConversationByInvite(code) }; inviteCode = ""; refreshConversations() }
                        catch (e: Exception) { status = e.message ?: "پیوستن به گروه ناموفق بود." }
                        finally { busy = false }
                    }
                }) { Text("پیوستن") } },
                dismissButton = { TextButton(onClick = { showJoinGroupDialog = false; inviteCode = "" }) { Text("انصراف") } }
            )
        } else {
            ZiruliWhatsAppChatHeader(
                title = selected!!.title,
                kind = selected!!.kind,
                onBack = { conversationPage = ""; selected = null; messages = emptyList(); refreshConversations() },
                onVoice = {
                    if (selected!!.kind == "group") beginGroupCall() else beginOutgoingCall("audio")
                },
                onVideo = { beginOutgoingCall("video") },
                onMenu = { showChatMenu = true },
                callsEnabled = when (selected!!.kind) {
                    "group" -> selected!!.groupAllowGroupCalls &&
                        activeCallCoordinator == null && activeGroupCallCoordinator == null
                    "direct" -> activeCallCoordinator == null && activeGroupCallCoordinator == null
                    else -> false
                },
                avatarUrl = selectedPeerAvatarUrl ?: conversationAvatarUrls[selected!!.id],
                onProfile = {
                    if (selected!!.kind == "direct") {
                        val peer = selectedPeerProfile
                        if (peer != null) {
                            profileDialogProfile = peer
                            profileDialogAvatarUrl = selectedPeerAvatarUrl
                            showProfileDialog = true
                        } else status = "اطلاعات پروفایل مخاطب هنوز دریافت نشده است."
                    } else {
                        conversationPage = "info"
                        showChatMenu = false
                    }
                }
            ) {
                ConversationActionMenu(
                    conversation = selected!!,
                    expanded = showChatMenu,
                    onDismiss = { showChatMenu = false },
                    onPage = { conversationPage = it },
                    onSearchMessages = { showMessageSearch = !showMessageSearch; messageSearch = "" },
                    onFavorite = { scope.launch { try { withContext(Dispatchers.IO) { client.setConversationPreference(selected!!.id, userId, favorite = true) }; status = "گفت‌وگو به فهرست اضافه شد." } catch (e: Exception) { status = e.message ?: "عملیات ناموفق بود" } } },
                    onMute = { scope.launch { try { withContext(Dispatchers.IO) { client.setConversationPreference(selected!!.id, userId, muted = true) }; status = "اعلان‌های گفتگو بی‌صدا شد." } catch (e: Exception) { status = e.message ?: "عملیات ناموفق بود" } } },
                    onClear = { clearChatConfirm = true },
                    onLeave = { scope.launch { try { withContext(Dispatchers.IO) { client.leaveGroup(selected!!.id) }; selected = null; messages = emptyList(); conversationPage = ""; refreshConversations(); status = "از گروه خارج شدی." } catch (e: Exception) { status = e.message ?: "خروج از گروه ناموفق بود" } } },
                    onBlock = { scope.launch { try { val members = withContext(Dispatchers.IO) { client.loadConversationMembers(selected!!.id) }; val peer = members.firstOrNull { it.id != userId } ?: throw IllegalStateException("اطلاعات مخاطب پیدا نشد."); withContext(Dispatchers.IO) { client.blockUser(peer.id, userId) }; status = "کاربر مسدود شد." } catch (e: Exception) { status = e.message ?: "مسدودکردن ناموفق بود" } } },
                    onReport = { scope.launch { try { val members = withContext(Dispatchers.IO) { client.loadConversationMembers(selected!!.id) }; reportTargetId = members.firstOrNull { it.id != userId }?.id ?: throw IllegalStateException("اطلاعات مخاطب پیدا نشد."); reportReason = "" } catch (e: Exception) { status = e.message ?: "آماده‌سازی گزارش ناموفق بود." } } }
                )
            }
            ClearConversationDialog(
                visible = clearChatConfirm,
                onDismiss = { clearChatConfirm = false },
                onConfirm = {
                    clearChatConfirm = false
                    scope.launch { try { withContext(Dispatchers.IO) { client.setConversationPreference(selected!!.id, userId, hidden = true) }; selected = null; messages = emptyList(); conversationPage = ""; refreshConversations(); status = "گفت‌وگو از فهرست تو پاک شد." } catch (e: Exception) { status = e.message ?: "پاک‌کردن گفت‌وگو ناموفق بود" } }
                }
            )
            if (reportTargetId != null) AlertDialog(onDismissRequest = { reportTargetId = null }, title = { Text("گزارش کاربر") }, text = { OutlinedTextField(value = reportReason, onValueChange = { reportReason = it }, label = { Text("دلیل گزارش") }, minLines = 3) }, confirmButton = { TextButton(enabled = reportReason.trim().length >= 3, onClick = { val target = reportTargetId ?: return@TextButton; val reason = reportReason.trim(); reportTargetId = null; scope.launch { try { withContext(Dispatchers.IO) { privacyClient.submitReport(userId, target, selected?.id, null, reason) }; status = "گزارش ثبت شد و برای بررسی ارسال شد." } catch (e: Exception) { status = e.message ?: "ثبت گزارش ناموفق بود." } } }) { Text("ارسال گزارش") } }, dismissButton = { TextButton(onClick = { reportTargetId = null }) { Text("انصراف") } })
            if (conversationPage.isNotBlank()) {
                ConversationDetailsPage(
                    conversation = selected!!,
                    page = conversationPage,
                    client = client,
                    userId = userId,
                    avatarUrl = conversationAvatarUrls[selected!!.id],
                    onConversationUpdated = {
                        val currentId = selected?.id
                        scope.launch {
                            try {
                                val refreshed = withContext(Dispatchers.IO) { client.loadConversations(userId) }
                                conversations = refreshed
                                selected = refreshed.firstOrNull { it.id == currentId } ?: selected
                            } catch (error: Exception) {
                                status = error.message ?: "به‌روزرسانی گروه ناموفق بود."
                            }
                        }
                    },
                    onBack = { conversationPage = "" },
                    onStatus = { status = it },
                    onThemeChanged = { chatTheme = it }
                )
            } else {
            if (showMessageSearch) {
                OutlinedTextField(
                    value = messageSearch,
                    onValueChange = { messageSearch = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("جست‌وجو در پیام‌های این گفتگو") },
                    singleLine = true,
                    trailingIcon = { TextButton(onClick = { showMessageSearch = false; messageSearch = "" }) { Text("بستن") } }
                )
            }
            LazyColumn(Modifier.weight(1f, fill = true)) {
                items(messages.filter { messageSearch.isBlank() || (it.deletedAt == null && it.body.contains(messageSearch.trim(), ignoreCase = true)) }, key = { it.id }) { message ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(when (chatTheme) { "emerald" -> if (message.senderId == userId) Color(0xFF0D4938) else Color(0xFF10352C); "midnight" -> if (message.senderId == userId) Color(0xFF26354A) else Color(0xFF1B2636); "wood" -> if (message.senderId == userId) Color(0xFF60452F) else Color(0xFF3C3028); "ocean" -> if (message.senderId == userId) Color(0xFF16465C) else Color(0xFF17313D); else -> if (message.senderId == userId) Color(0xFF123A2B) else Color(0xFF18211D) }, RoundedCornerShape(16.dp)).combinedClickable(onClick = {}, onLongClick = { activeMessageMenuId = message.id }).pointerInput(message.id) {
                        var horizontalDrag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, amount -> horizontalDrag += amount },
                            onDragEnd = { if (horizontalDrag < -72f && message.deletedAt == null) replyingTo = message; horizontalDrag = 0f },
                            onDragCancel = { horizontalDrag = 0f }
                        )
                    }.padding(12.dp)) {
                        message.replyToId?.let { replyId ->
                            val referencedMessage = messages.firstOrNull { it.id == replyId }
                            Text("در پاسخ به: " + (referencedMessage?.body ?: "پیام قبلی"), color = Color(0xFF8FD7B9), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        val mimeType = message.attachmentMimeType.orEmpty().lowercase()
                        val mediaKind = when {
                            message.messageType == "location" -> "location"
                            message.attachmentPath.isNullOrBlank() -> "text"
                            message.messageType == "voice" -> "voice"
                            message.messageType == "video" || mimeType.startsWith("video/") -> "video"
                            message.messageType == "image" || mimeType.startsWith("image/") -> "image"
                            message.messageType == "audio" || mimeType.startsWith("audio/") -> "audio"
                            else -> "file"
                        }
                        val fileName = message.body.substringAfterLast('/').ifBlank { "ziruli-file" }
                        Text(
                            (if (message.senderId == userId) "من: " else "مخاطب: ") +
                                (if (message.deletedAt != null) "این پیام حذف شده است" else when (mediaKind) {
                                    "voice" -> "پیام صوتی"
                                    "audio" -> "فایل صوتی"
                                    "image" -> "تصویر ارسالی"
                                    "video" -> "ویدئوی ارسالی"
                                    "location" -> "موقعیت مکانی"
                                    "file" -> "سند پیوست: " + fileName
                                    else -> message.body
                                }) +
                                (if (message.editedAt != null && message.deletedAt == null) "  • ویرایش‌شده" else ""),
                            color = if (message.senderId == userId) Color(0xFF9FE3C8) else Color.White,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (message.deletedAt == null && mediaKind == "location" && message.latitude != null && message.longitude != null) {
                            MessageLocationCard(latitude = message.latitude, longitude = message.longitude)
                        }
                        if (message.deletedAt == null && !message.attachmentPath.isNullOrBlank()) {
                            when (mediaKind) {
                                "image" -> {
                                    MessageImagePreview(
                                        client = client,
                                        objectPath = message.attachmentPath,
                                        onOpen = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
                                        onError = { error -> status = error }
                                    )
                                    TextButton(onClick = {
                                        savingAttachment = message
                                        savingConversationId = selected?.id
                                        saveAttachmentPicker.launch(fileName)
                                    }) { Text("دانلود تصویر") }
                                }
                                "video" -> MessageVideoPreview(
                                    client = client,
                                    objectPath = message.attachmentPath,
                                    fileName = fileName,
                                    sizeBytes = message.attachmentSizeBytes,
                                    onPlay = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
                                    onDownload = {
                                        savingAttachment = message
                                        savingConversationId = selected?.id
                                        saveAttachmentPicker.launch(fileName)
                                    },
                                    onError = { error -> status = error }
                                )
                                "voice", "audio" -> {
                                    if (mediaKind == "audio") Text("فایل صوتی", color = Color(0xFF9FE3C8), style = MaterialTheme.typography.labelSmall)
                                    VoiceMessagePlayer(client = client, objectPath = message.attachmentPath) { error -> status = error }
                                }
                                else -> MessageFilePreview(
                                    fileName = fileName,
                                    mimeType = mimeType,
                                    sizeBytes = message.attachmentSizeBytes,
                                    onDownload = {
                                        savingAttachment = message
                                        savingConversationId = selected?.id
                                        saveAttachmentPicker.launch(fileName)
                                    }
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Text(message.createdAt.substringAfter('T').take(5), color = Color(0xFF9AAEA4), style = MaterialTheme.typography.labelSmall)
                            if (message.senderId == userId) Text(if (message.readByOthers) "  ✓✓ خوانده شد" else if (message.deliveredByOthers) "  ✓✓ تحویل شد" else "  ✓ ارسال شد", color = Color(0xFF9AAEA4), style = MaterialTheme.typography.labelSmall)
                        }
                        DropdownMenu(expanded = activeMessageMenuId == message.id, onDismissRequest = { activeMessageMenuId = null }) {
                            if (message.deletedAt == null) {
                                DropdownMenuItem(text = { Text("پاسخ") }, onClick = { activeMessageMenuId = null; replyingTo = message })
                                DropdownMenuItem(text = { Text("پسندیدن ❤️") }, onClick = { activeMessageMenuId = null; scope.launch { try { withContext(Dispatchers.IO) { client.toggleReaction(message.id, userId) }; status = "واکنش ثبت شد." } catch (e: Exception) { status = e.message ?: "ثبت واکنش ناموفق بود." } } })
                                DropdownMenuItem(text = { Text("فوروارد") }, onClick = { activeMessageMenuId = null; forwardingMessage = message })
                                if (message.senderId == userId) {
                                    DropdownMenuItem(text = { Text("ویرایش") }, onClick = { activeMessageMenuId = null; editingMessageId = message.id; editDraft = message.body })
                                    DropdownMenuItem(text = { Text("حذف") }, onClick = { activeMessageMenuId = null; scope.launch { try { withContext(Dispatchers.IO) { client.deleteMessage(message.id) }; refreshMessages(selected!!); status = "پیام حذف شد." } catch (e: Exception) { status = e.message ?: "حذف پیام ناموفق بود." } } })
                                }
                            }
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
                            }
                        }
                    }
                }
            }
            pendingMessages.filter { it.conversationId == selected!!.id }.forEach { pending ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        .background(Color(0xFF351719), RoundedCornerShape(16.dp)).padding(12.dp)
                ) {
                    Text(pending.body, color = Color.White)
                    Text("ارسال نشد — فقط روی این گوشی ذخیره شده", color = Color(0xFFFF7777))
                    if (internetAvailable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { client.sendText(pending.conversationId, userId, pending.body, pending.replyToId, pending.id) }
                                        offlineQueue.remove(pending.id)
                                        pendingMessages = offlineQueue.load()
                                        refreshMessages(selected!!)
                                        status = "پیام با انتخاب خودت دوباره ارسال شد."
                                    } catch (e: Exception) {
                                        status = e.message ?: "ارسال مجدد ناموفق بود."
                                    }
                                }
                            }) { Text("ارسال مجدد") }
                            Button(onClick = {
                                offlineQueue.remove(pending.id)
                                pendingMessages = offlineQueue.load()
                                status = "پیام ارسال‌نشده لغو شد."
                            }) { Text("لغو ارسال") }
                        }
                    }
                }
            }
            pendingAttachments.filter { it.conversationId == selected!!.id }.forEach { pending ->
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Color(0xFF351719), RoundedCornerShape(16.dp)).padding(12.dp)) {
                    Text(pending.fileName, color = Color.White)
                    Text("پیوست ارسال نشد — فایل رمزگذاری‌شده فقط روی این گوشی است", color = Color(0xFFFF7777))
                    if (internetAvailable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    try {
                                        val bytes = withContext(Dispatchers.IO) { offlineAttachmentQueue.read(pending) }
                                        withContext(Dispatchers.IO) { client.sendAttachment(pending.conversationId, userId, pending.fileName, pending.mimeType, bytes, pending.messageType, pending.id) }
                                        withContext(Dispatchers.IO) { offlineAttachmentQueue.remove(pending.id) }
                                        pendingAttachments = offlineAttachmentQueue.load()
                                        refreshMessages(selected!!)
                                        status = "پیوست با انتخاب خودت ارسال شد."
                                    } catch (e: Exception) { status = e.message ?: "ارسال مجدد پیوست ناموفق بود." }
                                }
                            }) { Text("ارسال مجدد") }
                            Button(onClick = {
                                offlineAttachmentQueue.remove(pending.id)
                                pendingAttachments = offlineAttachmentQueue.load()
                                status = "پیوست محلی لغو و از صف حذف شد."
                            }) { Text("لغو ارسال") }
                        }
                    }
                }
            }
            pendingVoiceFile?.let { voiceFile ->
                VoiceRecordingPreview(
                    file = voiceFile,
                    onSend = { sendPendingVoice(voiceFile) },
                    onRetake = { startVoiceRecording() },
                    onCancel = {
                        voiceFile.delete()
                        pendingVoiceFile = null
                        status = "ویس لغو شد."
                    },
                    sending = sendingVoice,
                    onError = { error -> status = error }
                )
            }
            if (replyingTo != null) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).background(Color(0xFF102E23), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("پاسخ به پیام", color = Color(0xFF42D6A7), style = MaterialTheme.typography.labelMedium)
                        Text(replyingTo!!.body.take(90), color = Color.White, maxLines = 1)
                    }
                    TextButton(onClick = { replyingTo = null }) { Text("لغو") }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("پیام") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    minLines = 1,
                    maxLines = 5
                )
                Button(
                    onClick = {
                        keyboardController?.hide()
                        showAttachmentMenu = true
                    },
                    modifier = Modifier.size(44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                ) { Text("＋") }
                Button(
                    onClick = {
                        if (isRecordingVoice) {
                            scope.launch {
                                try {
                                    val finishedFile = withContext(Dispatchers.IO) { voiceRecorder.stop() }
                                    isRecordingVoice = false
                                    pendingVoiceFile = finishedFile
                                    status = "ویس آماده است؛ قبل از ارسال می‌توانی گوش بدهی یا دوباره ضبط کنی."
                                } catch (e: Exception) {
                                    isRecordingVoice = false
                                    status = e.message ?: "پایان ضبط یا ذخیره صدای ضبط‌شده ناموفق بود."
                                }
                            }
                        } else if (draft.isNotBlank()) {
                            val target = selected ?: return@Button
                            val text = draft.trim()
                            if (!hasValidatedInternet()) {
                                offlineQueue.add(target.id, text, replyingTo?.id)
                                pendingMessages = offlineQueue.load()
                                draft = ""
                                replyingTo = null
                                status = "پیام فقط روی گوشی ذخیره شد؛ ارسال نشد."
                            } else {
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { client.sendText(target.id, userId, text, replyingTo?.id) }
                                        draft = ""
                                        replyingTo = null
                                        refreshMessages(target)
                                    } catch (e: Exception) {
                                        status = e.message ?: "ارسال ناموفق بود."
                                    }
                                }
                            }
                        } else {
                            startVoiceRecording()
                        }
                    },
                    modifier = Modifier.size(44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    shape = RoundedCornerShape(50.dp)
                ) { Text(if (isRecordingVoice || draft.isNotBlank()) "➤" else "🎙") }
            }
            }
            }
            }
        if (showAttachmentMenu) AlertDialog(
            onDismissRequest = { showAttachmentMenu = false },
            title = { Text("ارسال محتوا") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        showAttachmentMenu = false
                        requestCurrentLocation()
                    }, modifier = Modifier.fillMaxWidth()) { Text("ارسال لوکیشن") }
                    TextButton(onClick = {
                        showAttachmentMenu = false
                        showMediaOptions = true
                    }, modifier = Modifier.fillMaxWidth()) { Text("ارسال رسانه · عکس و ویدیو") }
                    TextButton(onClick = {
                        showAttachmentMenu = false
                        musicPicker.launch(arrayOf("audio/*"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("ارسال موسیقی") }
                    TextButton(onClick = {
                        showAttachmentMenu = false
                        attachmentPicker.launch(arrayOf("*/*"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("ارسال فایل") }
                }
            },
            confirmButton = { TextButton(onClick = { showAttachmentMenu = false }) { Text("لغو") } }
        )
        if (showMediaOptions) AlertDialog(
            onDismissRequest = { showMediaOptions = false },
            title = { Text("انتخاب رسانه") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        showMediaOptions = false
                        mediaPicker.launch(arrayOf("image/*", "video/*"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("انتخاب عکس یا ویدیو از گالری") }
                    TextButton(onClick = {
                        showMediaOptions = false
                        requestCameraCapture(false)
                    }, modifier = Modifier.fillMaxWidth()) { Text("گرفتن عکس با دوربین") }
                    TextButton(onClick = {
                        showMediaOptions = false
                        requestCameraCapture(true)
                    }, modifier = Modifier.fillMaxWidth()) { Text("ضبط ویدیو با دوربین") }
                }
            },
            confirmButton = { TextButton(onClick = { showMediaOptions = false }) { Text("لغو") } }
        )
        if (showAttachmentPreview && pendingMediaUri != null) AlertDialog(
            onDismissRequest = {
                showAttachmentPreview = false
                pendingMediaUri = null
                pendingMediaMime = ""
            },
            title = { Text("پیش‌نمایش پیش از ارسال") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pendingMediaMime.startsWith("image/")) {
                        AsyncImage(
                            model = pendingMediaUri,
                            contentDescription = "پیش‌نمایش عکس انتخاب‌شده",
                            modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp))
                        )
                    } else {
                        Text("ویدیوی انتخاب‌شده آماده ارسال است. پخش خودکار انجام نمی‌شود.", color = Color.LightGray)
                    }
                    Text("نوع فایل: ${pendingMediaMime.ifBlank { "رسانه" }}", color = Color(0xFF9FE3C8))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val uri = pendingMediaUri ?: return@TextButton
                    showAttachmentPreview = false
                    pendingMediaUri = null
                    pendingMediaMime = ""
                    scope.launch {
                        try { uploadSelectedAttachment(uri, "file") }
                        catch (e: Exception) { status = e.message ?: "ارسال رسانه ناموفق بود." }
                    }
                }) { Text("ارسال رسانه") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAttachmentPreview = false
                    pendingMediaUri = null
                    pendingMediaMime = ""
                }) { Text("لغو") }
            }
        )
        if (showAvatarSourceDialog) AlertDialog(
            onDismissRequest = { showAvatarSourceDialog = false },
            title = { Text("انتخاب تصویر پروفایل") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        showAvatarSourceDialog = false
                        profileAvatarPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp"))
                    }, modifier = Modifier.fillMaxWidth()) { Text("انتخاب از گالری") }
                    TextButton(onClick = {
                        showAvatarSourceDialog = false
                        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            profileCameraPicker.launch(null)
                        } else profileCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }, modifier = Modifier.fillMaxWidth()) { Text("گرفتن عکس با دوربین") }
                }
            },
            confirmButton = { TextButton(onClick = { showAvatarSourceDialog = false }) { Text("لغو") } }
        )
        if (showAvatarCropDialog && pendingAvatarBitmap != null) AvatarCropDialog(
            sourceBitmap = pendingAvatarBitmap!!,
            onDismiss = {
                showAvatarCropDialog = false
                pendingAvatarBytes = null
                pendingAvatarMime = null
                pendingAvatarBitmap = null
            },
            onConfirm = { cropped ->
                val output = ByteArrayOutputStream()
                cropped.compress(CompressFormat.JPEG, 90, output)
                pendingAvatarBytes = output.toByteArray()
                pendingAvatarMime = "image/jpeg"
                pendingAvatarBitmap = cropped
                showAvatarCropDialog = false
                showAvatarPreview = true
            }
        )
        if (showAvatarPreview && pendingAvatarBitmap != null) AlertDialog(
            onDismissRequest = {
                showAvatarPreview = false
                pendingAvatarBytes = null
                pendingAvatarMime = null
                pendingAvatarBitmap = null
            },
            title = { Text("پیش‌نمایش تصویر پروفایل") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsyncImage(
                        model = pendingAvatarBitmap,
                        contentDescription = "پیش‌نمایش عکس پروفایل",
                        modifier = Modifier.size(180.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    )
                    Text("قبل از ذخیره، تصویر را بررسی کن.", color = Color.LightGray)
                }
            },
            confirmButton = {
                TextButton(enabled = pendingAvatarBytes != null && pendingAvatarMime != null && !busy, onClick = {
                    val bytes = pendingAvatarBytes ?: return@TextButton
                    val mime = pendingAvatarMime ?: return@TextButton
                    scope.launch {
                        busy = true
                        try {
                            withContext(Dispatchers.IO) { privacyClient.uploadOwnAvatar(userId, mime, bytes) }
                            val refreshed = withContext(Dispatchers.IO) { client.loadProfileCard(userId) }
                            ownProfile = refreshed
                            ownAvatarUrl = refreshed?.avatarPath?.let { path ->
                                withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(path) }
                            }
                            profileDialogProfile = refreshed
                            profileDialogAvatarUrl = ownAvatarUrl
                            showAvatarPreview = false
                            pendingAvatarBytes = null
                            pendingAvatarMime = null
                            pendingAvatarBitmap = null
                            status = "تصویر پروفایل ذخیره و به‌روزرسانی شد."
                        } catch (e: Exception) {
                            status = e.message ?: "ذخیره تصویر پروفایل ناموفق بود."
                        } finally { busy = false }
                    }
                }) { Text(if (busy) "در حال ذخیره…" else "ذخیره تصویر") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAvatarPreview = false
                    pendingAvatarBytes = null
                    pendingAvatarMime = null
                    pendingAvatarBitmap = null
                }) { Text("لغو") }
            }
        )
        if (showProfileDialog && profileDialogProfile != null) ZiruliProfileDialog(
            profile = profileDialogProfile!!,
            avatarUrl = profileDialogAvatarUrl,
            isOwnProfile = profileDialogProfile!!.id == userId,
            onDismiss = { showProfileDialog = false },
            onChangeAvatar = {
                showProfileDialog = false
                showAvatarSourceDialog = true
            },
            onSaveProfile = if (profileDialogProfile!!.id == userId) ({ fullName, displayName, handle, bio ->
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) {
                            if (handle != ownProfile?.handle) privacyClient.changeOwnHandle(handle)
                            privacyClient.updateOwnProfile(userId, fullName, displayName, bio)
                        }
                        val refreshed = withContext(Dispatchers.IO) { client.loadProfileCard(userId) }
                            ?: throw IllegalStateException("پروفایل ذخیره شد اما بازخوانی آن ممکن نشد.")
                        ownProfile = refreshed
                        profileDialogProfile = refreshed
                        profileFullName = refreshed.fullName
                        profileBio = refreshed.bio
                        refreshConversations()
                        status = "اطلاعات پروفایل به‌روزرسانی شد."
                    } catch (e: Exception) {
                        status = e.message ?: "ذخیره پروفایل ناموفق بود."
                    } finally { busy = false }
                }
            }) else null,
            saving = busy,
            onRemoveAvatar = if (profileDialogProfile!!.id == userId) ({
                scope.launch {
                    busy = true
                    try {
                        withContext(Dispatchers.IO) { privacyClient.removeOwnAvatar(userId, ownProfile?.avatarPath) }
                        val refreshed = withContext(Dispatchers.IO) { client.loadProfileCard(userId) }
                        ownProfile = refreshed
                        ownAvatarUrl = null
                        profileDialogProfile = refreshed
                        profileDialogAvatarUrl = null
                        status = "تصویر پروفایل حذف شد."
                    } catch (e: Exception) {
                        status = e.message ?: "حذف تصویر پروفایل ناموفق بود."
                    } finally { busy = false }
                }
            }) else null
        )
        if (attachmentUploadProgress != null) AlertDialog(
            onDismissRequest = { cancelAttachmentUpload = true },
            title = { Text(attachmentTransferTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(attachmentUploadName, color = Color.White)
                    LinearProgressIndicator(progress = attachmentUploadProgress ?: 0f, modifier = Modifier.fillMaxWidth())
                    Text("${((attachmentUploadProgress ?: 0f) * 100).toInt()}٪", color = Color(0xFF9FE3C8))
                }
            },
            confirmButton = {
                TextButton(onClick = { cancelAttachmentUpload = true }) { Text("لغو انتقال") }
            }
        )
        if (showStorageManager) AlertDialog(onDismissRequest = { showStorageManager = false }, title = { Text("مدیریت حافظه") }, text = { Column {
            Text("حجم فایل‌های ذخیره‌شده: ${downloadedAttachments.sumOf { it.byteSize }} بایت", color = Color(0xFF9FE3C8))
            downloadedAttachments.groupBy { it.conversationId }.forEach { (conversationId, items) ->
                val title = conversations.firstOrNull { it.id == conversationId }?.title ?: "گفت‌وگوی قبلی"
                Text(title, color = Color.White, modifier = Modifier.padding(top = 8.dp))
                items.forEach { item -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("${item.displayName} · ${item.byteSize} بایت", color = Color.LightGray); TextButton(onClick = { pendingDeleteDownload = item }) { Text("حذف") } } }
            }
            if (downloadedAttachments.isEmpty()) Text("هنوز فایلی با این ابزار ذخیره نشده است.", color = Color.LightGray)
            if (downloadedAttachments.isNotEmpty()) TextButton(onClick = { confirmClearAllDownloads = true }) { Text("پاک‌سازی همه فایل‌های ذخیره‌شده") }
        } }, confirmButton = { TextButton(onClick = { showStorageManager = false }) { Text("بستن") } })
        if (pendingDeleteDownload != null) AlertDialog(onDismissRequest = { pendingDeleteDownload = null }, title = { Text("حذف نسخه ذخیره‌شده؟") }, text = { Text("فقط فایل ذخیره‌شده روی گوشی حذف می‌شود؛ پیام و فایل اصلی گفت‌وگو در سرور باقی می‌ماند.") }, confirmButton = { TextButton(onClick = { val item = pendingDeleteDownload ?: return@TextButton; pendingDeleteDownload = null; try { context.contentResolver.delete(Uri.parse(item.uri), null, null); downloadRegistry.remove(item.uri); downloadedAttachments = downloadRegistry.load(); status = "نسخه محلی فایل حذف شد." } catch (e: Exception) { status = e.message ?: "حذف فایل محلی ناموفق بود." } }) { Text("حذف نسخه محلی") } }, dismissButton = { TextButton(onClick = { pendingDeleteDownload = null }) { Text("انصراف") } })
        if (confirmClearAllDownloads) AlertDialog(onDismissRequest = { confirmClearAllDownloads = false }, title = { Text("پاک‌سازی همه دانلودها؟") }, text = { Text("فقط نسخه‌های ذخیره‌شده در فهرست زیورالی حذف می‌شوند؛ پیام‌ها و فایل‌های اصلی سرور حذف نمی‌شوند.") }, confirmButton = { TextButton(onClick = { confirmClearAllDownloads = false; downloadedAttachments.toList().forEach { item -> runCatching { context.contentResolver.delete(Uri.parse(item.uri), null, null) }; downloadRegistry.remove(item.uri) }; downloadedAttachments = downloadRegistry.load(); status = "پاک‌سازی نسخه‌های محلی انجام شد." }) { Text("پاک‌سازی") } }, dismissButton = { TextButton(onClick = { confirmClearAllDownloads = false }) { Text("انصراف") } })
        if (showAbout) AlertDialog(onDismissRequest = { showAbout = false }, title = { Text("ZIRULI") }, text = { Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) { Text("Z", color = Color(0xFF00B887), style = MaterialTheme.typography.displayLarge); Text("زیورالی", color = Color.White); Text("ساخته‌شده توسط BAHRAM DIGITAL", color = Color(0xFF9FE3C8)); Text("توسعه‌دهنده: بهرام اصلانی", color = Color.LightGray) } }, confirmButton = { TextButton(onClick = { showAbout = false }) { Text("بستن") } })


        if (showPasswordDialog) AlertDialog(
            onDismissRequest = { showPasswordDialog = false; passwordDraft = "" },
            title = { Text("تغییر رمز عبور") },
            text = { OutlinedTextField(value = passwordDraft, onValueChange = { passwordDraft = it }, label = { Text("رمز جدید · حداقل ۸ نویسه، حرف و عدد") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)) },
            confirmButton = { TextButton(enabled = isZiruliPasswordStrong(passwordDraft), onClick = {
                val newPassword = passwordDraft
                scope.launch {
                    try {
                        onChangePassword(newPassword)
                        passwordDraft = ""
                        showPasswordDialog = false
                        status = "رمز عبور تغییر کرد."
                    } catch (e: Exception) { status = e.message ?: "تغییر رمز عبور ناموفق بود." }
                }
            }) { Text("ذخیره رمز جدید") } },
            dismissButton = { TextButton(onClick = { showPasswordDialog = false; passwordDraft = "" }) { Text("انصراف") } }
        )
        if (showAdminReports) AlertDialog(
            onDismissRequest = { showAdminReports = false },
            title = { Text("صف بررسی گزارش‌ها") },
            text = { Column {
                if (adminReports.isEmpty()) Text("گزارش بازی برای بررسی وجود ندارد.", color = Color.LightGray)
                adminReports.forEach { report ->
                    Text(report.reason, color = Color.White)
                    Text("وضعیت: ${report.status} · ${report.createdAt}", color = Color.LightGray)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { scope.launch { try { withContext(Dispatchers.IO) { privacyClient.reviewAdminReport(report.id, "reviewing") }; adminReports = adminReports.filterNot { it.id == report.id }; status = "گزارش بررسی شد." } catch (e: Exception) { status = e.message ?: "تغییر وضعیت گزارش ناموفق بود." } } }) { Text("در حال بررسی") }
                        TextButton(onClick = { scope.launch { try { withContext(Dispatchers.IO) { privacyClient.reviewAdminReport(report.id, "closed") }; adminReports = adminReports.filterNot { it.id == report.id }; status = "اقدام روی گزارش ثبت شد." } catch (e: Exception) { status = e.message ?: "ثبت اقدام ناموفق بود." } } }) { Text("بستن گزارش") }
                        TextButton(onClick = { scope.launch { try { withContext(Dispatchers.IO) { privacyClient.reviewAdminReport(report.id, "closed") }; adminReports = adminReports.filterNot { it.id == report.id }; status = "گزارش رد شد." } catch (e: Exception) { status = e.message ?: "رد گزارش ناموفق بود." } } }) { Text("رد") }
                    }
                    Divider(color = Color.DarkGray)
                }
            } },
            confirmButton = { TextButton(onClick = { showAdminReports = false }) { Text("بستن") } }
        )
        if (forwardingMessage != null) AlertDialog(onDismissRequest = { forwardingMessage = null }, title = { Text("انتخاب گفت‌وگو برای فوروارد") }, text = { Column { conversations.filter { it.id != selected?.id }.forEach { destination -> TextButton(onClick = { val original = forwardingMessage ?: return@TextButton; forwardingMessage = null; scope.launch { try { withContext(Dispatchers.IO) { client.forwardMessage(original.id, destination.id, userId) }; status = "پیام فوروارد شد."; if (selected?.id == destination.id) refreshMessages(destination) } catch (e: Exception) { status = e.message ?: "فوروارد ناموفق بود." } } }) { Text(destination.title) } } } }, confirmButton = { TextButton(onClick = { forwardingMessage = null }) { Text("بستن") } })
        if (incomingCall != null && activeCallCoordinator == null) {
            val call = incomingCall!!
            ZiruliIncomingCallDialog(
                callerName = incomingCallerName,
                callType = call.type,
                onAccept = { acceptIncomingCall(call) },
                onReject = {
                    scope.launch {
                        try { withContext(Dispatchers.IO) { callSignaling.setCallStatus(call.id, "rejected") } }
                        catch (e: Exception) { status = e.message ?: "رد تماس ناموفق بود." }
                        incomingCall = null
                    }
                }
            )
        }
        if (activeGroupCallCoordinator != null) {
            val coordinator = activeGroupCallCoordinator!!
            val groupDisplayParticipants = groupCallParticipants.map { participant ->
                val profile = groupCallProfiles[participant.userId]
                val displayName = profile?.displayName?.takeIf { it.isNotBlank() } ?: profile?.fullName?.takeIf { it.isNotBlank() }
                    ?: profile?.handle?.takeIf { it.isNotBlank() }
                    ?: if (participant.userId == userId) "شما" else "عضو گروه"
                ZiruliGroupCallMemberDisplay(
                    userId = participant.userId,
                    displayName = displayName,
                    microphoneMuted = participant.micMuted,
                    connectionState = if (participant.userId == userId) "این دستگاه" else
                        groupCallPeerStates[participant.userId] ?: "در حال اتصال…"
                )
            }
            ZiruliGroupCallDialog(
                groupName = selected?.title ?: "گروه زیورالی",
                callStatus = groupCallStatus,
                participants = groupDisplayParticipants,
                currentUserId = userId,
                microphoneMuted = groupCallMicMuted,
                speakerEnabled = groupCallSpeakerEnabled,
                canEndForEveryone = groupCallCanEnd,
                onToggleMicrophone = {
                    val next = !groupCallMicMuted
                    coordinator.setMicrophoneMuted(next)
                    groupCallMicMuted = next
                },
                onToggleSpeaker = {
                    val next = !groupCallSpeakerEnabled
                    coordinator.setSpeakerEnabled(next)
                    groupCallSpeakerEnabled = next
                },
                onLeave = {
                    scope.launch {
                        runCatching { coordinator.leave() }.onFailure {
                            status = it.message ?: "خروج از تماس گروهی ناموفق بود."
                        }
                    }
                },
                onEndForEveryone = {
                    scope.launch {
                        runCatching { coordinator.endForEveryone() }.onFailure {
                            status = it.message ?: "پایان تماس برای همه ناموفق بود."
                        }
                    }
                }
            )
        }
        if (activeCallCoordinator != null) {
            ZiruliActiveCallDialog(
                callType = activeCallType,
                callStatus = callStatus,
                coordinator = activeCallCoordinator!!,
                remoteVideoTrack = remoteVideoTrack,
                onHangUp = {
                    activeCallCoordinator?.close()
                    ZiruliCallForegroundService.stop(context)
                    activeCallCoordinator = null
                    remoteVideoTrack = null
                    callStatus = ""
                }
            )
        }
        if (status.isNotBlank()) Text(status, color = Color(0xFFB9E8D6), modifier = Modifier.padding(top = 8.dp))
        if (selected == null && !showMore && conversationPage.isBlank()) Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 4.dp).background(Color(0xFF101A16)).padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Button(onClick = { selected = null; messages = emptyList(); refreshConversations() }) {
                Text("گفتگوها")
            }
            Button(onClick = {
                showStorageManager = true
                downloadedAttachments = downloadRegistry.load()
            }) { Text("کتابخانه") }
            Button(onClick = { showMore = !showMore }) { Text("بیشتر") }
        }
        }
    }
