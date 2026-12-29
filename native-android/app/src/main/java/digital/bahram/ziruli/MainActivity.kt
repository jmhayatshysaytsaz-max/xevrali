package digital.bahram.ziruli

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ziruli_session", MODE_PRIVATE)
        val authClient = SupabaseAuthClient(applicationContext)
        setContent {
            var accessToken by remember { mutableStateOf(prefs.getString("access_token", "").orEmpty()) }
            var userId by remember { mutableStateOf(prefs.getString("user_id", "").orEmpty()) }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    if (accessToken.isNotBlank() && userId.isNotBlank()) {
                        ChatHomeScreen(
                            userId = userId,
                            accessToken = accessToken,
                            onSignOut = {
                                prefs.edit().clear().apply()
                                accessToken = ""
                                userId = ""
                            }
                        )
                    } else {
                        AuthScreen(client = authClient) { result ->
                            accessToken = result.accessToken
                            userId = result.userId
                        }
                    }
                }
            }
        }
    }
}
