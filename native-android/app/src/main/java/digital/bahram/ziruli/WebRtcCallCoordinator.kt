package digital.bahram.ziruli

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import org.json.JSONObject
import org.webrtc.IceCandidate as RtcIceCandidate
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates SDP negotiation and ICE exchange over the authenticated Supabase signaling API.
 * The coordinator does not own UI; screens must call close() when the user ends/leaves the call.
 */
class WebRtcCallCoordinator(
    context: Context,
    private val signaling: CallSignalingClient,
    private val userId: String,
    private val conversationId: String,
    private val callType: String,
    private val onRemoteVideo: (VideoTrack) -> Unit = {},
    private val onLocalVideo: (VideoTrack) -> Unit = {},
    private val onState: (String) -> Unit = {}
) {
    private val stopped = AtomicBoolean(false)
    private var callId: String? = null
    private val networkMonitor = CallNetworkMonitor(context) { message ->
        if (!stopped.get()) onState(message)
    }
    private val queuedLocalCandidates = mutableListOf<RtcIceCandidate>()
    private val seenRemoteCandidateIds = mutableSetOf<String>()
    private val engine = WebRtcCallEngine(
        context = context,
        videoEnabled = callType == "video",
        onLocalIceCandidate = { candidate ->
            val id = callId
            if (id == null) synchronized(queuedLocalCandidates) { queuedLocalCandidates.add(candidate) }
            else publishCandidate(id, candidate)
        },
        onRemoteVideoTrack = onRemoteVideo,
        onIceState = { state ->
            when (state) {
                org.webrtc.PeerConnection.IceConnectionState.CONNECTED,
                org.webrtc.PeerConnection.IceConnectionState.COMPLETED -> onState("تماس برقرار شد")
                org.webrtc.PeerConnection.IceConnectionState.DISCONNECTED -> onState("اتصال ناپایدار شد؛ در حال تلاش برای اتصال مجدد…")
                org.webrtc.PeerConnection.IceConnectionState.FAILED -> onState("اتصال تماس ناموفق شد؛ شبکه یا TURN را بررسی کن.")
                org.webrtc.PeerConnection.IceConnectionState.CLOSED -> onState("تماس پایان یافت")
                else -> onState("در حال برقراری اتصال تماس…")
            }
        }
    )

    init {
        require(callType == "audio" || callType == "video")
        engine.localVideoTrack()?.let(onLocalVideo)
    }

    val eglBase get() = engine.eglBase

    fun localVideoTrack(): VideoTrack? = engine.localVideoTrack()
    fun setMicrophoneEnabled(enabled: Boolean) = engine.setMicrophoneEnabled(enabled)
    fun setCameraEnabled(enabled: Boolean) = engine.setCameraEnabled(enabled)

    suspend fun startOutgoing(calleeId: String): String {
        onState("در حال آماده‌سازی تماس…")
        val offer = engine.createOffer()
        val id = withContext(Dispatchers.IO) {
            signaling.startCall(
                conversationId = conversationId,
                callerId = userId,
                calleeId = calleeId,
                type = callType,
                offer = JSONObject().put("type", offer.type.canonicalForm()).put("sdp", offer.description)
            )
        }
        callId = id
        flushQueuedCandidates(id)
        onState("در حال تماس با مخاطب…")
        val deadline = System.currentTimeMillis() + 45_000L
        while (!stopped.get()) {
            if (System.currentTimeMillis() >= deadline) {
                withContext(Dispatchers.IO) { runCatching { signaling.setCallStatus(id, "ended") } }
                throw IllegalStateException("مخاطب به تماس پاسخ نداد.")
            }
            val call = try {
                withContext(Dispatchers.IO) { signaling.getCall(id) }
            } catch (error: Exception) {
                onState("ارتباط با سرور تماس قطع شد؛ در حال تلاش مجدد…")
                delay(1_500)
                continue
            }
            when (call.status) {
                "accepted" -> {
                    val answer = call.answer ?: throw IllegalStateException("پاسخ تماس دریافت نشد.")
                    engine.setRemoteDescription(SessionDescription.Type.ANSWER, answer.getString("sdp"))
                    onState("در حال اتصال رسانه…")
                    exchangeRemoteCandidates(id)
                    return id
                }
                "rejected", "ended", "missed" -> throw IllegalStateException("تماس توسط مخاطب رد یا پایان داده شد.")
            }
            delay(900)
        }
        throw IllegalStateException("تماس لغو شد.")
    }

    suspend fun acceptIncoming(call: CallSignalingClient.Call) {
        require(call.calleeId == userId) { "این تماس برای حساب دیگری است." }
        require(call.status == "ringing") { "این تماس دیگر فعال نیست." }
        callId = call.id
        engine.setRemoteDescription(SessionDescription.Type.OFFER, call.offer.getString("sdp"))
        val answer = engine.createAnswer()
        var acceptError: Exception? = null
        for (attempt in 1..3) {
            try {
                withContext(Dispatchers.IO) {
                    signaling.acceptCall(
                        call.id,
                        JSONObject().put("type", answer.type.canonicalForm()).put("sdp", answer.description)
                    )
                }
                acceptError = null
                break
            } catch (error: Exception) {
                acceptError = error
                if (attempt < 3) delay(900)
            }
        }
        acceptError?.let { throw it }
        flushQueuedCandidates(call.id)
        onState("در حال اتصال رسانه…")
        exchangeRemoteCandidates(call.id)
    }

    private fun flushQueuedCandidates(id: String) {
        val pending = synchronized(queuedLocalCandidates) {
            queuedLocalCandidates.toList().also { queuedLocalCandidates.clear() }
        }
        pending.forEach { publishCandidate(id, it) }
    }

    private fun publishCandidate(id: String, candidate: RtcIceCandidate) {
        thread(name = "ZiruliIceUpload", isDaemon = true) {
            var lastError: Throwable? = null
            repeat(3) { attempt ->
                try {
                    signaling.addIceCandidate(
                        id,
                        userId,
                        JSONObject()
                            .put("sdp_mid", candidate.sdpMid)
                            .put("sdp_mline_index", candidate.sdpMLineIndex)
                            .put("candidate", candidate.sdp)
                    )
                    lastError = null
                    return@thread
                } catch (error: Throwable) {
                    lastError = error
                    if (attempt < 2) Thread.sleep(800)
                }
            }
            lastError?.let { onState("ارسال اطلاعات شبکه تماس ناموفق بود: ${it.message ?: "خطای شبکه"}") }
        }
    }

    private suspend fun exchangeRemoteCandidates(id: String) {
        while (!stopped.get()) {
            val call = try {
                withContext(Dispatchers.IO) { signaling.getCall(id) }
            } catch (error: Exception) {
                onState("ارتباط سیگنال تماس قطع شد؛ در حال بازیابی…")
                delay(1_800)
                continue
            }
            if (call.status in setOf("ended", "rejected", "missed")) break
            val candidates = try {
                withContext(Dispatchers.IO) { signaling.loadIceCandidates(id) }
            } catch (error: Exception) {
                onState("دریافت اطلاعات شبکه تماس ناموفق شد؛ دوباره تلاش می‌کنم…")
                delay(1_800)
                continue
            }
            candidates.filter { it.senderId != userId && seenRemoteCandidateIds.add(it.id) }
                .forEach { item ->
                    val json = item.candidate
                    engine.addRemoteIceCandidate(
                        RtcIceCandidate(
                            json.optString("sdp_mid").takeIf { it.isNotBlank() && it != "null" },
                            json.optInt("sdp_mline_index"),
                            json.getString("candidate")
                        )
                    )
                }
            delay(900)
        }
        onState("تماس پایان یافت")
    }

    fun reject(call: CallSignalingClient.Call) {
        if (call.calleeId == userId && call.status == "ringing") {
            thread(name = "ZiruliCallReject", isDaemon = true) { runCatching { signaling.setCallStatus(call.id, "rejected") } }
        }
        close()
    }

    fun close() {
        if (!stopped.compareAndSet(false, true)) return
        val id = callId
        if (id != null) thread(name = "ZiruliCallEnd", isDaemon = true) { runCatching { signaling.setCallStatus(id, "ended") } }
        networkMonitor.close()
        engine.close()
        onState("تماس پایان یافت")
    }
}
