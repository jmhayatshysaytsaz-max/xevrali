package digital.bahram.ziruli

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.webrtc.Camera2Enumerator
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.concurrent.thread

/**
 * Native WebRTC media engine. Signaling is deliberately handled by CallSignalingClient.
 * A TURN server should be added for reliable calls across restrictive mobile networks.
 */
class WebRtcCallEngine(
    context: Context,
    private val videoEnabled: Boolean,
    private val onLocalIceCandidate: (IceCandidate) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack) -> Unit,
    private val onIceState: (PeerConnection.IceConnectionState?) -> Unit = {}
) {
    val eglBase: EglBase = EglBase.create()
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val previousAudioMode = audioManager.mode
    private val previousSpeakerphoneState = audioManager.isSpeakerphoneOn
    private val factory: PeerConnectionFactory
    private val audioModule: JavaAudioDeviceModule
    private val peer: PeerConnection
    private var localVideoTrack: VideoTrack? = null
    private var localAudioTrack: org.webrtc.AudioTrack? = null
    private var cameraCaptureRunning = videoEnabled
    private var cameraCapturer: org.webrtc.CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: org.webrtc.VideoSource? = null
    private var audioSource: org.webrtc.AudioSource? = null
    private var closed = false

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false).createInitializationOptions()
        )
        audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        val encoder = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoder = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(encoder)
            .setVideoDecoderFactory(decoder)
            .createPeerConnectionFactory()
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = videoEnabled
        val iceServers = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val configuredTurnUrls = (BuildConfig.TURN_URLS.ifBlank { BuildConfig.TURN_URL })
            .split(',', ';')
            .map { it.trim() }
            .filter { it.startsWith("turn:", true) || it.startsWith("turns:", true) }
        if (BuildConfig.TURN_ONLY && configuredTurnUrls.isEmpty()) {
            throw IllegalStateException("حالت TURN اجباری فعال است، اما آدرس TURN در تنظیمات نسخه وجود ندارد.")
        }
        if (configuredTurnUrls.isNotEmpty()) {
            val turnBuilder = PeerConnection.IceServer.builder(configuredTurnUrls)
            if (BuildConfig.TURN_USERNAME.isNotBlank()) turnBuilder.setUsername(BuildConfig.TURN_USERNAME)
            if (BuildConfig.TURN_PASSWORD.isNotBlank()) turnBuilder.setPassword(BuildConfig.TURN_PASSWORD)
            iceServers.add(turnBuilder.createIceServer())
        }
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceCandidatePoolSize = 4
            // Never silently force relay mode without a configured TURN endpoint.
            iceTransportsType = if (BuildConfig.TURN_ONLY && configuredTurnUrls.isNotEmpty())
                PeerConnection.IceTransportsType.RELAY
                else PeerConnection.IceTransportsType.ALL
        }
        peer = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = onIceState(state)
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidate(candidate: IceCandidate) = onLocalIceCandidate(candidate)
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream?) = Unit
            override fun onRemoveStream(stream: org.webrtc.MediaStream?) = Unit
            override fun onDataChannel(channel: org.webrtc.DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out org.webrtc.MediaStream>?) {
                (receiver?.track() as? VideoTrack)?.let(onRemoteVideoTrack)
            }
            override fun onTrack(transceiver: org.webrtc.RtpTransceiver?) {
                (transceiver?.receiver?.track() as? VideoTrack)?.let(onRemoteVideoTrack)
            }
        }) ?: error("ساخت اتصال WebRTC ممکن نشد.")
        val constraints = MediaConstraints()
        val createdAudioSource = factory.createAudioSource(constraints)
        audioSource = createdAudioSource
        val audioTrack = factory.createAudioTrack("ziruli-audio", createdAudioSource)
        localAudioTrack = audioTrack
        peer.addTrack(audioTrack, listOf("ziruli-call"))
        if (videoEnabled) createCameraTrack()
    }

    private fun createCameraTrack() {
        val enumerator = Camera2Enumerator(appContext)
        val deviceName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: throw IllegalStateException("دوربینی برای تماس تصویری پیدا نشد.")
        val capturer = enumerator.createCapturer(deviceName, null)
            ?: throw IllegalStateException("بازکردن دوربین ناموفق بود.")
        val helper = SurfaceTextureHelper.create("ZiruliCamera", eglBase.eglBaseContext)
        val source = factory.createVideoSource(false)
        cameraCapturer = capturer
        surfaceTextureHelper = helper
        videoSource = source
        capturer.initialize(helper, appContext, source.capturerObserver)
        capturer.startCapture(640, 480, 24)
        val track = factory.createVideoTrack("ziruli-video", source)
        localVideoTrack = track
        peer.addTrack(track, listOf("ziruli-call"))
    }

    fun localVideoTrack(): VideoTrack? = localVideoTrack

    fun setMicrophoneEnabled(enabled: Boolean) { localAudioTrack?.setEnabled(enabled) }

    fun setCameraEnabled(enabled: Boolean) {
        val capturer = cameraCapturer ?: return
        if (cameraCaptureRunning == enabled) return
        cameraCaptureRunning = enabled
        localVideoTrack?.setEnabled(enabled)
        thread(name = "ZiruliCameraToggle", isDaemon = true) {
            synchronized(capturer) {
                if (!closed) {
                    runCatching {
                        if (enabled) capturer.startCapture(640, 480, 24) else capturer.stopCapture()
                    }
                }
            }
        }
    }

    suspend fun createOffer(): SessionDescription = createDescription(true)

    suspend fun createAnswer(): SessionDescription = createDescription(false)

    private suspend fun createDescription(offer: Boolean): SessionDescription =
        suspendCancellableCoroutine { continuation ->
            val observer = object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription?) {
                    if (description == null) {
                        if (continuation.isActive) continuation.resumeWithException(IllegalStateException("SDP خالی است."))
                        return
                    }
                    peer.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(value: SessionDescription?) = Unit
                        override fun onSetSuccess() { if (continuation.isActive) continuation.resume(description) }
                        override fun onCreateFailure(error: String?) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error ?: "ثبت SDP ناموفق بود.")) }
                        override fun onSetFailure(error: String?) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error ?: "ثبت SDP ناموفق بود.")) }
                    }, description)
                }
                override fun onSetSuccess() = Unit
                override fun onCreateFailure(error: String?) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error ?: "ساخت SDP ناموفق بود.")) }
                override fun onSetFailure(error: String?) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error ?: "ثبت SDP ناموفق بود.")) }
            }
            if (offer) peer.createOffer(observer, MediaConstraints())
            else peer.createAnswer(observer, MediaConstraints())
        }

    suspend fun setRemoteDescription(type: SessionDescription.Type, sdp: String) {
        suspendCancellableCoroutine<Unit> { continuation ->
            peer.setRemoteDescription(object : SdpObserver {
                override fun onCreateSuccess(value: SessionDescription?) = Unit
                override fun onSetSuccess() { if (continuation.isActive) continuation.resume(Unit) }
                override fun onCreateFailure(error: String?) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error ?: "SDP دریافتی نامعتبر است.")) }
                override fun onSetFailure(error: String?) { if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error ?: "ثبت SDP دریافتی ناموفق بود.")) }
            }, SessionDescription(type, sdp))
        }
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        peer.addIceCandidate(candidate)
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching {
            cameraCapturer?.let { capturer ->
                synchronized(capturer) {
                    if (cameraCaptureRunning) runCatching { capturer.stopCapture() }
                    cameraCaptureRunning = false
                    runCatching { capturer.dispose() }
                }
            }
        }
        runCatching { localVideoTrack?.dispose() }
        runCatching { localAudioTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { surfaceTextureHelper?.dispose() }
        runCatching { peer.close(); peer.dispose() }
        runCatching { factory.dispose() }
        runCatching { audioModule.release() }
        runCatching { audioManager.isSpeakerphoneOn = previousSpeakerphoneState; audioManager.mode = previousAudioMode }
        Handler(Looper.getMainLooper()).postDelayed({ runCatching { eglBase.release() } }, 500L)
    }
}
