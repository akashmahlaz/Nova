package com.nova.driver.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nova.driver.data.api.DriverApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Where an in-app call is. */
sealed interface CallState {
    data object Idle : CallState
    /** We rang the rider and wait for them to answer. */
    data object Outgoing : CallState
    /** The rider is ringing us. */
    data object Incoming : CallState
    data object Connecting : CallState
    data class Active(val since: Long) : CallState
    /** Over; [reason]: hangup, declined, missed, failed, busy, unavailable. Shown briefly. */
    data class Ended(val reason: String) : CallState
}

/**
 * Audio-only WebRTC calls with the rider of the current trip (stream-webrtc-android).
 * Signalling goes over the live `/v1/ws` socket as `{"type":"call","ride_id","call_id","action",..}`
 * (offer/answer with `sdp`, ice with `candidate`/`sdp_mid`/`sdp_mline_index`, end with `reason`).
 * STUN/TURN come from `GET /v1/calls/ice-servers`. Rings for 30 s, then ends as missed; a second
 * call while busy is answered with end/busy. Ringing with the app closed (FCM) isn't built yet.
 */
object CallManager {
    private const val RING_MS = 30_000L
    private val scope = MainScope()

    var state: CallState by mutableStateOf(CallState.Idle)
        private set
    var muted by mutableStateOf(false)
        private set
    var speaker by mutableStateOf(false)
        private set
    /** Rider's name for the call screen. */
    var peerName by mutableStateOf("")
        private set

    private lateinit var appContext: Context
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var track: AudioTrack? = null
    private var callId: String? = null
    private var rideId: String? = null
    private var remoteOffer: String? = null
    private var remoteSet = false
    private val pendingIce = mutableListOf<IceCandidate>()
    private var ringJob: Job? = null
    private var ringtone: Ringtone? = null
    private var send: (String) -> Boolean = { false }

    fun init(context: Context, sender: (String) -> Boolean) {
        appContext = context.applicationContext
        send = sender
    }

    val busy get() = state !is CallState.Idle && state !is CallState.Ended

    // ---------- outgoing ----------

    /** Rings the rider of [ride]. RECORD_AUDIO must already be granted. */
    fun start(rideIdValue: String, rider: String) {
        if (busy) return
        callId = UUID.randomUUID().toString(); rideId = rideIdValue; peerName = rider
        state = CallState.Outgoing
        scope.launch {
            try {
                val conn = connect()
                val offer = conn.createSdp(offer = true)
                conn.setLocal(offer)
                signal("offer") { put("sdp", offer.description) }
                ringFor { end("missed", tell = true) }
            } catch (e: Exception) {
                end("failed", tell = true)
            }
        }
    }

    // ---------- incoming ----------

    fun accept() {
        val sdp = remoteOffer ?: return
        stopRinging()
        state = CallState.Connecting
        scope.launch {
            try {
                val conn = connect()
                conn.setRemote(SessionDescription(SessionDescription.Type.OFFER, sdp))
                remoteSet = true; flushIce()
                val answer = conn.createSdp(offer = false)
                conn.setLocal(answer)
                signal("answer") { put("sdp", answer.description) }
            } catch (e: Exception) {
                end("failed", tell = true)
            }
        }
    }

    fun decline() = end("declined", tell = true)

    fun hangUp() = end("hangup", tell = true)

    fun toggleMute() {
        muted = !muted
        track?.setEnabled(!muted)
    }

    fun toggleSpeaker() {
        speaker = !speaker
        routeAudio()
    }

    /** A `{"type":"call",..}` message from the socket. */
    fun onSignal(msg: JsonObject, currentRideId: String?, riderName: String?) {
        val action = msg.str("action") ?: return
        val id = msg.str("call_id") ?: return
        val ride = msg.str("ride_id")
        when (action) {
            "offer" -> {
                if (busy) { sendRaw(ride, id, "end") { put("reason", "busy") }; return }
                if (ride == null || ride != currentRideId) return
                callId = id; rideId = ride; remoteOffer = msg.str("sdp"); remoteSet = false; pendingIce.clear()
                peerName = riderName?.substringBefore(' ')?.ifBlank { null } ?: "Your rider"
                state = CallState.Incoming
                startRinging()
                ringFor { end("missed", tell = false) }
            }
            "answer" -> if (id == callId) {
                val sdp = msg.str("sdp") ?: return
                ringJob?.cancel()
                state = CallState.Connecting
                scope.launch {
                    runCatching { pc?.setRemote(SessionDescription(SessionDescription.Type.ANSWER, sdp)) }
                        .onSuccess { remoteSet = true; flushIce() }
                        .onFailure { end("failed", tell = true) }
                }
            }
            "ice" -> if (id == callId) {
                val candidate = IceCandidate(msg.str("sdp_mid") ?: "", msg["sdp_mline_index"]?.jsonPrimitive?.intOrNull ?: 0, msg.str("candidate") ?: return)
                if (remoteSet) pc?.addIceCandidate(candidate) else pendingIce += candidate
            }
            "end" -> if (id == callId || state is CallState.Outgoing) end(msg.str("reason") ?: "hangup", tell = false)
        }
    }

    /** The trip ended or changed: no call outlives it. */
    fun onRideGone() { if (busy) end("hangup", tell = true) }

    // ---------- plumbing ----------

    private suspend fun connect(): PeerConnection {
        val f = factory ?: run {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions())
            PeerConnectionFactory.builder()
                .setAudioDeviceModule(JavaAudioDeviceModule.builder(appContext).createAudioDeviceModule())
                .createPeerConnectionFactory()
        }.also { factory = it }
        val ice = runCatching { DriverApi.iceServers() }.getOrDefault(emptyList()).map { s ->
            PeerConnection.IceServer.builder(s.urls).apply {
                s.username?.let(::setUsername); s.credential?.let(::setPassword)
            }.createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(ice).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val conn = f.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) {
                scope.launch { signal("ice") { put("candidate", c.sdp); put("sdp_mid", c.sdpMid); put("sdp_mline_index", c.sdpMLineIndex) } }
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                scope.launch {
                    when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> if (state !is CallState.Active) { state = CallState.Active(System.currentTimeMillis()); routeAudio() }
                        PeerConnection.PeerConnectionState.FAILED -> end("failed", tell = true)
                        else -> Unit
                    }
                }
            }
            override fun onSignalingChange(s: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
            override fun onAddStream(s: org.webrtc.MediaStream) {}
            override fun onRemoveStream(s: org.webrtc.MediaStream) {}
            override fun onDataChannel(d: org.webrtc.DataChannel) {}
            override fun onRenegotiationNeeded() {}
        }) ?: throw IllegalStateException("no peer connection")
        val audio = f.createAudioTrack("nova-audio", f.createAudioSource(MediaConstraints()))
        audio.setEnabled(!muted)
        conn.addTrack(audio, listOf("nova"))
        track = audio
        pc = conn
        appContext.getSystemService(AudioManager::class.java)?.mode = AudioManager.MODE_IN_COMMUNICATION
        return conn
    }

    private fun end(reason: String, tell: Boolean) {
        if (state is CallState.Idle || state is CallState.Ended) return
        if (tell) signalNow("end") { put("reason", reason) }
        ringJob?.cancel(); stopRinging()
        runCatching { pc?.close() }; pc = null
        runCatching { track?.dispose() }; track = null
        remoteOffer = null; remoteSet = false; pendingIce.clear(); muted = false; speaker = false
        appContext.getSystemService(AudioManager::class.java)?.let { am ->
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else @Suppress("DEPRECATION") { am.isSpeakerphoneOn = false }
            am.mode = AudioManager.MODE_NORMAL
        }
        state = CallState.Ended(reason)
        scope.launch { delay(2_000); if (state is CallState.Ended) { state = CallState.Idle; callId = null; rideId = null } }
    }

    private fun routeAudio() {
        val am = appContext.getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            val type = if (speaker) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            am.availableCommunicationDevices.firstOrNull { it.type == type }?.let { am.setCommunicationDevice(it) }
        } else @Suppress("DEPRECATION") { am.isSpeakerphoneOn = speaker }
    }

    private fun ringFor(onTimeout: () -> Unit) {
        ringJob?.cancel()
        ringJob = scope.launch { delay(RING_MS); if (state is CallState.Outgoing || state is CallState.Incoming) onTimeout() }
    }

    private fun startRinging() {
        ringtone = runCatching {
            RingtoneManager.getRingtone(appContext, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }.getOrNull()
        runCatching {
            appContext.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0))
        }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }; ringtone = null
        runCatching { appContext.getSystemService(Vibrator::class.java)?.cancel() }
    }

    private fun flushIce() { pendingIce.forEach { pc?.addIceCandidate(it) }; pendingIce.clear() }

    private fun signal(action: String, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) = signalNow(action, extra)

    private fun signalNow(action: String, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) {
        sendRaw(rideId, callId ?: return, action, extra)
    }

    private fun sendRaw(ride: String?, id: String, action: String, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) {
        val body = buildJsonObject {
            put("type", "call"); ride?.let { put("ride_id", it) }; put("call_id", id); put("action", action); extra()
        }
        send(body.toString())
    }

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private suspend fun PeerConnection.createSdp(offer: Boolean): SessionDescription = suspendCancellableCoroutine { cont ->
        val constraints = MediaConstraints().apply { mandatory += MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true") }
        val observer = object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription) { cont.resume(d) }
            override fun onCreateFailure(e: String?) { cont.resumeWithException(IllegalStateException(e)) }
            override fun onSetSuccess() {}
            override fun onSetFailure(e: String?) {}
        }
        if (offer) createOffer(observer, constraints) else createAnswer(observer, constraints)
    }

    private suspend fun PeerConnection.setLocal(d: SessionDescription) = setSdp(d, local = true)
    private suspend fun PeerConnection.setRemote(d: SessionDescription) = setSdp(d, local = false)

    private suspend fun PeerConnection.setSdp(d: SessionDescription, local: Boolean): Unit = suspendCancellableCoroutine { cont ->
        val observer = object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription) {}
            override fun onCreateFailure(e: String?) {}
            override fun onSetSuccess() { cont.resume(Unit) }
            override fun onSetFailure(e: String?) { cont.resumeWithException(IllegalStateException(e)) }
        }
        if (local) setLocalDescription(observer, d) else setRemoteDescription(observer, d)
    }
}
