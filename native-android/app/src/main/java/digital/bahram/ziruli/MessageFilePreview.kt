package digital.bahram.ziruli

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun MessageFilePreview(
    fileName: String,
    mimeType: String?,
    sizeBytes: Long?,
    onDownload: () -> Unit
) {
    val extension = fileName.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.uppercase() ?: "FILE"
    val label = when {
        mimeType == "application/pdf" -> "سند PDF"
        mimeType?.startsWith("text/") == true -> "سند متنی"
        mimeType?.contains("word") == true -> "سند Word"
        mimeType?.contains("spreadsheet") == true || mimeType?.contains("excel") == true -> "صفحه‌گسترده"
        mimeType?.contains("presentation") == true || mimeType?.contains("powerpoint") == true -> "ارائه"
        else -> "فایل پیوست"
    }
    Surface(Modifier.fillMaxWidth(), color = Color(0xFF0D3025), shape = RoundedCornerShape(15.dp)) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(color = Color(0xFF174735), shape = RoundedCornerShape(10.dp)) {
                Text(extension, color = Color(0xFF9FE3C8), modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(fileName, color = Color.White, maxLines = 2)
                Text(label + " · " + formatMessageFileSize(sizeBytes), color = Color(0xFF9FE3C8))
            }
            Button(onClick = onDownload, shape = RoundedCornerShape(50.dp)) { Text("دانلود") }
        }
    }
}
