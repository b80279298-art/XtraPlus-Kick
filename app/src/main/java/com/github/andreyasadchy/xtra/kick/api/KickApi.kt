package com.github.andreyasadchy.xtra.kick.api

import com.github.andreyasadchy.xtra.kick.model.KickCategory
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickPage
import com.github.andreyasadchy.xtra.kick.model.KickParsers
import com.github.andreyasadchy.xtra.kick.model.KickStream
import com.github.andreyasadchy.xtra.kick.model.arr
import com.github.andreyasadchy.xtra.kick.model.asObj
import com.github.andreyasadchy.xtra.kick.model.obj
import com.github.andreyasadchy.xtra.kick.model.str
import com.github.andreyasadchy.xtra.kick.model.unwrapped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Read-only client for the JSON Kick serves to its own web frontend.
 * Every endpoint used here was probed live (2026-12-17) — see
 * docs/KICK_INTEGRATION.md for the verified shapes and fallbacks.
 *
 * Deliberately NOT the app's OkHttpClient: the app client adds a BODY logging
 * interceptor in debug builds, and Kick responses carry a signed playback URL
 * that must never reach the logs. A plain non-browser User-Agent is also
 * required: Kick refuses full browser UAs from non-browser clients.
 */
class KickApi(
    private val client: OkHttpClient = defaultClient,
    private val json: Json = kickJson,
) {

    open class KickApiException(val httpCode: Int, message: String) : Exception(message)

    class ChannelNotFound(slug: String) : KickApiException(404, "Channel not found: $slug")

    private suspend fun getObject(url: String): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw httpError(response.code, url)
            parseObject(body, url)
        }
    }

    private fun parseObject(body: String, url: String): JsonObject = try {
        json.decodeFromString<JsonObject>(body)
    } catch (e: Exception) {
        throw KickApiException(-1, "Unexpected response from Kick (${url.substringBefore('?')})")
    }

    private fun httpError(code: Int, url: String): KickApiException = when (code) {
        404 -> KickApiException(404, "Not found: ${url.substringBefore('?')}")
        429 -> KickApiException(429, "Kick rate limit — wait a moment and try again")
        else -> KickApiException(code, "Kick returned HTTP $code (${url.substringBefore('?')})")
    }

    /** GET https://api.kick.com/private/v1/livestreams[?cursor=…] — live streams by viewers, 20/page. */
    suspend fun liveStreams(cursor: String? = null): KickPage<KickStream> {
        val url = buildString {
            append("https://api.kick.com/private/v1/livestreams")
            if (!cursor.isNullOrBlank()) append("?cursor=").append(cursor)
        }
        val data = getObject(url).obj("data") ?: throw KickApiException(-1, "Unexpected livestreams response")
        val items = data.arr("livestreams").orEmpty().mapNotNull { it.asObj()?.let(KickParsers::streamFromPrivate) }
        return KickPage(items, data.str("next_cursor"))
    }

    /**
     * Live streams of one category. The listing endpoint has no category
     * filter (probed: category params are ignored), so pages are walked in
     * viewer order and filtered by slug client-side, bounded by [maxPages].
     */
    suspend fun liveStreamsInCategory(
        categorySlug: String,
        maxPages: Int = 15,
        want: Int = 60,
    ): List<KickStream> {
        val out = mutableListOf<KickStream>()
        var cursor: String? = null
        var pages = 0
        while (pages < maxPages && out.size < want) {
            val page = liveStreams(cursor)
            if (page.items.isEmpty()) break
            out += page.items.filter { it.categorySlug.equals(categorySlug, ignoreCase = true) }
            cursor = page.nextCursor ?: break
            pages++
        }
        return out
    }

    /** GET https://api.kick.com/private/v1/categories[?cursor=…] — categories with image + viewers, 20/page. */
    suspend fun categories(cursor: String? = null): KickPage<KickCategory> {
        val url = buildString {
            append("https://api.kick.com/private/v1/categories")
            if (!cursor.isNullOrBlank()) append("?cursor=").append(cursor)
        }
        val data = getObject(url).obj("data") ?: throw KickApiException(-1, "Unexpected categories response")
        val items = data.arr("categories").orEmpty().mapNotNull { it.asObj()?.let(KickParsers::categoryFromPrivate) }
        return KickPage(items, data.str("next_cursor"))
    }

    /** GET https://kick.com/api/v1/categories/top — fallback list (smaller, numeric ids). */
    suspend fun topCategories(): List<KickCategory> {
        val root = getObject("https://kick.com/api/v1/categories/top")
        val list = (root["data"] as? kotlinx.serialization.json.JsonArray) ?: return emptyList()
        return list.mapNotNull { it.asObj()?.let(KickParsers::categoryFromTop) }
    }

    /**
     * GET https://kick.com/api/v2/channels/{slug} — channel, livestream,
     * followers, chatroom and the signed playback URL.
     * Falls back to /livestream for live state when the payload has none.
     */
    suspend fun channel(slug: String): KickChannel {
        val clean = slug.trim().trimStart('/').lowercase()
        if (clean.isBlank()) throw ChannelNotFound(slug)
        val root = try {
            getObject("https://kick.com/api/v2/channels/$clean")
        } catch (e: KickApiException) {
            if (e.httpCode == 404) throw ChannelNotFound(clean) else throw e
        }
        val parsed = KickParsers.channel(root)
        if (parsed != null && parsed.isLive) return parsed
        val live = try {
            getObject("https://kick.com/api/v2/channels/$clean/livestream").unwrapped()
        } catch (e: Exception) {
            null
        }
        return KickParsers.channel(root, fallbackLivestream = live)
            ?: throw ChannelNotFound(clean)
    }

    /**
     * GET https://kick.com/api/v2/channels/{numericChannelId}/messages —
     * recent chat, newest first on the wire; returned oldest-first here.
     */
    suspend fun chatHistory(channelId: Int): List<KickChatMessage> {
        val root = getObject("https://kick.com/api/v2/channels/$channelId/messages")
        val messages = root.obj("data")?.arr("messages").orEmpty()
        return messages.mapNotNull { it.asObj()?.let(KickParsers::chatMessage) }.asReversed()
    }

    /** Raw text fetch (HLS master playlist). The URL may carry a signed token: never log it. */
    suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw httpError(response.code, "playback playlist")
            response.body?.string().orEmpty()
        }
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0"

        val kickJson: Json = Json { ignoreUnknownKeys = true }

        val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(40, TimeUnit.SECONDS)
                .build()
        }
    }
}
