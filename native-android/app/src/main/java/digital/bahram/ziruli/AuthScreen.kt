package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Suppress("UNUSED_PARAMETER")
@Composable
fun AuthScreen(
    client: SupabaseAuthClient,
    externalMessage: String = "",
    onGoogleSignIn: () -> Unit,
    onAuthenticated: (SupabaseAuthClient.AuthResult) -> Unit
) {
    var openingGoogle by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize()
            .background(Color(0xFFFFFFFF))
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Z", color = Color(0xFF25D366), style = MaterialTheme.typography.displayLarge)
        Text("GConnect Messenger", color = Color(0xFF111B21), style = MaterialTheme.typography.headlineSmall)
        Text(
            "ورود امن با حساب Google",
            color = Color(0xFF667781),
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            "برای ساخت حساب یا ورود، حساب Google خودت را تأیید کن. شماره تلفن لازم نیست.",
            color = Color(0xFF667781),
            modifier = Modifier.padding(top = 18.dp)
        )
        Button(
            onClick = {
                openingGoogle = true
                onGoogleSignIn()
            },
            enabled = !openingGoogle,
            modifier = Modifier.fillMaxWidth().padding(top = 28.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (openingGoogle) CircularProgressIndicator()
            else Text("ادامه با Google")
        }
        if (externalMessage.isNotBlank()) {
            Text(
                externalMessage,
                color = Color(0xFFB3261E),
                modifier = Modifier.padding(top = 16.dp)
            )
            OutlinedButton(
                onClick = { openingGoogle = false },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) { Text("تلاش دوباره") }
        }
        Text(
            "با ادامه‌دادن، حساب Google برای تأیید هویت استفاده می‌شود؛ نشانی Gmail در جست‌وجوی عمومی نمایش داده نمی‌شود.",
            color = Color(0xFF667781),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 24.dp)
        )
        Text(
            "BAHRAM DIGITAL",
            color = Color(0xFF128C7E),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 36.dp)
        )
    }
}

@Composable
fun PasswordResetScreen(client: SupabaseAuthClient, accessToken: String, onComplete: () -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(Color(0xFFFFFFFF)).imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("تعیین رمز جدید", color = Color(0xFF25D366), style = MaterialTheme.typography.headlineSmall)
        androidx.compose.material3.OutlinedTextField(value = password, onValueChange = { password = it }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), label = { Text("رمز جدید") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        androidx.compose.material3.OutlinedTextField(value = confirm, onValueChange = { confirm = it }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("تکرار رمز جدید") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        androidx.compose.material3.Button(enabled = !busy && isZiruliPasswordStrong(password) && password == confirm, onClick = { busy = true; scope.launch { try { withContext(kotlinx.coroutines.Dispatchers.IO) { client.updatePassword(accessToken, password) }; onComplete() } catch (error: Exception) { message = error.message ?: "تغییر رمز ناموفق بود." } finally { busy = false } } }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) { Text(if (busy) "در حال ذخیره…" else "ذخیره رمز جدید") }
        androidx.compose.material3.TextButton(onClick = onCancel, enabled = !busy) { Text("بازگشت") }
        if (message.isNotBlank()) Text(message, color = Color(0xFFB3261E))
    }
}
