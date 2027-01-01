package digital.bahram.xmtpidentitypoc

import android.content.Context
import org.json.JSONObject
import uniffi.xmtp_sdk.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Isolated, synthetic-account XMTP identity-linking flow.
 *
 * Phone A keeps the live SDK SignatureRequest in memory. Phone B signs the exact
 * SDK-generated signature text with its own local key. The relay transports only
 * public challenge metadata and public signature bytes.
 */
internal class PairingCoordinator(
    private val context: Context,
    private val vault: KeystoreVault,
) {
    private var pendingClient: SDKClient? = null
    private var pendingRequest: SignatureRequest? = null
    private var pendingOwnerToken: String? = null
    private var pendingPairingId: String? = null
    private var pendingRequestDigest: String? = null

    suspend fun createNewDeviceIdentityQr(backendUrl: String, backendId: String): String {
        requireHttps(backendUrl, "XMTP backend")
        require(isText(backendId, 3, 128)) { "Invalid backend identifier" }

        val signer = pairingSigner()
        val publicIdentity = signer.identity().identifier
        ensureSecret("pairing-database-key.bin")
        ensureLabel("pairing-storage-label.bin")

        return JSONObject()
            .put("type", "gconnect-xmtp-identity-v1")
            .put("backendId", backendId)
            .put("backendUrl", backendUrl.trimEnd('/'))
            .put("publicIdentity", publicIdentity)
            .toString()
    }

    suspend fun beginPairingFromIdentityQr(
        scannedIdentityQr: String,
        backendUrl: String,
        relayUrl: String,
        backendId: String,
    ): String {
        requireHttps(backendUrl, "XMTP backend")
        requireHttps(relayUrl, "Pairing relay")
        val scanned = JSONObject(scannedIdentityQr)
        require(scanned.optString("type") == "gconnect-xmtp-identity-v1") {
            "This QR is not a new-device XMTP identity QR"
        }
        require(scanned.optString("backendId") == backendId) {
            "The QR belongs to a different XMTP backend"
        }
        require(scanned.optString("backendUrl").trimEnd('/') == backendUrl.trimEnd('/')) {
            "The QR belongs to a different XMTP server URL"
        }

        val newIdentity = scanned.getString("publicIdentity")
        require(ETHEREUM_ADDRESS.matches(newIdentity)) { "Invalid public identity in QR" }

        val ownerSigner = primarySigner()
        val ownerIdentity = ownerSigner.identity()
        val inboxId = vault.read("inbox-id.bin")?.decodeToString()
            ?: error("Create the first test inbox on this phone before linking another identity.")

        val client = SDKClient.build(
            context,
            PublicIdentity(ownerIdentity.identifier, PublicIdentityKind.ETHEREUM),
            clientOptions(backendUrl, "database-key.bin", "storage-label.bin"),
            inboxId,
        )

        try {
            val request = client.unsafeAddAccountSignatureRequest(
                PublicIdentity(newIdentity, PublicIdentityKind.ETHEREUM),
                false,
            )
            val signatureText = request.signatureText()

            // The authorized inbox client creates this request. The joining
            // identity supplies the additional account signature on Phone B.
            // Do not separately sign this request with the current signer:
            // XMTP 8 rejects that as an unknown signer for this association.
            val challenge = JSONObject()
                .put("backendId", backendId)
                .put("inboxId", inboxId)
                .put("newIdentity", newIdentity)
                .put("signatureText", signatureText)

            val response = httpJson(
                method = "POST",
                url = "${relayUrl.trimEnd('/')}/v1/pairings",
                body = challenge,
            )
            val qr = response.getJSONObject("qr")
                .put("type", "gconnect-xmtp-pairing-v1")
                .put("relay", relayUrl.trimEnd('/'))
                .put("backendUrl", backendUrl.trimEnd('/'))

            clearPending()
            pendingClient = client
            pendingRequest = request
            pendingOwnerToken = response.getString("ownerToken")
            pendingPairingId = response.getString("pairingId")
            pendingRequestDigest = response.getString("requestDigest")
            relayUrlForPending = relayUrl.trimEnd('/')
            return qr.toString()
        } catch (error: Throwable) {
            client.end()
            throw error
        }
    }

    suspend fun joinPairingFromQr(pairingQr: String, expectedBackendUrl: String, expectedRelayUrl: String, expectedBackendId: String): String {
        requireHttps(expectedBackendUrl, "XMTP backend")
        val qr = JSONObject(pairingQr)
        require(qr.optString("type") == "gconnect-xmtp-pairing-v1") {
            "This QR is not an XMTP pairing request"
        }

        val relayUrl = qr.getString("relay").trimEnd('/')
        requireHttps(relayUrl, "Pairing relay")
        requireHttps(expectedRelayUrl, "Expected pairing relay")
        require(relayUrl == expectedRelayUrl.trimEnd('/')) {
            "The QR points to a different relay. Check the relay URL you entered before signing."
        }
        val qrBackendId = qr.getString("backendId")
        require(qrBackendId == expectedBackendId) { "Backend identifier mismatch" }
        val qrBackendUrl = qr.optString("backendUrl", expectedBackendUrl).trimEnd('/')
        require(qrBackendUrl == expectedBackendUrl.trimEnd('/')) { "XMTP server URL mismatch" }

        val signer = pairingSigner()
        val identity = signer.identity().identifier
        val expectedNewIdentity = qr.getString("newIdentity")
        require(identity.equals(expectedNewIdentity, ignoreCase = true)) {
            "This QR was created for a different phone identity. Create a fresh identity QR on this phone."
        }

        val pairingId = qr.getString("pairingId")
        val joinToken = qr.getString("joinToken")
        val response = httpJson(
            method = "GET",
            url = "${relayUrl.trimEnd('/')}/v1/pairings/$pairingId",
            bearer = joinToken,
        )
        val challenge = response.getJSONObject("challenge")
        val requestDigest = response.getString("requestDigest")
        require(requestDigest == qr.getString("requestDigest")) {
            "Pairing request digest does not match the QR"
        }
        require(challenge.getString("backendId") == expectedBackendId) { "Challenge backend mismatch" }
        require(challenge.getString("inboxId") == qr.getString("inboxId")) { "Challenge inbox mismatch" }
        require(challenge.getString("newIdentity").equals(identity, ignoreCase = true)) {
            "Challenge is not addressed to this device identity"
        }
        require(response.getLong("expiresAt") > System.currentTimeMillis()) { "Pairing QR has expired." }
        val recomputedDigest = digestChallenge(challenge)
        require(recomputedDigest == requestDigest) { "The relayed signature request was altered." }

        val signature = signer.sign(SigningRequest(challenge.getString("signatureText")))
        require(signature is Signature.Ecdsa) { "This proof of concept supports ECDSA identities only." }

        val submission = JSONObject()
            .put("requestDigest", response.getString("requestDigest"))
            .put("signerIdentity", identity)
            .put("signatureHex", signature.v1.toHex())

        httpJson(
            method = "POST",
            url = "${relayUrl.trimEnd('/')}/v1/pairings/$pairingId/signature",
            body = submission,
            bearer = joinToken,
        )

        vault.write("pairing-linked-inbox-id.bin", challenge.getString("inboxId").encodeToByteArray())
        return "The second phone signed the XMTP request and sent its public signature. On phone A, choose «Finalize pairing». After that, choose «Verify shared inbox» here."
    }

    suspend fun finalizePairingOnExistingPhone(): String {
        val client = pendingClient ?: error("No pairing request is pending on this phone.")
        val request = pendingRequest ?: error("The SDK pairing request is no longer available. Start pairing again.")
        val ownerToken = pendingOwnerToken ?: error("Pairing owner token is missing.")
        val pairingId = pendingPairingId ?: error("Pairing session is missing.")
        val digest = pendingRequestDigest ?: error("Pairing digest is missing.")

        val response = httpJson(
            method = "GET",
            url = "${relayBaseUrl()}/v1/pairings/$pairingId/result",
            bearer = ownerToken,
            acceptPending = true,
        )
        if (response.optString("state") == "waiting_for_second_device") {
            return "Still waiting for the second phone to approve the request."
        }
        require(response.getString("requestDigest") == digest) { "The returned signature belongs to another request." }
        val signatureBytes = response.getString("newMemberSignatureHex").hexToBytes()
        require(signatureBytes.size == 65) { "Invalid ECDSA signature length" }

        request.addSignature(Signature.Ecdsa(signatureBytes))
        client.unsafeApplySignatureRequest(request)
        val inboxId = client.inboxId()
        require(inboxId == vault.read("inbox-id.bin")?.decodeToString()) {
            "The existing phone's inbox ID unexpectedly changed."
        }

        // Consume the relay capability only after XMTP has accepted the account update.
        val relayConsumed = runCatching {
            httpJson(
                method = "POST",
                url = "${relayBaseUrl()}/v1/pairings/$pairingId/consume",
                body = JSONObject().put("requestDigest", digest),
                bearer = ownerToken,
            ).optBoolean("consumed")
        }.getOrDefault(false)

        clearPending()
        val cleanupNote = if (relayConsumed) {
            "The QR relay session was consumed."
        } else {
            "The XMTP link succeeded; the relay session will expire automatically within 2 minutes."
        }
        return "XMTP accepted the identity update. Existing Inbox ID remains $inboxId. $cleanupNote Verify the second phone now."
    }

    suspend fun verifyLinkedInbox(backendUrl: String): String {
        requireHttps(backendUrl, "XMTP backend")
        val signer = pairingSigner()
        val identity = signer.identity()
        val inboxId = vault.read("pairing-linked-inbox-id.bin")?.decodeToString()
            ?: error("Scan the pairing QR and sign the request before verifying the inbox.")

        val client = SDKClient.build(
            context,
            PublicIdentity(identity.identifier, PublicIdentityKind.ETHEREUM),
            clientOptions(backendUrl, "pairing-database-key.bin", "pairing-storage-label.bin"),
            inboxId,
        )
        return try {
            val resolvedInbox = client.inboxId()
            require(resolvedInbox == inboxId) { "The new device did not resolve to the expected inbox." }
            "Verified: this phone now resolves to the same XMTP Inbox ID:\n$resolvedInbox\n\nThe two phones retain separate local signers and local database encryption keys."
        } finally {
            client.end()
        }
    }

    private fun relayBaseUrl(): String = relayUrlForPending
        ?: error("Pairing relay URL missing from pending state.")

    private var relayUrlForPending: String? = null

    private suspend fun pairingSigner(): LocalSigningKey {
        val bytes = vault.read("pairing-signer.bin")
        return if (bytes == null) {
            SDKClient.generateKeys().also { vault.write("pairing-signer.bin", it.toBytes()) }
        } else {
            LocalSigningKey.fromBytes(bytes)
        }
    }

    private suspend fun primarySigner(): LocalSigningKey {
        val bytes = vault.read("signer.bin") ?: error("First phone has no XMTP signer yet.")
        return LocalSigningKey.fromBytes(bytes)
    }

    private fun ensureSecret(name: String) {
        if (vault.read(name) == null) vault.write(name, vault.randomSecret32())
    }

    private fun ensureLabel(name: String) {
        if (vault.read(name) == null) {
            vault.write(name, ("poc-" + java.util.UUID.randomUUID()).encodeToByteArray())
        }
    }

    private fun clientOptions(backendUrl: String, keyFile: String, labelFile: String): ClientOptions {
        ensureSecret(keyFile)
        ensureLabel(labelFile)
        return ClientOptions(
            backend = BackendSource.Options(BackendOptions(url = backendUrl.trimEnd('/'))),
            storage = StorageOptions(
                location = StorageLocation.Default,
                label = vault.read(labelFile)!!.decodeToString(),
                encryptionKey = vault.read(keyFile)!!,
            ),
        )
    }

    private suspend fun clearPending() {
        pendingClient?.end()
        pendingClient = null
        pendingRequest = null
        pendingOwnerToken = null
        pendingPairingId = null
        pendingRequestDigest = null
        relayUrlForPending = null
    }

    private fun httpJson(
        method: String,
        url: String,
        body: JSONObject? = null,
        bearer: String? = null,
        acceptPending: Boolean = false,
    ): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
            val status = connection.responseCode
            if (acceptPending && status == 202) {
                return JSONObject().put("state", "waiting_for_second_device")
            }
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val reason = runCatching { JSONObject(responseText).optString("error") }.getOrDefault("request_failed")
                error("Pairing relay returned HTTP $status ($reason)")
            }
            return JSONObject(responseText)
        } finally {
            connection.disconnect()
        }
    }

    private fun requireHttps(url: String, label: String) {
        require(url.startsWith("https://", ignoreCase = true) && URL(url).host.isNotBlank()) {
            "$label must use a valid HTTPS URL"
        }
    }

    private fun isText(value: String, min: Int, max: Int): Boolean =
        value.length in min..max && value.none { it.code < 0x20 }

    private fun digestChallenge(challenge: JSONObject): String {
        val fields = org.json.JSONArray()
            .put(challenge.getString("backendId"))
            .put(challenge.getString("inboxId"))
            .put(challenge.getString("newIdentity").lowercase())
            .put(challenge.getString("signatureText"))
        return MessageDigest.getInstance("SHA-256")
            .digest(fields.toString().encodeToByteArray())
            .toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0 && matches(Regex("[0-9a-fA-F]+"))) { "Invalid hex data" }
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    companion object {
        const val DEFAULT_BACKEND_ID = "com.bahramdigital.gconnect.xmtp-poc"
        private val ETHEREUM_ADDRESS = Regex("^0x[0-9a-fA-F]{40}$")
    }
}
