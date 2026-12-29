package digital.bahram.ziruli

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Emerald = Color(0xFF00A878)
private val Ink = Color(0xFF080B0A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Ink) {
                    ZiruliWelcome()
                }
            }
        }
    }
}

@Composable
private fun ZiruliWelcome() {
    Box(
        modifier = Modifier.fillMaxSize().background(Ink).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("ZIRULI", color = Emerald, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("زیورالی", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("پیام‌رسان آنلاین", color = Color.LightGray, fontSize = 15.sp)
            Text("BAHRAM DIGITAL", color = Emerald, fontSize = 11.sp, letterSpacing = 3.sp)
        }
    }
}
