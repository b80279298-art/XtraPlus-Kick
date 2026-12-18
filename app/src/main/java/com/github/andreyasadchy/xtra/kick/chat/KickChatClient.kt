package com.github.andreyasadchy.xtra.kick.chat

import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickParsers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Kick live chat over Centrifugo — the realtime feed kick.com's own page uses
 * since Oct 2026 (Pusher was retired). Guest access, no account:
 *
 *  1. POST web.kick.com/api/v1/realtime/channels/{channelId}/chat/connection
 *     {client:{id:uuid,type:"web"}, capabilities:{accepted_providers:[pusher,centrifugo]}}
 *     -> wss://realtime.<region>.platform.kick.com/connection/websocket
 *  2. POST web.kick.com/api/v1/realtime/auth/connection {client_id:uuid} -> guest JWT (~45 min)
 *  3. WebSocket (Origin: https://kick.com required by Kick):
 *     {"id":1,"connect":{"token":"<JWT>","name":"android"}}
 *     {"id":2,"subscribe":{"channel":"chatrooms.<chatroomId>.v2"}}
 *  4. Publications arrive as push.pub.data = {"event":"App\\Events\\ChatMessageEvent","data":"<json string>"}
 *  5. Server pings with an empty frame {} every ~25 s; answer {}.
 *
 * Verified against the live service on 2026-12-17 (connection + guest token);
 * the frame protocol follows the recorded behaviour in docs/KICK_INTEGRATION.md.
 * Reconnects with exponential backoff and a fresh guest token/client id.
 * The session token is never logged.
 */
class KickChatClient(
    private val onMessage: (KickChatMessage) -> Unit,
    private val onState: (State) -> Unit,
) {

    enum class State { Connecting, Connected, Reconnecting, Closed }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile private var closed = false
    private var socket: WebSocket? = null
    private var nextId = 10

    private val client: OkHttpClient = OkHttpClient.Builder()
        .pingInterval(20, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    fun connect(channelId: Int, chatroomId: Int) {
        close()
        closed = false
        onState(State.Connecting)
        job = scope.launch {
            var backoffMs = 1_000L
            var first = true
            while (isActive && !closed) {
                try {
                    runSession(channelId, chatroomId)
                } catch (e: Exception) {
                    // fall through to reconnect
                }
                if (closed || !isActive) break
                if (!first) {
                    onState(State.Reconnecting)
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                }
                first = false
            }
            onState(State.Closed)
        }
    }

    fun close() {
        closed = true
        job?.cancel()
        job = null
        socket?.close(1000, null)
        socket = null
    }

    private suspend fun runSession(channelId: Int, chatroomId: Int) {
        val clientId = java.util.UUID.randomUUID().toString()
        val wsUrl = requestConnectionUrl(channelId, clientId) ?: run {
            delay(2_000L); return
        }
        val token = requestGuestToken(clientId) ?: run {
            delay(2_000L); return
        }

        val sessionEnd = kotlinx.coroutines.CompletableDeferred<Unit>()
        var refreshJob: Job? = null

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val frame = buildJsonObject {
                    put("id", 1)
                    put("connect", buildJsonObject {
                        put("token", token)
                        put("name", "js")
                    })
                }.toString()
                webSocket.send(frame)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // Centrifugo may batch several JSON commands, one per line.
                for (line in text.lineSequence()) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed == "{}") {
                        webSocket.send("{}")
                        continue
                    }
                    val obj = try {
                        KickApi.kickJson.parseToJsonElement(trimmed).jsonObject
                    } catch (e: Exception) {
                        continue
                    }
                    handleFrame(webSocket, obj, chatroomId, sessionEnd, onRefresh = {
                        refreshJob?.cancel()
                        refreshJob = scope.launch { refreshLoop(clientId, webSocket, this@KickChatClient) }
                    })
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                sessionEnd.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                sessionEnd.complete(Unit)
            }
        }

        val request = Request.Builder()
            .url(wsUrl)
            .header("Origin", "https://kick.com")
            .header("User-Agent", KickApi.USER_AGENT)
            .build()
        val ws = client.newWebSocket(request, listener)
        socket = ws
        try {
            sessionEnd.await()
        } finally {
            refreshJob?.cancel()
            ws.cancel()
            if (socket === ws) socket = null
        }
    }

    private fun handleFrame(
        webSocket: WebSocket,
        obj: JsonObject,
        chatroomId: Int,
        sessionEnd: kotlinx.coroutines.CompletableDeferred<Unit>,
        onRefresh: () -> Unit,
    ) {
        val id = obj["id"]?.jsonPrimitive?.intOrNull
        when {
            obj.containsKey("connect") -> {
                // subscribe to this chat's feed
                val subId = nextId++
                val frame = buildJsonObject {
                    put("id", subId)
                    put("subscribe", buildJsonObject { put("channel", "chatrooms.$chatroomId.v2") })
                }.toString()
                webSocket.send(frame)
                onRefresh()
            }
            obj.containsKey("subscribe") -> {
                if (obj["subscribe"]?.let { it is JsonObject } == true && obj["error"] == null) {
                    onState(State.Connected)
                } else {
                    // refused subscribe: end this session so the reconnect loop retries fresh
                    sessionEnd.complete(Unit)
                }
            }
            obj.containsKey("error") -> {
                // refused connect/refresh (e.g. expired token): retry with a fresh session
                sessionEnd.complete(Unit)
            }
            obj.containsKey("push") -> {
                val push = obj["push"]?.jsonObject ?: return
                if (push.containsKey("disconnect")) {
                    sessionEnd.complete(Unit)
                    return
                }
                val pub = push["pub"]?.jsonObject
                val data = pub?.get("data")?.jsonObject
                val event = data?.get("event")?.jsonPrimitive?.contentOrNull2()
                val payload = data?.get("data")?.jsonPrimitive?.contentOrNull2() ?: return
                if (event?.endsWith("ChatMessageEvent") == true) {
                    val payloadObj = try {
                        KickApi.kickJson.parseToJsonElement(payload).jsonObject
                    } catch (e: Exception) {
                        return
                    }
                    KickParsers.chatMessage(payloadObj)?.let(onMessage)
                }
            }
            else -> Unit
        }
    }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNull2(): String? =
        runCatching { content }.getOrNull()

    private suspend fun refreshLoop(clientId: String, webSocket: WebSocket, self: KickChatClient) {
        // Refresh well inside the 45-minute guest TTL, same client id.
        while (!closed) {
            delay(20 * 60 * 1000L)
            val token = requestGuestToken(clientId) ?: continue
            val frame = buildJsonObject {
                put("id", nextId++)
                put("refresh", buildJsonObject { put("token", token) })
            }.toString()
            val sent = try {
                webSocket.send(frame)
            } catch (e: Exception) {
                false
            }
            if (!sent) return
        }
    }

    private suspend fun requestConnectionUrl(channelId: Int, clientId: String): String? {
        val body = buildJsonObject {
            put("client", buildJsonObject {
                put("id", clientId)
                put("type", "web")
            })
            put("capabilities", buildJsonObject {
                put("accepted_providers", kotlinx.serialization.json.buildJsonArray {
                    add(buildJsonObject { put("provider", "pusher") })
                    add(buildJsonObject { put("provider", "centrifugo") })
                })
            })
        }.toString()
        val obj = postJson("https://web.kick.com/api/v1/realtime/channels/$channelId/chat/connection", body)
            ?: return null
        val connections = obj["data"]?.jsonObject?.get("connections") as? kotlinx.serialization.json.JsonArray
        val first = connections?.firstOrNull()?.jsonObject ?: return null
        return first["credentials"]?.jsonObject?.get("url")?.jsonPrimitive?.content
    }

    private suspend fun requestGuestToken(clientId: String): String? {
        val body = buildJsonObject { put("client_id", clientId) }.toString()
        val obj = postJson("https://web.kick.com/api/v1/realtime/auth/connection", body) ?: return null
        return obj["data"]?.jsonObject?.get("token")?.jsonPrimitive?.content
    }

    private suspend fun postJson(url: String, body: String): JsonObject? =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", KickApi.USER_AGENT)
                .header("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    KickApi.kickJson.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                }
            } catch (e: Exception) {
                null
            }
        }

    fun shutdown() {
        close()
        scope.cancel()
    }

}
