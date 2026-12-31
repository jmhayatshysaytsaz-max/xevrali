package digital.bahram.ziruli

import android.content.Intent
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import android.os.Bundle
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collect

class MainActivity : ComponentActivity() {
    private var pendingOAuthUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val privacyPrefs = getSharedPreferences("ziruli_privacy_settings", MODE_PRIVATE)
        if (privacyPrefs.getBoolean("hide_screen_in_recents", true)) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val previewChannel = NotificationChannel(
                "ziruli_messages_preview",
                "پیام‌های زیرولی با نمایش متن",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "اعلان پیام‌های جدید زیرولی با پیش‌نمایش متن روی صفحه قفل"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            val privateChannel = NotificationChannel(
                "ziruli_messages_private",
                "پیام‌های زیرولی خصوصی",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "اعلان پیام‌های جدید زیرولی بدون نمایش متن روی صفحه قفل"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(previewChannel)
            manager.createNotificationChannel(privateChannel)
        }
        pendingOAuthUrl = intent?.dataString
        val authClient = SupabaseAuthClient(applicationContext)
        setContent {
            val scope = rememberCoroutineScope()
            var accessToken by remember { mutableStateOf("") }
            var userId by remember { mutableStateOf("") }
            var restoring by remember { mutableStateOf(true) }
            var authError by remember { mutableStateOf("") }
            val startupPermissionsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { }
            LaunchedEffect(Unit) {
                val permissionPrefs = getSharedPreferences("ziruli_startup_permissions", MODE_PRIVATE)
                if (!permissionPrefs.getBoolean("requested_once", false)) {
                    permissionPrefs.edit().putBoolean("requested_once", true).apply()
                    val requested = buildList {
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                        add(Manifest.permission.CAMERA)
                        add(Manifest.permission.RECORD_AUDIO)
                    }
                    startupPermissionsLauncher.launch(requested.toTypedArray())
                }
            }

            // Restore an existing session first, then consume OAuth callbacks as events.
            // Keeping the callback until processing finishes prevents the key change from
            // cancelling this very LaunchedEffect while the token exchange is in flight.
            LaunchedEffect(Unit) {
                try {
                    val session = withContext(Dispatchers.IO) { authClient.refreshSession() }
                    if (session != null) {
                        accessToken = session.accessToken
                        userId = session.userId
                    }
                } catch (_: Exception) {
                    // Keep the sign-in screen available if the network is temporarily unavailable.
                } finally {
                    restoring = false
                }

                snapshotFlow { pendingOAuthUrl }.filterNotNull().collect { callback ->
                    try {
                        val session = withContext(Dispatchers.IO) {
                            authClient.completeGoogleOAuth(callback)
                        }
                        accessToken = session.accessToken
                        userId = session.userId
                        authError = ""
                    } catch (error: Exception) {
                        authError = error.message ?: "ورود با گوگل ناموفق بود."
                    } finally {
                        if (pendingOAuthUrl == callback) pendingOAuthUrl = null
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme(
                    primary = Color(0xFF00A878),
                    background = Color(0xFF080B0A),
                    surface = Color(0xFF101513),
                    onBackground = Color.White,
                    onSurface = Color.White
                )) {
                    when {
                        restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        accessToken.isNotBlank() && userId.isNotBlank() -> ChatHomeScreen(
                            userId = userId,
                            accessToken = accessToken,
                            onScreenPrivacyChanged = { enabled ->
                                if (enabled) {
                                    window.setFlags(
                                        android.view.WindowManager.LayoutParams.FLAG_SECURE,
                                        android.view.WindowManager.LayoutParams.FLAG_SECURE
                                    )
                                } else {
                                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                                }
                            },
                            onSignOut = {
                                val tokenToRevoke = accessToken
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { authClient.signOut(tokenToRevoke) }
                                    } catch (_: Exception) {
                                        authClient.clearSession()
                                    }
                                    accessToken = ""
                                    userId = ""
                                }
                            }
                        )
                        else -> AuthScreen(
                            client = authClient,
                            externalMessage = authError,
                            onGoogleSignIn = {
                                try {
                                    val url = authClient.createGoogleOAuthUrl()
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (error: Exception) {
                                    authError = error.message ?: "باز کردن ورود گوگل ناموفق بود."
                                }
                            }
                        ) { result ->
                            accessToken = result.accessToken
                            userId = result.userId
                            authError = ""
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingOAuthUrl = intent.dataString
    }
}
