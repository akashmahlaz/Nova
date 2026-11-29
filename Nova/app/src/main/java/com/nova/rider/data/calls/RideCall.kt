package com.nova.rider.data.calls

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nova.rider.data.auth.NovaApi
import com.nova.rider.data.trip.LiveRide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import kotlin.coroutines.resume

/**
 * In-app voice call with the driver: WebRTC audio, peer to peer (TURN when needed), signalled
 * over the live socket as `{"type":"call",..}` (see server calls.rs). One call at a time; a second
 * offer gets `end/busy`. Calls ring only while the app is open (no push yet).
 */
object RideCall {
    enum class Phase { Idle, Outgoing, Incoming, Connecting, Active, Ended }

    var phase: Phase by mutableStateOf(Phase.Idle)
        private set
    var rideId: String? by mutableStateOf(null)
        private set
    /** Why the last call ended: hangup, declined, missed, failed, busy, unavailable. */
    var endReason: String? by mutableStateOf(null)
        private set
    /** Who ended it: true when it was this phone. */
    var endedHere: Boolean by mutableStateOf(false)
        private set
    var connectedAt: Long? by mutableStateOf(null)
        private set
    var muted: Boolean by mutableStateOf(false)
        private set
    var speaker: Boolean by mutableStateOf(false)
        private set

    private const val RING_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: Context
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var source: AudioSource? = null
    private var track: AudioTrack? = null
    private var callId: String? = null
    private var remoteOffer: String? = null
    private var remoteSet = false
    private val pendingIce = mutableListOf<IceCandidate>()
    private var ringJob: Job? = null
    private var ringtone: android.media.Ringtone? = null
    private var ringback: ToneGenerator? = null

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
    }

    private fun factory(): PeerConnectionFactory = factory ?: run {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        val adm = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        PeerConnectionFactory.builder().setAudioDeviceModule(adm).createPeerConnectionFactory().also { factory = it }
    }

    val busy: Boolean get() = phase in setOf(Phase.Outgoing, Phase.Incoming, Phase.Connecting, Phase.Active)

    // ---------- this phone calls ----------

    /** Calls the driver on [ride]. RECORD_AUDIO must already be granted. */
    fun start(ride: String) {
        if (busy) return
        reset()
        rideId = ride
        callId = UUID.randomUUID().toString()
        phase = Phase.Outgoing
        scope.launch {
            if (!LiveRide.connected) { finish("unavailable", here = false); return@launch }
            val conn = connect() ?: return@launch
            val offer = conn.create(offer = true) ?: return@launch finish("failed", here = true, tell = true)
            if (!conn.setLocal(offer)) return@launch finish("failed", here = true, tell = true)
            signal("offer") { put("sdp", offer.description) }
            startRingback()
            ringJob = scope.launch { delay(RING_MS); if (phase == Phase.Outgoing) finish("missed", here = true, tell = true) }
        }
    }

    // ---------- the driver calls ----------

    fun accept() {
        if (phase != Phase.Incoming) return
        val offer = remoteOffer ?: return
        stopRinging()
        phase = Phase.Connecting
        scope.launch {
            val conn = connect() ?: return@launch
            if (!conn.setRemote(SessionDescription(SessionDescription.Type.OFFER, offer))) return@launch finish("failed", here = true, tell = true)
            remoteSet = true
            flushIce()
            val answer = conn.create(offer = false) ?: return@launch finish("failed", here = true, tell = true)
            if (!conn.setLocal(answer)) return@launch finish("failed", here = true, tell = true)
            signal("answer") { put("sdp", answer.description) }
        }
    }

    fun decline() { if (phase == Phase.Incoming) finish("declined", here = true, tell = true) }

    fun hangup() { if (busy) finish("hangup", here = true, tell = true) }

    /** Back to idle after the ended screen was seen. */
    fun dismiss() { if (phase == Phase.Ended) phase = Phase.Idle }

    fun toggleMute() { muted = !muted; track?.setEnabled(!muted) }

    fun toggleSpeaker() { speaker = !speaker; routeAudio() }

    // ---------- signalling in ----------

    fun onSignal(event: JsonObject) {
        fun str(key: String) = event[key]?.jsonPrimitive?.contentOrNull
        val id = str("call_id") ?: return
        val ride = str("ride_id")
        when (str("action")) {
            "offer" -> {
                if (busy && id != callId) {
                    // Already on a call: tell the second caller.
                    LiveRide.send(buildJsonObject { put("type", "call"); put("ride_id", ride); put("call_id", id); put("action", "end"); put("reason", "busy") })
                    return
                }
                reset()
                rideId = ride
                callId = id
                remoteOffer = str("sdp") ?: return
                phase = Phase.Incoming
                startRingtone()
                ringJob = scope.launch { delay(RING_MS + 5_000); if (phase == Phase.Incoming) finish("missed", here = false) }
            }
            "answer" -> {
                if (id != callId || phase != Phase.Outgoing) return
                val sdp = str("sdp") ?: return
                stopRinging()
                phase = Phase.Connecting
                scope.launch {
                    val conn = pc ?: return@launch
                    if (!conn.setRemote(SessionDescription(SessionDescription.Type.ANSWER, sdp))) return@launch finish("failed", here = true, tell = true)
                    remoteSet = true
                    flushIce()
                }
            }
            "ice" -> {
                if (id != callId) return
                val candidate = IceCandidate(str("sdp_mid") ?: "", event["sdp_mline_index"]?.jsonPrimitive?.intOrNull ?: 0, str("candidate") ?: return)
                if (remoteSet) pc?.addIceCandidate(candidate) else pendingIce += candidate
            }
            "end" -> if (id == callId && busy) finish(str("reason") ?: "hangup", here = false)
        }
    }

    /** `call_closed` etc. while calling: the ride no longer allows calls. */
    fun onServerError(code: String?) {
        if (busy && code in setOf("call_closed", "invalid_call", "ride_not_found", "too_many_requests")) finish(if (code == "call_closed") "closed" else "failed", here = false)
    }

    // ---------- WebRTC ----------

    private suspend fun connect(): PeerConnection? {
        val servers = runCatching { NovaApi.iceServers() }.getOrDefault(emptyList()).map { s ->
            PeerConnection.IceServer.builder(s.urls).apply {
                s.username?.let { setUsername(it) }
                s.credential?.let { setPassword(it) }
            }.createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(servers).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val f = factory()
        val conn = f.createPeerConnection(config, observer) ?: run { finish("failed", here = true, tell = true); return null }
        source = f.createAudioSource(MediaConstraints())
        track = f.createAudioTrack("nova-audio", source).also { it.setEnabled(!muted) }
        conn.addTrack(track, listOf("nova"))
        pc = conn
        val am = app.getSystemService(AudioManager::class.java)
        am?.mode = AudioManager.MODE_IN_COMMUNICATION
        routeAudio()
        return conn
    }

    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) {
            scope.launch {
                signal("ice") { put("candidate", c.sdp); put("sdp_mid", c.sdpMid); put("sdp_mline_index", c.sdpMLineIndex) }
            }
        }
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            scope.launch {
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED ->
                        if (phase == Phase.Connecting) { phase = Phase.Active; connectedAt = System.currentTimeMillis() }
                    PeerConnection.IceConnectionState.FAILED -> if (busy) finish("failed", here = true, tell = true)
                    else -> {}
                }
            }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
    }

    private fun flushIce() {
        pendingIce.forEach { pc?.addIceCandidate(it) }
        pendingIce.clear()
    }

    private suspend fun PeerConnection.create(offer: Boolean): SessionDescription? = suspendCancellableCoroutine { cont ->
        val obs = object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) { if (cont.isActive) cont.resume(sdp) }
            override fun onCreateFailure(error: String?) { if (cont.isActive) cont.resume(null) }
            override fun onSetSuccess() {}
            override fun onSetFailure(error: String?) {}
        }
        val constraints = MediaConstraints().apply { mandatory += MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true") }
        if (offer) createOffer(obs, constraints) else createAnswer(obs, constraints)
    }

    private suspend fun PeerConnection.setLocal(sdp: SessionDescription): Boolean = set { setLocalDescription(it, sdp) }
    private suspend fun PeerConnection.setRemote(sdp: SessionDescription): Boolean = set { setRemoteDescription(it, sdp) }

    private suspend fun set(block: (SdpObserver) -> Unit): Boolean = suspendCancellableCoroutine { cont ->
        block(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) {}
            override fun onCreateFailure(error: String?) {}
            override fun onSetSuccess() { if (cont.isActive) cont.resume(true) }
            override fun onSetFailure(error: String?) { if (cont.isActive) cont.resume(false) }
        })
    }

    private fun signal(action: String, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) {
        val ride = rideId ?: return
        val id = callId ?: return
        LiveRide.send(buildJsonObject {
            put("type", "call"); put("ride_id", ride); put("call_id", id); put("action", action)
            extra()
        })
    }

    // ---------- audio routing, ringing ----------

    private fun routeAudio() {
        val am = app.getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val type = if (speaker) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            am.availableCommunicationDevices.firstOrNull { it.type == type }?.let { am.setCommunicationDevice(it) }
                ?: if (!speaker) am.clearCommunicationDevice() else Unit
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = speaker
        }
    }

    private fun startRingtone() {
        ringtone = runCatching { RingtoneManager.getRingtone(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)) }.getOrNull()
        runCatching { ringtone?.isLooping = true; ringtone?.play() }
    }

    private fun startRingback() {
        ringback = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70) }.getOrNull()
        ringJobTone = scope.launch { while (phase == Phase.Outgoing) { ringback?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 2_000); delay(4_000) } }
    }
    private var ringJobTone: Job? = null

    private fun stopRinging() {
        ringJob?.cancel(); ringJob = null
        ringJobTone?.cancel(); ringJobTone = null
        runCatching { ringtone?.stop() }; ringtone = null
        runCatching { ringback?.release() }; ringback = null
    }

    // ---------- teardown ----------

    private fun finish(reason: String, here: Boolean, tell: Boolean = false) {
        if (tell) signal("end") { put("reason", reason) }
        stopRinging()
        runCatching { pc?.close() }; runCatching { pc?.dispose() }; pc = null
        runCatching { track?.dispose() }; track = null
        runCatching { source?.dispose() }; source = null
        app.getSystemService(AudioManager::class.java)?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.clearCommunicationDevice()
            am.mode = AudioManager.MODE_NORMAL
        }
        endReason = reason
        endedHere = here
        connectedAt = null
        remoteSet = false
        pendingIce.clear()
        phase = Phase.Ended
    }

    private fun reset() {
        endReason = null; endedHere = false; connectedAt = null; muted = false; speaker = false
        remoteOffer = null; remoteSet = false; pendingIce.clear()
    }
}
