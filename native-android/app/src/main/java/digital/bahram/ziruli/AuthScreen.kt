package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AuthScreen(
    client: SupabaseAuthClient,
    externalMessage: String = "",
    onGoogleSignIn: () -> Unit,
    onAuthenticated: (SupabaseAuthClient.AuthResult) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF080B0A)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("ZIRULI", color = Color(0xFF00A878), style = MaterialTheme.typography.headlineLarge)
        Text(if (isSignUp) "ساخت حساب زیورالی" else "ورود به زیورالی", color = Color.White)

        OutlinedButton(
            onClick = onGoogleSignIn,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("ادامه با Google")
        }
        Text("یا ورود با ایمیل", color = Color(0xFFB9C9C2), modifier = Modifier.padding(top = 14.dp))

        OutlinedTextField(
            value = email, onValueChange = { email = it.trim() },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = { Text("ایمیل یا Gmail") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = { Text("رمز عبور") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )
        Button(
            onClick = {
                message = ""
                busy = true
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            if (isSignUp) client.signUp(email, password) else client.signIn(email, password)
                        }
                        // Release the composable's busy state before navigating away.
                        // onAuthenticated switches to ChatHomeScreen and removes this screen.
                        busy = false
                        onAuthenticated(result)
                    } catch (cancelled: CancellationException) {
                        // Navigation removes this composable and cancels its scope.
                        // Never turn that normal cancellation into a visible login error.
                        throw cancelled
                    } catch (error: Exception) {
                        message = error.message ?: "درخواست ناموفق بود."
                        busy = false
                    }
                }
            },
            enabled = !busy && email.contains("@") && password.length >= 6,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        ) {
            if (busy) CircularProgressIndicator() else Text(if (isSignUp) "ثبت‌نام و ورود" else "ورود با ایمیل")
        }
        TextButton(onClick = { isSignUp = !isSignUp; message = "" }, enabled = !busy) {
            Text(if (isSignUp) "قبلاً حساب داری؟ ورود" else "حساب نداری؟ ثبت‌نام")
        }
        val visibleMessage = message.ifBlank { externalMessage }
        if (visibleMessage.isNotBlank()) {
            Text(visibleMessage, color = Color(0xFFB9E8D6), modifier = Modifier.padding(top = 12.dp))
        }
    }
}
