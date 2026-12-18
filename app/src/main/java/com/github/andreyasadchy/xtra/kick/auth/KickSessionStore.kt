package com.github.andreyasadchy.xtra.kick.auth

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Kick's own web session, kept completely separate from the Twitch auth in
 * the app (different prefs file, different token, never mixed).
 *
 * Reading chat needs no account at all (guest realtime token). Sending a
 * message needs the viewer's own Kick web session: kick.com keeps it in the
 * `session_token` cookie and sends it as `Authorization: Bearer <token>`
 * with `x-app-platform: web` (verified against kick.com's own frontend API).
 * The user pastes their own token on their own device; it is stored only in
 * this app's private preferences and never committed or logged.
 *
 * Not implemented on purpose: the undocumented mobile password login
 * (POST /mobile/login behind an anti-bot token) and the official OAuth2
 * public API (needs a developer-registered client_secret, which must never
 * ship in an APK). See docs/KICK_INTEGRATION.md.
 */
object KickSessionStore {

    private const val PREFS = "kick_session"
    private const val KEY_TOKEN = "session_token"

    fun get(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun set(context: Context, token: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (token.isNullOrBlank()) remove(KEY_TOKEN) else putString(KEY_TOKEN, token.trim())
        }.apply()
    }

    fun clear(context: Context) = set(context, null)

    fun hasSession(context: Context): Boolean = get(context) != null
}

/** Sends a chat message through kick.com's website API using the stored session. */
object KickChatSender {

    sealed interface SendResult {
        data object Sent : SendResult
        data class Failed(val message: String) : SendResult
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun send(context: Context, chatroomId: Int, content: String): SendResult =
        withContext(Dispatchers.IO) {
            val token = KickSessionStore.get(context)
                ?: return@withContext SendResult.Failed("No Kick session saved")
            val body = JSONObject().apply {
                put("content", content)
                put("type", "message")
                put("message_ref", System.currentTimeMillis().toString())
            }.toString()
            val request = Request.Builder()
                .url("https://kick.com/api/v2/messages/send/$chatroomId")
                .header("User-Agent", "Mozilla/5.0")
                .header("Authorization", "Bearer $token")
                .header("x-app-platform", "web")
                .header("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> SendResult.Sent
                        response.code == 401 || response.code == 403 ->
                            SendResult.Failed("Kick session invalid or expired (HTTP ${response.code})")
                        else -> SendResult.Failed("Kick returned HTTP ${response.code} while sending")
                    }
                }
            } catch (e: Exception) {
                SendResult.Failed("Could not send: ${e.message ?: "network error"}")
            }
        }
}
