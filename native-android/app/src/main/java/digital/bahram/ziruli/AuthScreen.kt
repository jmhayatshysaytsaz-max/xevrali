package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AuthScreen(client: SupabaseAuthClient, onAuthenticated: (SupabaseAuthClient.AuthResult) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    var awaitingOtp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF080B0A)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("ZIRULI", color = Color(0xFF00A878), style = MaterialTheme.typography.headlineLarge)
        Text(
            when {
                awaitingOtp -> "تأیید ایمیل"
                isSignUp -> "ساخت حساب با ایمیل"
                else -> "ورود به زیورالی"
            },
            color = Color.White
        )

        OutlinedTextField(
            value = email, onValueChange = { email = it },
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            label = { Text("ایمیل (می‌توانی Gmail وارد کنی)") },
            singleLine = true,
            enabled = !awaitingOtp,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
        )

        if (awaitingOtp) {
            OutlinedTextField(
                value = otp,
                onValueChange = { otp = it.filter(Char::isDigit).take(6) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = { Text("کد ۶ رقمی ارسال‌شده به ایمیل") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Button(
                onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { client.verifySignupOtp(email, otp) }
                            onAuthenticated(result)
                        } catch (error: Exception) {
                            message = error.message ?: "کد تأیید نشد."
                        } finally { busy = false }
                    }
                },
                enabled = !busy && otp.length == 6,
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp)
            ) { if (busy) CircularProgressIndicator() else Text("تأیید ایمیل و ورود") }

            TextButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { client.resendSignupOtp(email) }
                            message = "کد تازه ارسال شد؛ صندوق ورودی و هرزنامه را بررسی کن."
                        } catch (error: Exception) {
                            message = error.message ?: "ارسال دوباره کد ناموفق بود."
                        } finally { busy = false }
                    }
                }
            ) { Text("ارسال دوباره کد") }

            TextButton(onClick = { awaitingOtp = false; otp = ""; message = "" }) {
                Text("بازگشت")
            }
        } else {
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
                            if (isSignUp) {
                                withContext(Dispatchers.IO) { client.signUp(email, password) }
                                awaitingOtp = true
                                message = "کد تأیید به ایمیلت ارسال شد. کد ۶ رقمی را وارد کن."
                            } else {
                                val result = withContext(Dispatchers.IO) { client.signIn(email, password) }
                                onAuthenticated(result)
                                message = "ورود موفق بود."
                            }
                        } catch (error: Exception) {
                            message = error.message ?: "خطای نامشخص"
                        } finally { busy = false }
                    }
                },
                enabled = !busy && email.contains("@") && password.length >= 6,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp)
            ) {
                if (busy) CircularProgressIndicator() else Text(if (isSignUp) "ثبت‌نام" else "ورود")
            }
            TextButton(onClick = { isSignUp = !isSignUp; message = "" }) {
                Text(if (isSignUp) "قبلاً حساب داری؟ ورود" else "حساب نداری؟ ثبت‌نام")
            }
        }

        if (message.isNotBlank()) {
            Text(message, color = Color(0xFFB9E8D6), modifier = Modifier.padding(top = 12.dp))
        }
        Text("ورود Google OAuth هنوز فعال نشده است.", color = Color.LightGray, modifier = Modifier.padding(top = 18.dp))
    }
}
