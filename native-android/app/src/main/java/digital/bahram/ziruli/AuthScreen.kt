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
    var confirmPassword by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFFFFFFFF)).imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("GConnect", color = Color(0xFF25D366), style = MaterialTheme.typography.headlineLarge)
        Text(if (isSignUp) "ساخت حساب زیورالی" else "ورود به زیورالی", color = Color(0xFF111B21))

        OutlinedButton(
            onClick = onGoogleSignIn,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("ادامه با Google")
        }
        Text("یا ورود با ایمیل", color = Color(0xFF667781), modifier = Modifier.padding(top = 14.dp))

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
        if (isSignUp) {
            OutlinedTextField(
                value = confirmPassword, onValueChange = { confirmPassword = it },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = { Text("تکرار رمز عبور") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation()
            )
        }
        Button(
            onClick = {
                message = ""
                if (isSignUp && !isZiruliPasswordStrong(password)) {
                    message = "رمز باید حداقل ۸ نویسه و شامل دست‌کم یک حرف و یک عدد باشد."
                    return@Button
                }
                if (isSignUp && password != confirmPassword) {
                    message = "رمز عبور و تکرار آن یکسان نیستند."
                    return@Button
                }
                busy = true
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            if (isSignUp) client.signUp(email.trim(), password) else client.signIn(email.trim(), password)
                        }
                        onAuthenticated(result)
                    } catch (error: Exception) {
                        message = error.message ?: "درخواست ناموفق بود."
                    } finally { busy = false }
                }
            },
            enabled = !busy && email.trim().contains("@") && (if (isSignUp) isZiruliPasswordStrong(password) else password.length >= 6) && (!isSignUp || confirmPassword.isNotBlank()),
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        ) {
            if (busy) CircularProgressIndicator() else Text(if (isSignUp) "ثبت‌نام و ورود" else "ورود با ایمیل")
        }
        if (!isSignUp) TextButton(enabled = !busy && email.contains("@"), onClick = { busy = true; message = ""; scope.launch { try { withContext(Dispatchers.IO) { client.sendPasswordRecovery(email) }; message = "اگر این ایمیل در زیورالی ثبت شده باشد، پیوند بازیابی برایش ارسال می‌شود." } catch (error: Exception) { message = error.message ?: "ارسال پیوند بازیابی ناموفق بود." } finally { busy = false } } }) { Text("فراموشی رمز عبور") }
        TextButton(onClick = { isSignUp = !isSignUp; confirmPassword = ""; message = "" }, enabled = !busy) {
            Text(if (isSignUp) "قبلاً حساب داری؟ ورود" else "حساب نداری؟ ثبت‌نام")
        }
        val visibleMessage = message.ifBlank { externalMessage }
        if (visibleMessage.isNotBlank()) {
            Text(visibleMessage, color = Color(0xFF128C7E), modifier = Modifier.padding(top = 12.dp))
        }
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
        OutlinedTextField(value = password, onValueChange = { password = it }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), label = { Text("رمز جدید") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        OutlinedTextField(value = confirm, onValueChange = { confirm = it }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("تکرار رمز جدید") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Button(enabled = !busy && isZiruliPasswordStrong(password) && password == confirm, onClick = { busy = true; scope.launch { try { withContext(Dispatchers.IO) { client.updatePassword(accessToken, password) }; onComplete() } catch (error: Exception) { message = error.message ?: "تغییر رمز ناموفق بود." } finally { busy = false } } }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) { Text(if (busy) "در حال ذخیره…" else "ذخیره رمز جدید") }
        TextButton(onClick = onCancel, enabled = !busy) { Text("بازگشت") }
        if (message.isNotBlank()) Text(message, color = Color(0xFF128C7E))
    }
}