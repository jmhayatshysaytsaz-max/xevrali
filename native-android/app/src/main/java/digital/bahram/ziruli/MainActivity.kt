package digital.bahram.ziruli

import android.os.Bundle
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ziruli_session", MODE_PRIVATE)
        val authClient = SupabaseAuthClient(applicationContext)
        setContent {
            val scope = rememberCoroutineScope()
            var accessToken by remember { mutableStateOf("") }
            var userId by remember { mutableStateOf("") }
            var restoring by remember { mutableStateOf(true) }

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
                        else -> AuthScreen(client = authClient) { result ->
                            accessToken = result.accessToken
                            userId = result.userId
                        }
                    }
                }
            }
        }
    }
}
