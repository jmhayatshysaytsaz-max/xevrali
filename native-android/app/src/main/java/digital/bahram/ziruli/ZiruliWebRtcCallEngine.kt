package digital.bahram.ziruli

import android.content.Context
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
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
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * Native one-to-one WebRTC media engine.
 *
 * Signaling (offer/answer/ICE) must be relayed through the authenticated private
 * conversation channel. Supply authenticated TURN credentials before production use.
 */
class ZiruliWebRtcCallEngine(
    context: Context,
    private val onLocalDescription: (type: String, sdp: String) -> Unit,
    private val onLocalIceCandidate: (sdpMid: String?, sdpMLineIndex: Int, candidate: String) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack) -> Unit,
    private val onConnectionState: (PeerConnection.IceConnectionState) -> Unit,
    private val onError: (String) -> Unit
) {
    enum class MediaMode { AUDIO, VIDEO }

    private val appContext = context.applicationContext
    private val egl = EglBase.create()
    private val factory: PeerConnectionFactory
    private val audioSource: AudioSource
    private val audioTrack: AudioTrack
    private var videoSource: VideoSource? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var videoTrack: VideoTrack? = null
    private var peer: PeerConnection? = null
    private var closed = false

    val localEglContext get() = egl.eglBaseContext
    val localVideoTrack: VideoTrack? get() = videoTrack

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
        audioSource = factory.createAudioSource(MediaConstraints())
        audioTrack = factory.createAudioTrack("ziruli-audio", audioSource)
    }

    fun start(mode: MediaMode, iceServers: List<PeerConnection.IceServer> = defaultIceServers()) {
        check(!closed) { "تماس بسته شده است." }
        check(peer == null) { "تماس از قبل شروع شده است." }
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        peer = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                onConnectionState(state)
            }
            override fun onStandardizedIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidate(candidate: IceCandidate) {
                onLocalIceCandidate(candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp)
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream) {
                stream.videoTracks.firstOrNull()?.let(onRemoteVideoTrack)
            }
            override fun onRemoveStream(stream: org.webrtc.MediaStream) = Unit
            override fun onDataChannel(channel: org.webrtc.DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {
                (receiver.track() as? VideoTrack)?.let(onRemoteVideoTrack)
            }
            override fun onTrack(transceiver: org.webrtc.RtpTransceiver) {
                (transceiver.receiver.track() as? VideoTrack)?.let(onRemoteVideoTrack)
            }
        }) ?: error("ساخت ارتباط WebRTC ناموفق بود.")

        peer?.addTrack(audioTrack, listOf("ziruli-stream"))
        if (mode == MediaMode.VIDEO) startCamera()
    }

    private fun startCamera() {
        val enumerator = Camera2Enumerator(appContext)
        val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: error("دوربین در دسترس نیست.")
        val capturer = enumerator.createCapturer(cameraName, null)
            ?: error("راه‌اندازی دوربین ناموفق بود.")
        val source = factory.createVideoSource(capturer.isScreencast)
        val helper = SurfaceTextureHelper.create("ZIRULI-Camera", egl.eglBaseContext)
        capturer.initialize(helper, appContext, source.capturerObserver)
        capturer.startCapture(640, 480, 24)
        val track = factory.createVideoTrack("ziruli-video", source)
        peer?.addTrack(track, listOf("ziruli-stream"))
        videoCapturer = capturer
        videoSource = source
        textureHelper = helper
        videoTrack = track
    }

    fun createOffer() {
        val activePeer = peer ?: error("تماس شروع نشده است.")
        activePeer.createOffer(descriptionObserver(), MediaConstraints())
    }

    fun createAnswer() {
        val activePeer = peer ?: error("تماس شروع نشده است.")
        activePeer.createAnswer(descriptionObserver(), MediaConstraints())
    }

    fun acceptRemoteDescription(type: String, sdp: String) {
        val parsedType = when (type.lowercase()) {
            "offer" -> SessionDescription.Type.OFFER
            "answer" -> SessionDescription.Type.ANSWER
            else -> {
                onError("نوع پیام تماس معتبر نیست.")
                return
            }
        }
        peer?.setRemoteDescription(descriptionObserver(), SessionDescription(parsedType, sdp))
            ?: onError("تماس شروع نشده است.")
    }

    fun addRemoteIceCandidate(mid: String?, lineIndex: Int, candidate: String) {
        val accepted = peer?.addIceCandidate(IceCandidate(mid, lineIndex, candidate)) ?: false
        if (!accepted) onError("نامزد اتصال شبکه پذیرفته نشد.")
    }

    fun setMicrophoneMuted(muted: Boolean) {
        audioTrack.setEnabled(!muted)
    }

    fun setCameraEnabled(enabled: Boolean) {
        videoTrack?.setEnabled(enabled)
    }

    fun switchCamera() {
        videoCapturer?.switchCamera(null)
    }

    fun endCall() {
        if (closed) return
        closed = true
        try { videoCapturer?.stopCapture() } catch (_: Exception) { }
        videoCapturer?.dispose()
        videoTrack?.dispose()
        videoSource?.dispose()
        textureHelper?.dispose()
        peer?.close()
        peer?.dispose()
        audioTrack.dispose()
        audioSource.dispose()
        factory.dispose()
        egl.release()
        videoCapturer = null
        videoTrack = null
        videoSource = null
        textureHelper = null
        peer = null
    }

    private fun descriptionObserver() = object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) {
            peer?.setLocalDescription(object : SdpObserver {
                override fun onCreateSuccess(value: SessionDescription) = Unit
                override fun onSetSuccess() { onLocalDescription(description.type.canonicalForm(), description.description) }
                override fun onCreateFailure(error: String) { onError(error) }
                override fun onSetFailure(error: String) { onError(error) }
            }, description)
        }
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String) { onError(error) }
        override fun onSetFailure(error: String) { onError(error) }
    }

    companion object {
        /** STUN is sufficient for initial development only; production needs authenticated TURN fallback. */
        fun defaultIceServers(): List<PeerConnection.IceServer> = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
    }
}
