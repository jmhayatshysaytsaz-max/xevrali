package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import coil.compose.AsyncImage
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Native Compose chat toolbar inspired by the supplied WhatsApp UI reference.
 * Every visible action delegates to the existing ZIRULI call, navigation and menu handlers.
 */
@Composable
fun ZiruliWhatsAppChatHeader(
    title: String,
    kind: String,
    onBack: () -> Unit,
    onVoice: () -> Unit,
    onVideo: () -> Unit,
    onMenu: () -> Unit,
    callsEnabled: Boolean,
    avatarUrl: String? = null,
    onProfile: () -> Unit = {},
    menuContent: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF10221B), RoundedCornerShape(22.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HeaderAction("‹", "بازگشت", onBack)
        Box(
            modifier = Modifier
                .size(43.dp)
                .clip(CircleShape)
                .background(Color(0xFF176044))
                .clickable(onClick = onProfile),
            contentAlignment = Alignment.Center
        ) {
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = "پروفایل $title",
                    modifier = Modifier.size(43.dp).clip(CircleShape)
                )
            } else {
                Text(
                    title.trim().take(1).ifBlank { "Z" },
                    color = Color(0xFFB7F5D9),
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Column(modifier = Modifier.weight(1f).clickable(onClick = onProfile)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                if (kind == "group" || kind == "channel") "گفت‌وگوی گروهی" else "گفت‌وگوی خصوصی",
                color = Color(0xFF91B7A5)
            )
        }
        if (kind == "direct") {
            HeaderAction("☎", "تماس صوتی", onVoice, callsEnabled)
            HeaderAction("▣", "تماس تصویری", onVideo, callsEnabled)
        } else if (kind == "group") {
            HeaderAction("☎", "تماس صوتی گروهی", onVoice, callsEnabled)
        }
        Box {
            HeaderAction("⋮", "گزینه‌های بیشتر", onMenu)
            menuContent()
        }
    }
}

@Composable
private fun HeaderAction(
    glyph: String,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (enabled) Color(0xFF193A2D) else Color(0xFF1A2923))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            glyph,
            color = if (enabled) Color(0xFFB7F5D9) else Color(0xFF62766B),
            fontWeight = FontWeight.Bold
        )
    }
}
