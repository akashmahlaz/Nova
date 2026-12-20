package com.nova.admin.platform

import com.nova.admin.data.Api
import com.nova.admin.data.SessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

sealed interface AdminWsEvent {
    data class SupportTicket(val ticketId: String, val subject: String, val body: String) : AdminWsEvent
    data class SupportMessage(val ticketId: String, val id: String, val senderRole: String, val body: String, val createdAt: String) : AdminWsEvent
    data class SupportStatus(val ticketId: String, val status: String) : AdminWsEvent
    data class Sos(val id: String, val role: String) : AdminWsEvent
    data class SosSafe(val id: String) : AdminWsEvent
}

/**
 * Live WebSocket channel (`GET /v1/ws`) for Nova Desk. Receives real-time rider support tickets,
 * support chat messages, and SOS alerts the moment they happen.
 */
object AdminLive {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    private val _events = MutableSharedFlow<AdminWsEvent>(extraBufferCapacity = 64)
    val events = _events.asSharedFlow()

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var backoff = 1_000L
            while (isActive) {
                val token = SessionStore.session?.accessToken
                if (token.isNullOrBlank()) {
                    delay(3_000)
                    continue
                }
                val inbox = Channel<String>(Channel.UNLIMITED)
                val closed = CompletableDeferred<Int?>()
                val wsUrl = Api.baseUrl.replaceFirst("http", "ws").trimEnd('/') + "/v1/ws"
                val request = Request.Builder().url(wsUrl).header("Authorization", "Bearer $token").build()
                var opened = false
                val socket = client.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { opened = true }
                    override fun onMessage(webSocket: WebSocket, text: String) { inbox.trySend(text) }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(null) }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(response?.code) }
                })
                val reader = launch { for (text in inbox) handle(text) }
                try {
                    closed.await()
                } finally {
                    socket.cancel()
                    inbox.close()
                    reader.cancel()
                }
                if (opened) backoff = 1_000L
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(20_000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun handle(text: String) {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        fun str(k: String) = obj[k]?.jsonPrimitive?.contentOrNull
        when (str("type")) {
            "support_ticket" -> {
                val tid = str("ticket_id") ?: return
                _events.tryEmit(AdminWsEvent.SupportTicket(tid, str("subject").orEmpty(), str("body").orEmpty()))
            }
            "support_message" -> {
                val tid = str("ticket_id") ?: return
                val id = str("id") ?: return
                _events.tryEmit(
                    AdminWsEvent.SupportMessage(
                        ticketId = tid,
                        id = id,
                        senderRole = str("sender_role") ?: "user",
                        body = str("body").orEmpty(),
                        createdAt = str("created_at").orEmpty(),
                    ),
                )
            }
            "support_status" -> {
                val tid = str("ticket_id") ?: return
                _events.tryEmit(AdminWsEvent.SupportStatus(tid, str("status").orEmpty()))
            }
            "sos" -> {
                val id = str("id") ?: return
                _events.tryEmit(AdminWsEvent.Sos(id, str("role") ?: "rider"))
            }
            "sos_safe" -> {
                val id = str("id") ?: return
                _events.tryEmit(AdminWsEvent.SosSafe(id))
            }
        }
    }
}
