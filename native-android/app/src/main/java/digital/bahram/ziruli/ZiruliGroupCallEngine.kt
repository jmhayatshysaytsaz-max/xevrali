package digital.bahram.ziruli

import android.content.Context
import android.media.AudioManager
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One microphone/audio device shared by several peer connections.
 * This is a small-room WebRTC mesh engine (not an SFU).
 */
class ZiruliGroupCallEngine(
    context: Context,
    private val onLocalIceCandidate: (remoteUserId: String, candidate: IceCandidate) -> Unit,
    private val onPeerState: (remoteUserId: String, state: PeerConnection.IceConnectionState?) -> Unit
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val previousAudioMode = audioManager.mode
    private val previousSpeakerphoneState = audioManager.isSpeakerphoneOn
    private val audioModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val audioSource: org.webrtc.AudioSource
    private val localAudioTrack: AudioTrack
    private val peers = linkedMapOf<String, PeerConnection>()
    private var closed = false

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .createPeerConnectionFactory()
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = true
        audioSource = factory.createAudioSource(MediaConstraints())
        localAudioTrack = factory.createAudioTrack("ziruli-group-audio", audioSource)
    }

    @Synchronized
    fun ensurePeer(remoteUserId: String) {
        check(!closed) { "موتور تماس گروهی بسته شده است." }
        if (peers.containsKey(remoteUserId)) return
        val iceServers = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val configuredTurnUrls = (BuildConfig.TURN_URLS.ifBlank { BuildConfig.TURN_URL })
            .split(',', ';')
            .map { it.trim() }
            .filter { it.startsWith("turn:", true) || it.startsWith("turns:", true) }
        if (configuredTurnUrls.isNotEmpty()) {
            val builder = PeerConnection.IceServer.builder(configuredTurnUrls)
            if (BuildConfig.TURN_USERNAME.isNotBlank()) builder.setUsername(BuildConfig.TURN_USERNAME)
            if (BuildConfig.TURN_PASSWORD.isNotBlank()) builder.setPassword(BuildConfig.TURN_PASSWORD)
            iceServers.add(builder.createIceServer())
        }
        val configuration = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceCandidatePoolSize = 4
            iceTransportsType = if (BuildConfig.TURN_ONLY) {
                PeerConnection.IceTransportsType.RELAY
            } else {
                PeerConnection.IceTransportsType.ALL
            }
        }
        val peer = factory.createPeerConnection(configuration, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) =
                onPeerState(remoteUserId, state)
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidate(candidate: IceCandidate) =
                onLocalIceCandidate(remoteUserId, candidate)
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream?) = Unit
            override fun onRemoveStream(stream: org.webrtc.MediaStream?) = Unit
            override fun onDataChannel(channel: org.webrtc.DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out org.webrtc.MediaStream>?) = Unit
            override fun onTrack(transceiver: org.webrtc.RtpTransceiver?) = Unit
        }) ?: throw IllegalStateException("ساخت اتصال صوتی با عضو گروه ممکن نشد.")
        peer.addTrack(localAudioTrack, listOf("ziruli-group-audio"))
        peers[remoteUserId] = peer
    }

    fun peerIds(): Set<String> = synchronized(this) { peers.keys.toSet() }

    suspend fun createOffer(remoteUserId: String): SessionDescription =
        createDescription(requirePeer(remoteUserId), offer = true)

    suspend fun createAnswer(remoteUserId: String): SessionDescription =
        createDescription(requirePeer(remoteUserId), offer = false)

    suspend fun setRemoteDescription(
        remoteUserId: String,
        type: SessionDescription.Type,
        sdp: String
    ) {
        val peer = requirePeer(remoteUserId)
        suspendCancellableCoroutine<Unit> { continuation ->
            peer.setRemoteDescription(object : SdpObserver {
                override fun onCreateSuccess(value: SessionDescription?) = Unit
                override fun onSetSuccess() {
                    if (continuation.isActive) continuation.resume(Unit)
                }
                override fun onCreateFailure(error: String?) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException(error ?: "ساختار تماس دریافتی معتبر نیست.")
                    )
                }
                override fun onSetFailure(error: String?) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException(error ?: "ثبت اطلاعات تماس دریافتی ناموفق بود.")
                    )
                }
            }, SessionDescription(type, sdp))
        }
    }

    fun addRemoteIceCandidate(remoteUserId: String, candidate: IceCandidate) {
        requirePeer(remoteUserId).addIceCandidate(candidate)
    }

    fun setMicrophoneEnabled(enabled: Boolean) {
        localAudioTrack.setEnabled(enabled)
    }

    fun setSpeakerEnabled(enabled: Boolean) {
        audioManager.isSpeakerphoneOn = enabled
    }

    @Synchronized
    fun closePeer(remoteUserId: String) {
        peers.remove(remoteUserId)?.let { peer ->
            runCatching { peer.close() }
            runCatching { peer.dispose() }
        }
    }

    private fun requirePeer(remoteUserId: String): PeerConnection =
        synchronized(this) {
            peers[remoteUserId] ?: throw IllegalStateException("اتصال عضو گروه آماده نیست.")
        }

    private suspend fun createDescription(
        peer: PeerConnection,
        offer: Boolean
    ): SessionDescription = suspendCancellableCoroutine { continuation ->
        val observer = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException("اطلاعات تماس خالی است.")
                    )
                    return
                }
                peer.setLocalDescription(object : SdpObserver {
                    override fun onCreateSuccess(value: SessionDescription?) = Unit
                    override fun onSetSuccess() {
                        if (continuation.isActive) continuation.resume(description)
                    }
                    override fun onCreateFailure(error: String?) {
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException(error ?: "ساخت اطلاعات تماس ناموفق بود.")
                        )
                    }
                    override fun onSetFailure(error: String?) {
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException(error ?: "ثبت اطلاعات تماس ناموفق بود.")
                        )
                    }
                }, description)
            }
            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String?) {
                if (continuation.isActive) continuation.resumeWithException(
                    IllegalStateException(error ?: "ساخت اتصال صوتی ناموفق بود.")
                )
            }
            override fun onSetFailure(error: String?) {
                if (continuation.isActive) continuation.resumeWithException(
                    IllegalStateException(error ?: "ثبت اتصال صوتی ناموفق بود.")
                )
            }
        }
        if (offer) peer.createOffer(observer, MediaConstraints())
        else peer.createAnswer(observer, MediaConstraints())
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        peers.values.forEach { peer ->
            runCatching { peer.close(); peer.dispose() }
        }
        peers.clear()
        runCatching { localAudioTrack.setEnabled(false); localAudioTrack.dispose() }
        runCatching { audioSource.dispose() }
        runCatching { factory.dispose() }
        runCatching { audioModule.release() }
        runCatching {
            audioManager.isSpeakerphoneOn = previousSpeakerphoneState
            audioManager.mode = previousAudioMode
        }
    }
}
