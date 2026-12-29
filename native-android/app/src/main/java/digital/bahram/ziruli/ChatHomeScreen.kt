package digital.bahram.ziruli
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ChatHomeScreen(userId: String, accessToken: String, onSignOut: () -> Unit) {
    val client = remember(accessToken) { SupabaseMessagingClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, accessToken) }
    var conversations by remember { mutableStateOf<List<ZiruliConversation>>(emptyList()) }
    var messages by remember { mutableStateOf<List<ZiruliMessage>>(emptyList()) }
    var selected by remember { mutableStateOf<ZiruliConversation?>(null) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("در حال دریافت گفتگوها…") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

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
            try { messages = withContext(Dispatchers.IO) { client.loadMessages(conversation.id) }; status = "" }
            catch (e: Exception) { status = e.message ?: "خطا در دریافت پیام‌ها" }
        }
    }
    LaunchedEffect(userId, accessToken) { refreshConversations() }

    Column(Modifier.fillMaxSize().background(Color(0xFF080B0A)).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("ZIRULI", color = Color(0xFF00A878), style = MaterialTheme.typography.titleLarge)
            Button(onClick = onSignOut) { Text("خروج") }
        }
        if (selected == null) {
            Text("گفتگوهای من", color = Color.White, modifier = Modifier.padding(vertical = 12.dp))
            Button(onClick = { refreshConversations() }, enabled = !busy) { Text("به‌روزرسانی") }
            LazyColumn {
                items(conversations) { conversation ->
                    Column(Modifier.fillMaxWidth().clickable { selected = conversation; refreshMessages(conversation) }.padding(vertical = 14.dp)) {
                        Text(conversation.title, color = Color.White)
                        Text(if (conversation.kind == "group") "گروه" else "گفتگو", color = Color.LightGray)
                        Divider(color = Color.DarkGray)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(selected!!.title, color = Color.White)
                Button(onClick = { selected = null; messages = emptyList(); refreshConversations() }) { Text("بازگشت") }
            }
            Button(onClick = { refreshMessages(selected!!) }) { Text("تازه‌سازی پیام‌ها") }
            LazyColumn(Modifier.weight(1f, fill = true)) {
                items(messages) { message ->
                    Text((if (message.senderId == userId) "من: " else "مخاطب: ") + message.body,
                        color = if (message.senderId == userId) Color(0xFF9FE3C8) else Color.White,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f),
                    label = { Text("پیام") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                Button(onClick = {
                    val target = selected ?: return@Button
                    val text = draft.trim()
                    if (text.isNotEmpty()) scope.launch {
                        try {
                            withContext(Dispatchers.IO) { client.sendText(target.id, userId, text) }
                            draft = ""
                            refreshMessages(target)
                        } catch (e: Exception) { status = e.message ?: "ارسال ناموفق بود" }
                    }
                }, enabled = draft.isNotBlank()) { Text("ارسال") }
            }
        }
        if (status.isNotBlank()) Text(status, color = Color(0xFFB9E8D6), modifier = Modifier.padding(top = 8.dp))
    }
}
