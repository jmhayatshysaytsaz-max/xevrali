package digital.bahram.ziruli

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.IceCandidate as RtcIceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Coordinates a four-person WebRTC mesh over authenticated Supabase signaling.
 * The lexicographically smaller user id creates each pair's offer, preventing glare.
 */
class ZiruliGroupCallCoordinator(
    context: Context,
    private val signaling: CallSignalingClient,
    private val callId: String,
    private val userId: String,
    private val onParticipants: (List<CallSignalingClient.GroupCallParticipant>) -> Unit = {},
    private val onPeerState: (String, String) -> Unit = { _, _ -> },
    private val onState: (String) -> Unit = {}
) {
    private val stopped = AtomicBoolean(false)
    private val engine = ZiruliGroupCallEngine(
        context = context,
        onLocalIceCandidate = ::publishLocalIceCandidate,
        onPeerState = ::handlePeerState
    )
    private val linkByPeer = ConcurrentHashMap<String, CallSignalingClient.GroupCallLink>()
    private val localIceQueue = ConcurrentHashMap<String, MutableList<RtcIceCandidate>>()
    private val pendingRemoteIce = ConcurrentHashMap<String, MutableList<RtcIceCandidate>>()
    private val seenIceIds = ConcurrentHashMap.newKeySet<String>()
    private val initiatedPeers = ConcurrentHashMap.newKeySet<String>()
    private val handledOffers = ConcurrentHashMap.newKeySet<String>()
    private val appliedAnswers = ConcurrentHashMap.newKeySet<String>()
    private val remoteDescriptionReady = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    var microphoneMuted: Boolean = false
        private set

    @Volatile
    var speakerEnabled: Boolean = true
        private set

    fun setMicrophoneMuted(muted: Boolean) {
        microphoneMuted = muted
        engine.setMicrophoneEnabled(!muted)
    }

    fun setSpeakerEnabled(enabled: Boolean) {
        speakerEnabled = enabled
        engine.setSpeakerEnabled(enabled)
    }

    suspend fun run() {
        onState("در حال ورود به تماس گروهی…")
        var lastHeartbeatAt = 0L
        try {
            while (!stopped.get()) {
                try {
                    val call = withContext(Dispatchers.IO) { signaling.loadGroupCall(callId) }
                    if (call.status != "active") {
                        onState("تماس گروهی پایان یافت.")
                        break
                    }

                    val participants = withContext(Dispatchers.IO) {
                        signaling.loadGroupCallParticipants(callId)
                    }
                    if (participants.none { it.userId == userId && it.state == "joined" }) {
                        throw IllegalStateException("عضویت تو در تماس گروهی دیگر فعال نیست.")
                    }
                    onParticipants(participants)
                    val activePeerIds = participants
                        .filter { it.userId != userId && it.state == "joined" }
                        .map { it.userId }
                        .toSet()

                    engine.peerIds().filterNot { it in activePeerIds }.forEach { departedId ->
                        val departedLink = linkByPeer.remove(departedId)
                        if (departedLink != null) {
                            withContext(Dispatchers.IO) {
                                runCatching { signaling.closeGroupCallLink(departedLink.id) }
                            }
                        }
                        engine.closePeer(departedId)
                        remoteDescriptionReady.remove(departedId)
                        pendingRemoteIce.remove(departedId)
                        initiatedPeers.remove(departedId)
                        onPeerState(departedId, "از تماس خارج شد")
                    }

                    var links = withContext(Dispatchers.IO) {
                        signaling.loadGroupCallLinks(callId)
                    }

                    // Every pair has exactly one offerer: the lexicographically smaller UUID.
                    for (remoteId in activePeerIds.filter { userId < it }) {
                        val existing = links
                            .filter { it.callerId == userId && it.calleeId == remoteId }
                            .maxByOrNull { it.negotiationRound }
                        if ((existing == null || existing.status == "closed") &&
                            !initiatedPeers.contains(remoteId)
                        ) {
                            engine.ensurePeer(remoteId)
                            val offer = engine.createOffer(remoteId)
                            val offerJson = JSONObject()
                                .put("type", offer.type.canonicalForm())
                                .put("sdp", offer.description)
                            val nextRound = (existing?.negotiationRound ?: 0) + 1
                            val created = withContext(Dispatchers.IO) {
                                signaling.createGroupCallLink(
                                    callId, userId, remoteId, nextRound, offerJson
                                )
                            }
                            initiatedPeers.add(remoteId)
                            linkByPeer[remoteId] = created
                            links = links + created
                            flushLocalIce(remoteId, created.id)
                            onPeerState(remoteId, "در حال برقراری اتصال…")
                        } else if (existing != null && existing.status != "closed") {
                            linkByPeer[remoteId] = existing
                            initiatedPeers.add(remoteId)
                        }
                    }

                    for (link in links) {
                        if (link.status == "closed") continue
                        val remoteId = when (userId) {
                            link.callerId -> link.calleeId
                            link.calleeId -> link.callerId
                            else -> continue
                        }
                        if (remoteId !in activePeerIds) continue
                        engine.ensurePeer(remoteId)
                        linkByPeer[remoteId] = link

                        if (link.calleeId == userId &&
                            link.status == "pending" &&
                            link.id !in handledOffers
                        ) {
                            val offerSdp = link.offer.optString("sdp")
                            check(offerSdp.isNotBlank()) { "اطلاعات تماس دریافتی خالی است." }
                            engine.setRemoteDescription(
                                remoteId,
                                SessionDescription.Type.OFFER,
                                offerSdp
                            )
                            remoteDescriptionReady.add(remoteId)
                            flushPendingRemoteIce(remoteId)
                            val answer = engine.createAnswer(remoteId)
                            val answerJson = JSONObject()
                                .put("type", answer.type.canonicalForm())
                                .put("sdp", answer.description)
                            withContext(Dispatchers.IO) {
                                signaling.acceptGroupCallLink(link.id, answerJson)
                            }
                            handledOffers.add(link.id)
                            onPeerState(remoteId, "پاسخ تماس ارسال شد؛ در حال اتصال…")
                        }

                        if (link.callerId == userId &&
                            link.answer != null &&
                            link.id !in appliedAnswers
                        ) {
                            val answerSdp = link.answer.optString("sdp")
                            check(answerSdp.isNotBlank()) { "پاسخ تماس گروهی خالی است." }
                            engine.setRemoteDescription(
                                remoteId,
                                SessionDescription.Type.ANSWER,
                                answerSdp
                            )
                            remoteDescriptionReady.add(remoteId)
                            flushPendingRemoteIce(remoteId)
                            appliedAnswers.add(link.id)
                        }

                        val candidates = withContext(Dispatchers.IO) {
                            signaling.loadGroupCallIceCandidates(link.id)
                        }
                        for (item in candidates) {
                            if (item.senderId == userId || !seenIceIds.add(item.id)) continue
                            val json = item.candidate
                            val mid = json.optString("sdp_mid").takeIf {
                                it.isNotBlank() && it != "null"
                            }
                            val remoteCandidate = RtcIceCandidate(
                                mid,
                                json.optInt("sdp_mline_index"),
                                json.optString("candidate")
                            )
                            if (remoteDescriptionReady.contains(remoteId)) {
                                engine.addRemoteIceCandidate(remoteId, remoteCandidate)
                            } else {
                                pendingRemoteIce.computeIfAbsent(remoteId) {
                                    java.util.Collections.synchronizedList(mutableListOf())
                                }.add(remoteCandidate)
                            }
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastHeartbeatAt >= 5_000L) {
                        withContext(Dispatchers.IO) {
                            signaling.heartbeatGroupCall(callId, microphoneMuted)
                        }
                        lastHeartbeatAt = now
                    }

                    val connected = engine.peerIds().size
                    onState(
                        when {
                            connected == 0 -> "در انتظار پیوستن اعضای گروه…"
                            else -> "تماس گروهی فعال است · $connected اتصال همتا"
                        }
                    )
                } catch (error: Exception) {
                    if (!stopped.get()) {
                        onState("ارتباط تماس گروهی ناپایدار است؛ در حال تلاش دوباره…")
                    }
                }
                if (!stopped.get()) delay(1_200L)
            }
        } finally {
            if (stopped.compareAndSet(false, true)) {
                withContext(Dispatchers.IO) {
                    runCatching { signaling.leaveGroupCall(callId) }
                }
            }
            engine.close()
        }
    }

    suspend fun leave() {
        if (!stopped.compareAndSet(false, true)) return
        try {
            withContext(Dispatchers.IO) { signaling.leaveGroupCall(callId) }
        } finally {
            engine.close()
        }
    }

    suspend fun endForEveryone() {
        if (!stopped.compareAndSet(false, true)) return
        try {
            withContext(Dispatchers.IO) { signaling.endGroupCall(callId) }
        } finally {
            engine.close()
        }
    }

    fun closeLocal() {
        if (stopped.compareAndSet(false, true)) {
            thread(name = "ZiruliGroupCallLeaveOnDispose", isDaemon = true) {
                runCatching { signaling.leaveGroupCall(callId) }
            }
            engine.close()
        }
    }

    private fun publishLocalIceCandidate(remoteId: String, candidate: RtcIceCandidate) {
        val link = linkByPeer[remoteId]
        if (link == null) {
            localIceQueue.computeIfAbsent(remoteId) {
                java.util.Collections.synchronizedList(mutableListOf())
            }.add(candidate)
            return
        }
        sendIceCandidate(link.id, candidate)
    }

    private fun flushLocalIce(remoteId: String, linkId: String) {
        val pending = localIceQueue.remove(remoteId)?.toList().orEmpty()
        pending.forEach { sendIceCandidate(linkId, it) }
    }

    private fun sendIceCandidate(linkId: String, candidate: RtcIceCandidate) {
        thread(name = "ZiruliGroupIceUpload", isDaemon = true) {
            var lastError: Throwable? = null
            repeat(3) { attempt ->
                try {
                    signaling.addGroupCallIceCandidate(linkId, userId, candidate)
                    lastError = null
                    return@thread
                } catch (error: Throwable) {
                    lastError = error
                    if (attempt < 2) Thread.sleep(600L)
                }
            }
            lastError?.let { onState("ارسال اطلاعات شبکه تماس گروهی ناموفق بود.") }
        }
    }

    private fun flushPendingRemoteIce(remoteId: String) {
        val pending = pendingRemoteIce.remove(remoteId)?.toList().orEmpty()
        pending.forEach { candidate ->
            runCatching { engine.addRemoteIceCandidate(remoteId, candidate) }
        }
    }

    private fun handlePeerState(remoteId: String, state: PeerConnection.IceConnectionState?) {
        val label = when (state) {
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED -> "متصل"
            PeerConnection.IceConnectionState.DISCONNECTED -> "اتصال ناپایدار"
            PeerConnection.IceConnectionState.FAILED -> "اتصال ناموفق"
            PeerConnection.IceConnectionState.CLOSED -> "اتصال بسته شد"
            else -> "در حال اتصال"
        }
        onPeerState(remoteId, label)
        if (state == PeerConnection.IceConnectionState.FAILED) {
            thread(name = "ZiruliGroupPeerRecovery", isDaemon = true) {
                val oldLink = linkByPeer.remove(remoteId)
                if (oldLink != null) {
                    runCatching { signaling.closeGroupCallLink(oldLink.id) }
                }
                engine.closePeer(remoteId)
                initiatedPeers.remove(remoteId)
                remoteDescriptionReady.remove(remoteId)
                pendingRemoteIce.remove(remoteId)
                onState("اتصال یکی از اعضا قطع شد؛ در حال مذاکرهٔ دوباره…")
            }
        }
        if (state == PeerConnection.IceConnectionState.CONNECTED ||
            state == PeerConnection.IceConnectionState.COMPLETED
        ) {
            onState("تماس گروهی برقرار است.")
        }
    }
}
