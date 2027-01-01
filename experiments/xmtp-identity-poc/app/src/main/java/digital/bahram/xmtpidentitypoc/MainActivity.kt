package digital.bahram.xmtpidentitypoc

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
        val pairing = PairingCoordinator(applicationContext, vault)
        val prefs = getSharedPreferences("xmtp_identity_poc", MODE_PRIVATE)

        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var backendUrl by remember { mutableStateOf(prefs.getString("backend_url", "") ?: "") }
                    var relayUrl by remember { mutableStateOf(prefs.getString("relay_url", "") ?: "") }
                    var result by remember {
                        mutableStateOf(
                            "Synthetic XMTP identities only. This experiment is separate from the GConnect production app."
                        )
                    }
                    var qrText by remember { mutableStateOf<String?>(null) }
                    var busy by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    val qrBitmap = remember(qrText) { qrText?.let { createQrBitmap(it) } }

                    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { scanResult ->
                        val scanned = scanResult.contents
                        if (!scanned.isNullOrBlank()) {
                            busy = true
                            result = "Reading QR and validating the pairing request…"
                            scope.launch {
                                try {
                                    val actionResult = withContext(Dispatchers.IO) {
                                        val type = JSONObject(scanned).optString("type")
                                        when (type) {
                                            "gconnect-xmtp-identity-v1" -> {
                                                pairing.beginPairingFromIdentityQr(
                                                    scannedIdentityQr = scanned,
                                                    backendUrl = backendUrl.trim(),
                                                    relayUrl = relayUrl.trim(),
                                                    backendId = PairingCoordinator.DEFAULT_BACKEND_ID,
                                                )
                                            }
                                            "gconnect-xmtp-pairing-v1" -> {
                                                pairing.joinPairingFromQr(
                                                    pairingQr = scanned,
                                                    expectedBackendUrl = backendUrl.trim(),
                                                    expectedRelayUrl = relayUrl.trim(),
                                                    expectedBackendId = PairingCoordinator.DEFAULT_BACKEND_ID,
                                                )
                                            }
                                            else -> error("Unsupported QR code for this XMTP experiment.")
                                        }
                                    }
                                    if (actionResult.trimStart().startsWith("{")) {
                                        qrText = actionResult
                                        result = "Pairing QR created on this phone. Show it to the other phone and scan it there."
                                    } else {
                                        qrText = null
                                        result = actionResult
                                    }
                                } catch (error: Throwable) {
                                    result = "Pairing failed: ${error.message ?: error.javaClass.simpleName}"
                                } finally {
                                    busy = false
                                }
                            }
                        } else {
                            result = "QR scan was cancelled."
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.Top,
                    ) {
                        Text("XMTP identity PoC", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(8.dp))
                        Text("Two-phone identity-linking experiment — no production GConnect account or data.")
                        Spacer(Modifier.height(18.dp))

                        OutlinedTextField(
                            value = backendUrl,
                            onValueChange = { backendUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Self-hosted XMTP backend HTTPS URL") },
                            singleLine = true,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = relayUrl,
                            onValueChange = { relayUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Pairing relay HTTPS URL") },
                            singleLine = true,
                        )
                        Spacer(Modifier.height(14.dp))

                        Button(
                            enabled = !busy && backendUrl.startsWith("https://"),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                busy = true
                                result = "Connecting to the dedicated XMTP test backend…"
                                prefs.edit().putString("backend_url", backendUrl.trim()).apply()
                                scope.launch {
                                    try {
                                        result = withContext(Dispatchers.IO) {
                                            openOrCreate(vault, backendUrl.trim())
                                        }
                                        qrText = null
                                    } catch (error: Throwable) {
                                        result = "Connection failed: ${error.message ?: error.javaClass.simpleName}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) {
                            Text("1. Create / open first test inbox (Phone A)")
                        }

                        Spacer(Modifier.height(8.dp))
                        Button(
                            enabled = !busy && backendUrl.startsWith("https://"),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                busy = true
                                prefs.edit().putString("backend_url", backendUrl.trim()).apply()
                                scope.launch {
                                    try {
                                        qrText = withContext(Dispatchers.IO) {
                                            pairing.createNewDeviceIdentityQr(
                                                backendUrl = backendUrl.trim(),
                                                backendId = PairingCoordinator.DEFAULT_BACKEND_ID,
                                            )
                                        }
                                        result = "New-device identity QR is ready. Show it to Phone A so Phone A can create the XMTP signature request."
                                    } catch (error: Throwable) {
                                        result = "Could not prepare identity QR: ${error.message ?: error.javaClass.simpleName}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) {
                            Text("2. Prepare this phone as a new device (Phone B)")
                        }

                        Spacer(Modifier.height(8.dp))
                        Button(
                            enabled = !busy && backendUrl.startsWith("https://") && relayUrl.startsWith("https://"),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                prefs.edit()
                                    .putString("backend_url", backendUrl.trim())
                                    .putString("relay_url", relayUrl.trim())
                                    .apply()
                                scanLauncher.launch(
                                    ScanOptions()
                                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                        .setPrompt("Scan the other phone's XMTP QR code")
                                        .setBeepEnabled(false)
                                        .setOrientationLocked(false)
                                )
                            },
                        ) {
                            Text("3. Scan QR from the other phone")
                        }

                        Spacer(Modifier.height(8.dp))
                        Button(
                            enabled = !busy && relayUrl.startsWith("https://"),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                busy = true
                                prefs.edit().putString("relay_url", relayUrl.trim()).apply()
                                scope.launch {
                                    try {
                                        result = withContext(Dispatchers.IO) {
                                            pairing.finalizePairingOnExistingPhone()
                                        }
                                    } catch (error: Throwable) {
                                        result = "Finalizing pairing failed: ${error.message ?: error.javaClass.simpleName}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) {
                            Text("4. Finalize pairing on Phone A")
                        }

                        Spacer(Modifier.height(8.dp))
                        Button(
                            enabled = !busy && backendUrl.startsWith("https://"),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        result = withContext(Dispatchers.IO) {
                                            pairing.verifyLinkedInbox(backendUrl.trim())
                                        }
                                    } catch (error: Throwable) {
                                        result = "Inbox verification failed: ${error.message ?: error.javaClass.simpleName}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) {
                            Text("5. Verify the shared Inbox on Phone B")
                        }

                        if (busy) {
                            Spacer(Modifier.height(12.dp))
                            Text("Working…")
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(result, style = MaterialTheme.typography.bodyMedium)
                        if (qrBitmap != null) {
                            Spacer(Modifier.height(14.dp))
                            Text("Scan this QR with the other phone:")
                            Spacer(Modifier.height(8.dp))
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "XMTP pairing QR code",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Important: both phones keep separate private keys. QR contains only public identity / a short-lived one-time pairing capability. A pairing request expires after 2 minutes. Keep both apps open until Phone A finalizes it. This relay is still a test-only service and does not use Supabase account authentication.",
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

    private fun createQrBitmap(contents: String): Bitmap {
        val matrix = MultiFormatWriter().encode(contents, BarcodeFormat.QR_CODE, 900, 900)
        val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        for (x in 0 until matrix.width) {
            for (y in 0 until matrix.height) {
                bitmap.setPixel(x, y, if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE)
            }
        }
        return bitmap
    }
}
