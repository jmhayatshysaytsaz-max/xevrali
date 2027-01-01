package digital.bahram.ziruli

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging

class MainActivity : ComponentActivity() {
    private var pendingOAuthUrl by mutableStateOf<String?>(null)
    private var passwordResetToken by mutableStateOf<String?>(null)
    private var notificationCallId by mutableStateOf<String?>(null)
    private var notificationCallAction by mutableStateOf<String?>(null)
    private var notificationConversationId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingOAuthUrl = intent?.dataString
        notificationCallId = intent?.getStringExtra("ziruli_call_id")
        notificationCallAction = intent?.getStringExtra("ziruli_call_action")
        notificationConversationId = intent?.getStringExtra("ziruli_conversation_id")
        configureFirebaseMessaging()
        val prefs = getSharedPreferences("ziruli_session", MODE_PRIVATE)
        val authClient = SupabaseAuthClient(applicationContext)
        setContent {
            val scope = rememberCoroutineScope()
            var accessToken by remember { mutableStateOf("") }
            var userId by remember { mutableStateOf("") }
            var restoring by remember { mutableStateOf(true) }
            var authError by remember { mutableStateOf("") }
            var showPermissionIntro by remember {
                mutableStateOf(!getSharedPreferences("ziruli_first_run", MODE_PRIVATE).getBoolean("permission_intro_seen", false))
            }
            val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
                if (results.values.any { !it }) authError = "بعضی مجوزها داده نشدند؛ می‌توانی بعداً از تنظیمات گوشی فعالشان کنی."
            }

            // Process OAuth callback before session refresh. Running both effects concurrently
            // can erase the one-time PKCE verifier when an older cached refresh token is invalid.
            LaunchedEffect(pendingOAuthUrl) {
                val callback = pendingOAuthUrl
                if (callback != null) {
                    pendingOAuthUrl = null
                    try {
                        val isRecovery = authClient.isPasswordRecoveryCallback(callback)
                        val session = withContext(Dispatchers.IO) { if (isRecovery) authClient.completePasswordRecovery(callback) else authClient.completeGoogleOAuth(callback) }
                        if (!isRecovery) withContext(Dispatchers.IO) {
                            authClient.ensureGConnectProfile(session.accessToken)
                        }
                        accessToken = session.accessToken
                        userId = session.userId
                        if (isRecovery) passwordResetToken = session.accessToken
                        authError = ""
                    } catch (error: Exception) {
                        authError = error.message ?: "ورود با گوگل ناموفق بود."
                    } finally {
                        restoring = false
                    }
                } else {
                    val cached = authClient.cachedSession()
                    if (cached != null) {
                        accessToken = cached.accessToken
                        userId = cached.userId
                    }
                    try {
                        val session = withContext(Dispatchers.IO) { authClient.refreshSession() }
                        if (session != null) {
                            withContext(Dispatchers.IO) { authClient.ensureGConnectProfile(session.accessToken) }
                            accessToken = session.accessToken
                            userId = session.userId
                        } else if (cached != null) {
                            accessToken = ""
                            userId = ""
                        }
                    } catch (error: Exception) {
                        if (cached != null) {
                            runCatching {
                                withContext(Dispatchers.IO) { authClient.ensureGConnectProfile(cached.accessToken) }
                            }.onSuccess {
                                accessToken = cached.accessToken
                                userId = cached.userId
                            }.onFailure {
                                accessToken = ""
                                userId = ""
                                authError = it.message ?: "بازیابی حساب GConnect ناموفق بود."
                            }
                        } else {
                            authError = error.message ?: "اتصال به سرور برقرار نشد."
                        }
                    } finally {
                        restoring = false
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF25D366), secondary = Color(0xFF128C7E), background = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF), onBackground = Color(0xFF111B21), onSurface = Color(0xFF111B21))) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    when {
                        restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        passwordResetToken != null -> PasswordResetScreen(client = authClient, accessToken = passwordResetToken!!, onComplete = { passwordResetToken = null; authError = "" }, onCancel = { passwordResetToken = null })
                        accessToken.isNotBlank() && userId.isNotBlank() -> ChatHomeScreen(
                            userId = userId, accessToken = accessToken,
                            notificationCallId = notificationCallId,
                            notificationCallAction = notificationCallAction,
                            notificationConversationId = notificationConversationId,
                            onNotificationConversationConsumed = { notificationConversationId = null },
                            onNotificationCallActionConsumed = { notificationCallId = null; notificationCallAction = null },
                            onChangePassword = { newPassword -> withContext(Dispatchers.IO) { authClient.updatePassword(accessToken, newPassword) } },
                            onSignOut = {
                                val tokenToRevoke = accessToken
                                val pushToken = getSharedPreferences("ziruli_push", MODE_PRIVATE).getString("fcm_token", null)
                                scope.launch {
                                    if (!pushToken.isNullOrBlank()) {
                                        runCatching {
                                            withContext(Dispatchers.IO) {
                                                PushNotificationClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, tokenToRevoke).removeToken(pushToken)
                                            }
                                        }
                                    }
                                    getSharedPreferences("ziruli_push", MODE_PRIVATE).edit().remove("fcm_token").apply()
                                    try { withContext(Dispatchers.IO) { authClient.signOut(tokenToRevoke) } }
                                    catch (_: Exception) { prefs.edit().clear().apply() }
                                    accessToken = ""; userId = ""
                                }
                            }
                        )
                        else -> AuthScreen(client = authClient, externalMessage = authError, onGoogleSignIn = {
                            try {
                                val url = authClient.createGoogleOAuthUrl()
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (error: Exception) { authError = error.message ?: "باز کردن ورود گوگل ناموفق بود." }
                        }) { result ->
                            accessToken = result.accessToken; userId = result.userId; authError = ""
                        }
                    }

                    }
                    if (showPermissionIntro) {
                        AlertDialog(
                            onDismissRequest = {
                                getSharedPreferences("ziruli_first_run", MODE_PRIVATE).edit().putBoolean("permission_intro_seen", true).apply()
                                showPermissionIntro = false
                            },
                            title = { Text("مجوزهای اولیه GConnect") },
                            text = { Text("برای اعلان پیام‌ها، تماس صوتی و تصویری و ثبت عکس، GConnect به مجوز اعلان، دوربین و میکروفون نیاز دارد. انتخابت قابل تغییر است و می‌توانی بدون دادن مجوز هم وارد برنامه شوی.") },
                            confirmButton = {
                                Button(onClick = {
                                    getSharedPreferences("ziruli_first_run", MODE_PRIVATE).edit().putBoolean("permission_intro_seen", true).apply()
                                    showPermissionIntro = false
                                    val requested = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                    if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
                                    permissionLauncher.launch(requested.toTypedArray())
                                }) { Text("درخواست مجوزها") }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    getSharedPreferences("ziruli_first_run", MODE_PRIVATE).edit().putBoolean("permission_intro_seen", true).apply()
                                    showPermissionIntro = false
                                }) { Text("فعلاً نه") }
                            }
                        )
                    }
                }
            }
        }
    }


    private fun configureFirebaseMessaging() {
        val appId = BuildConfig.FIREBASE_APP_ID
        val apiKey = BuildConfig.FIREBASE_API_KEY
        val projectId = BuildConfig.FIREBASE_PROJECT_ID
        val senderId = BuildConfig.FIREBASE_SENDER_ID
        if (appId.isBlank() || apiKey.isBlank() || projectId.isBlank() || senderId.isBlank()) return
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setApplicationId(appId)
                    .setApiKey(apiKey)
                    .setProjectId(projectId)
                    .setGcmSenderId(senderId)
                    .build()
                FirebaseApp.initializeApp(this, options)
            }
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                getSharedPreferences("ziruli_push", MODE_PRIVATE).edit().putString("fcm_token", token).apply()
            }
        } catch (_: Exception) {
            // The app remains usable when Firebase has not yet been configured for this build.
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.dataString?.let { pendingOAuthUrl = it }
        notificationCallId = intent.getStringExtra("ziruli_call_id")
        notificationCallAction = intent.getStringExtra("ziruli_call_action")
        notificationConversationId = intent.getStringExtra("ziruli_conversation_id")
    }
}
