package digital.bahram.ziruli

import android.content.Intent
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

class MainActivity : ComponentActivity() {
    private var pendingOAuthUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "ziruli_messages",
                "پیام‌های زیرولی",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "اعلان پیام‌های جدید زیرولی روی صفحه گوشی"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        pendingOAuthUrl = intent?.dataString
        val prefs = getSharedPreferences("ziruli_session", MODE_PRIVATE)
        val authClient = SupabaseAuthClient(applicationContext)
        setContent {
            val scope = rememberCoroutineScope()
            var accessToken by remember { mutableStateOf("") }
            var userId by remember { mutableStateOf("") }
            var restoring by remember { mutableStateOf(true) }
            var authError by remember { mutableStateOf("") }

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
            }

            LaunchedEffect(pendingOAuthUrl) {
                val callback = pendingOAuthUrl ?: return@LaunchedEffect
                pendingOAuthUrl = null
                try {
                    val session = withContext(Dispatchers.IO) { authClient.completeGoogleOAuth(callback) }
                    accessToken = session.accessToken
                    userId = session.userId
                    authError = ""
                } catch (error: Exception) {
                    authError = error.message ?: "ورود با گوگل ناموفق بود."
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
                            onSignOut = {
                                val tokenToRevoke = accessToken
                                scope.launch {
                                    try { withContext(Dispatchers.IO) { authClient.signOut(tokenToRevoke) } }
                                    catch (_: Exception) { prefs.edit().clear().apply() }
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
