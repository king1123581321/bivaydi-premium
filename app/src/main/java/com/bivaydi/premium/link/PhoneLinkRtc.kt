package com.bivaydi.premium.link

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/** Sunucunun verdiği ICE sunucusu (STUN/TURN; TURN parolası kısa ömürlü, sunucuda HMAC ile türetilmiş). */
data class IceSpec(val urls: List<String>, val username: String?, val credential: String?)

/**
 * WebRTC üretici (araç tarafı, Google libwebrtc). Telefon teklif (offer) verir, araç yanıtlar. Her telefon için tek
 * PeerConnection; en çok [MAX_PEERS]. Video: [RemoteCameraFeed] → paylaşılan VideoSource (tek kamera, tüm eşlere).
 * Ses: araç mikrofonu yerel izi VARSAYILAN KAPALI (mikrofon susturulmuş); telefondan gelen ses VARSAYILAN SESSİZ.
 * Yalnız yönetici AudioGate'ten geçince [setListen]/[setTalk] açar. Medya DTLS-SRTP ile uçtan uca şifreli.
 *
 * İş parçacığı: genel yöntemler yöneticinin tek iş parçacıklı kapsamından çağrılır; WebRTC geri çağrıları
 * [Callbacks] üzerinden aynı kapsama aktarılır.
 */
class PhoneLinkRtc(private val context: Context, private val callbacks: Callbacks) {

    interface Callbacks {
        fun sendSignal(to: String, data: JSONObject)
        fun onChannelOpen(phoneId: String)
        /** Eş kapandı ya da düştü. Yönetici [has] ise [close] çağırmalı (kaynaklar burada bırakılır). */
        fun onPeerClosed(phoneId: String)
        fun onMessage(phoneId: String, text: String)
    }

    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var adm: JavaAudioDeviceModule? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var audioSource: org.webrtc.AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private val peers = HashMap<String, Peer>()
    @Volatile private var talkOn = false
    @Volatile private var listenOn = false

    val feed = RemoteCameraFeed()
    val peerCount: Int get() = peers.size

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
        val e = EglBase.create()
        val a = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        a.setMicrophoneMute(true)
        a.setSpeakerMute(true)
        val f = PeerConnectionFactory.builder()
            .setAudioDeviceModule(a)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
            .createPeerConnectionFactory()
        val vs = f.createVideoSource(false)
        val vt = f.createVideoTrack("car-camera", vs)
        val asrc = f.createAudioSource(MediaConstraints())
        val at = f.createAudioTrack("car-mic", asrc)
        at.setEnabled(false)
        egl = e; adm = a; factory = f; videoSource = vs; videoTrack = vt; audioSource = asrc; audioTrack = at
        feed.observer = vs.capturerObserver
        vs.capturerObserver.onCapturerStarted(true)
        return f
    }

    /** Telefondan gelen sinyal (sunucu üzerinden). */
    fun onSignal(from: String, data: JSONObject, ice: List<IceSpec>) {
        val type = data.optString("type")
        val session = data.optString("session").takeIf { it.isNotEmpty() }
        when (type) {
            "offer" -> {
                val sdp = data.optString("sdp")
                if (!sdp.startsWith("v=0")) return
                peers.remove(from)?.close()
                if (peers.size >= MAX_PEERS) {
                    callbacks.sendSignal(from, JSONObject().put("type", "bye").put("session", session ?: ""))
                    return
                }
                val p = Peer(from, session)
                peers[from] = p
                p.start(sdp, ice)
            }
            "candidate" -> {
                val p = peers[from]?.takeIf { session == null || it.session == session } ?: return
                val c = data.optJSONObject("candidate") ?: return
                val cand = c.optString("candidate")
                if (cand.isEmpty()) return
                val mid = if (c.has("sdpMid") && !c.isNull("sdpMid")) c.optString("sdpMid") else "0"
                val idx = if (c.has("sdpMLineIndex") && !c.isNull("sdpMLineIndex")) c.optInt("sdpMLineIndex", 0) else 0
                p.addCandidate(IceCandidate(mid, idx, cand))
            }
            "bye" -> {
                val p = peers[from] ?: return
                if (session == null || p.session == session) close(from)
            }
        }
    }

    fun send(phoneId: String, text: String): Boolean = peers[phoneId]?.send(text) ?: false

    fun buffered(phoneId: String): Long = peers[phoneId]?.buffered() ?: 0L

    fun broadcast(text: String) { peers.values.forEach { it.send(text) } }

    fun has(phoneId: String): Boolean = peers.containsKey(phoneId)

    /** Eşi kapatır; gerçekten kapattıysa [Callbacks.onPeerClosed] bir kez çağrılır. */
    fun close(phoneId: String) {
        val p = peers.remove(phoneId) ?: return
        p.close()
        callbacks.onPeerClosed(phoneId)
    }

    fun closeAll() {
        val ids = peers.keys.toList()
        ids.forEach { close(it) }
    }

    /** Telefon mikrofonu → araç hoparlörü. */
    fun setTalk(on: Boolean) {
        talkOn = on
        adm?.setSpeakerMute(!on)
        peers.values.forEach { it.remoteAudio?.setEnabled(on) }
    }

    /** Araç mikrofonu → telefon. */
    fun setListen(on: Boolean) {
        listenOn = on
        audioTrack?.setEnabled(on)
        adm?.setMicrophoneMute(!on)
    }

    /** Eş kalmayınca yerel kaynakları bırakır (kodlayıcı/ses iş parçacıkları). */
    fun releaseIfIdle() {
        if (peers.isNotEmpty()) return
        setTalk(false); setListen(false)
        feed.observer = null
        runCatching { videoSource?.capturerObserver?.onCapturerStopped() }
        runCatching { videoTrack?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { adm?.release() }
        runCatching { egl?.release() }
        videoTrack = null; audioTrack = null; audioSource = null; videoSource = null; factory = null; adm = null; egl = null
    }

    private inner class Peer(val phoneId: String, val session: String?) : PeerConnection.Observer {
        private var pc: PeerConnection? = null
        private var dc: DataChannel? = null
        private val pending = ArrayList<IceCandidate>()
        private var remoteSet = false
        var remoteAudio: AudioTrack? = null
        @Volatile private var closed = false

        fun start(offer: String, ice: List<IceSpec>) {
            val f = ensureFactory()
            val servers = ice.map { s ->
                val b = PeerConnection.IceServer.builder(s.urls)
                s.username?.let { b.setUsername(it) }
                s.credential?.let { b.setPassword(it) }
                b.createIceServer()
            }
            val cfg = PeerConnection.RTCConfiguration(servers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }
            val conn = f.createPeerConnection(cfg, this) ?: run { closeFromCallback(); return }
            pc = conn
            conn.setRemoteDescription(object : SimpleSdp() {
                override fun onSetSuccess() {
                    remoteSet = true
                    attachTracks(conn)
                    pending.forEach { conn.addIceCandidate(it) }
                    pending.clear()
                    conn.createAnswer(object : SimpleSdp() {
                        override fun onCreateSuccess(desc: SessionDescription) {
                            conn.setLocalDescription(object : SimpleSdp() {
                                override fun onSetSuccess() {
                                    val json = JSONObject().put("type", "answer").put("sdp", desc.description)
                                    session?.let { json.put("session", it) }
                                    callbacks.sendSignal(phoneId, json)
                                }
                                override fun onSetFailure(error: String?) { fail("setLocal: $error") }
                            }, desc)
                        }
                        override fun onCreateFailure(error: String?) { fail("createAnswer: $error") }
                    }, MediaConstraints())
                }
                override fun onSetFailure(error: String?) { fail("setRemote: $error") }
            }, SessionDescription(SessionDescription.Type.OFFER, offer))
        }

        private fun attachTracks(conn: PeerConnection) {
            for (t in conn.transceivers) {
                when (t.mediaType) {
                    MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO -> {
                        t.sender.setTrack(videoTrack, false)
                        t.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
                    }
                    MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO -> {
                        t.sender.setTrack(audioTrack, false)
                        t.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
                        (t.receiver.track() as? AudioTrack)?.let { a -> remoteAudio = a; a.setEnabled(talkOn) }
                    }
                    else -> Unit
                }
            }
        }

        fun addCandidate(c: IceCandidate) {
            val conn = pc ?: return
            if (remoteSet) conn.addIceCandidate(c) else pending += c
        }

        fun send(text: String): Boolean {
            val ch = dc ?: return false
            if (ch.state() != DataChannel.State.OPEN) return false
            return ch.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(StandardCharsets.UTF_8)), false))
        }

        fun buffered(): Long = dc?.bufferedAmount() ?: 0L

        fun close() {
            if (closed) return
            closed = true
            runCatching { dc?.unregisterObserver() }
            runCatching { dc?.close() }
            runCatching { pc?.close() }
            runCatching { dc?.dispose() }
            runCatching { pc?.dispose() }
            dc = null; pc = null; remoteAudio = null
        }

        private fun fail(msg: String) {
            Log.w(TAG, "Eş $phoneId: $msg")
            closeFromCallback()
        }

        private fun closeFromCallback() { if (!closed) callbacks.onPeerClosed(phoneId) }

        // ---- PeerConnection.Observer (WebRTC sinyal iş parçacığı)
        override fun onIceCandidate(c: IceCandidate) {
            val cand = JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex)
            val json = JSONObject().put("type", "candidate").put("candidate", cand)
            session?.let { json.put("session", it) }
            callbacks.sendSignal(phoneId, json)
        }
        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            if (newState == PeerConnection.PeerConnectionState.FAILED || newState == PeerConnection.PeerConnectionState.CLOSED) closeFromCallback()
        }
        override fun onDataChannel(channel: DataChannel) {
            if (channel.label() != "ctl") { channel.close(); return }
            dc = channel
            channel.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) = Unit
                override fun onStateChange() {
                    when (channel.state()) {
                        DataChannel.State.OPEN -> callbacks.onChannelOpen(phoneId)
                        DataChannel.State.CLOSED -> closeFromCallback()
                        else -> Unit
                    }
                }
                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (buffer.binary) return
                    val n = buffer.data.remaining()
                    if (n > MAX_INBOUND) return
                    val bytes = ByteArray(n)
                    buffer.data.get(bytes)
                    callbacks.onMessage(phoneId, String(bytes, StandardCharsets.UTF_8))
                }
            })
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) = Unit
    }

    private open class SimpleSdp : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    companion object {
        private const val TAG = "PhoneLinkRtc"
        const val MAX_PEERS = 2
        private const val MAX_INBOUND = 16 * 1024
    }
}
