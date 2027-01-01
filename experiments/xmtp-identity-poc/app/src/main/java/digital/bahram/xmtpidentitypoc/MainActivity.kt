package digital.bahram.xmtpidentitypoc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.xmtp_sdk.BackendOptions
import uniffi.xmtp_sdk.BackendSource
import uniffi.xmtp_sdk.ClientOptions
import uniffi.xmtp_sdk.LocalSigningKey
import uniffi.xmtp_sdk.PublicIdentity
import uniffi.xmtp_sdk.PublicIdentityKind
import uniffi.xmtp_sdk.SDKClient
import uniffi.xmtp_sdk.StorageLocation
import uniffi.xmtp_sdk.StorageOptions

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vault = KeystoreVault(applicationContext)
        val prefs = getSharedPreferences("xmtp_identity_poc", MODE_PRIVATE)

        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var backendUrl by remember { mutableStateOf(prefs.getString("backend_url", "") ?: "") }
                    var result by remember { mutableStateOf("Only synthetic test identities. No production GConnect account is used.") }
                    var busy by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()

                    Column(
                        modifier = Modifier.fillMaxSize().padding(20.dp),
                        verticalArrangement = Arrangement.Top,
                    ) {
                        Text("XMTP identity PoC", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(8.dp))
                        Text("Stage 1: create or reopen one local test identity.")
                        Spacer(Modifier.height(16.dp))
                        OutlinedTextField(
                            value = backendUrl,
                            onValueChange = { backendUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Self-hosted XMTP backend URL") },
                            singleLine = true,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            enabled = !busy && backendUrl.startsWith("https://"),
                            onClick = {
                                busy = true
                                result = "Connecting…"
                                prefs.edit().putString("backend_url", backendUrl.trim()).apply()
                                scope.launch {
                                    try {
                                        val details = withContext(Dispatchers.IO) {
                                            openOrCreate(vault, backendUrl.trim())
                                        }
                                        result = details
                                    } catch (error: Throwable) {
                                        result = "Connection failed: ${error.javaClass.simpleName}. Check the backend URL and server availability."
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) {
                            Text(if (busy) "Please wait…" else "Create / open test inbox")
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(result, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(18.dp))
                        Text(
                            "This first stage does not implement QR pairing or Supabase account binding. " +
                                "Those require a dedicated authenticated relay and will be added only after the backend is available.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    private suspend fun openOrCreate(vault: KeystoreVault, backendUrl: String): String {
        require(backendUrl.startsWith("https://")) { "Use an HTTPS self-hosted backend URL" }

        val savedSignerBytes = vault.read("signer.bin")
        val databaseKey = vault.read("database-key.bin") ?: vault.randomSecret32().also {
            vault.write("database-key.bin", it)
        }
        val label = vault.read("storage-label.bin")?.decodeToString()
            ?: ("device-" + java.util.UUID.randomUUID().toString()).also {
                vault.write("storage-label.bin", it.encodeToByteArray())
            }

        val signer = if (savedSignerBytes == null) {
            SDKClient.generateKeys().also { vault.write("signer.bin", it.toBytes()) }
        } else {
            LocalSigningKey.fromBytes(savedSignerBytes)
        }

        val options = ClientOptions(
            backend = BackendSource.Options(BackendOptions(url = backendUrl)),
            storage = StorageOptions(
                location = StorageLocation.Default,
                label = label,
                encryptionKey = databaseKey,
            ),
        )

        val existingInbox = vault.read("inbox-id.bin")?.decodeToString()
        val client = if (existingInbox == null) {
            SDKClient.create(this, signer, options)
        } else {
            val identity = vault.read("identity.bin")?.decodeToString()
                ?: error("Local identity metadata is missing; refusing to create a replacement inbox.")
            SDKClient.build(
                this,
                PublicIdentity(identity, PublicIdentityKind.ETHEREUM),
                options,
                existingInbox,
            )
        }

        return try {
            val inboxId = client.inboxId()
            val identity = client.identity().identifier
            vault.write("inbox-id.bin", inboxId.encodeToByteArray())
            vault.write("identity.bin", identity.encodeToByteArray())
            "Connected successfully.\n\nInbox ID:\n$inboxId\n\nPublic identity:\n$identity\n\nStorage label:\n$label\n\nPrivate signer and database key remain encrypted in this phone's Android Keystore-backed vault."
        } finally {
            client.end()
        }
    }
}
