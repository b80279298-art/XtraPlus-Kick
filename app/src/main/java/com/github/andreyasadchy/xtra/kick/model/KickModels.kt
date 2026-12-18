package com.github.andreyasadchy.xtra.kick.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Kick domain models. Parsed leniently from the website/private JSON Kick itself
 * serves to kick.com (verified live 2026-12-17; see docs/KICK_INTEGRATION.md).
 * Numbers may arrive as JSON numbers or strings (e.g. followers_count), so every
 * accessor tolerates both.
 */

data class KickStream(
    val streamId: String? = null,
    val slug: String,
    val username: String,
    val avatarUrl: String? = null,
    val title: String? = null,
    val categoryName: String? = null,
    val categorySlug: String? = null,
    val categoryImageUrl: String? = null,
    val viewers: Int = 0,
    val thumbnailUrl: String? = null,
    val startedAt: String? = null,
    val isLive: Boolean = true,
)

data class KickChannel(
    /** Numeric website id (channel + chatroom id space). */
    val id: Int,
    val slug: String,
    val username: String,
    val avatarUrl: String? = null,
    val bio: String? = null,
    val followers: Long? = null,
    val verified: Boolean = false,
    val isLive: Boolean = false,
    val title: String? = null,
    val categoryName: String? = null,
    val categorySlug: String? = null,
    val categoryImageUrl: String? = null,
    val viewers: Int = 0,
    val thumbnailUrl: String? = null,
    val startedAt: String? = null,
    /** Signed HLS master URL. A credential: never log, never persist. */
    val playbackUrl: String? = null,
    val chatroomId: Int = id,
    val followersMode: Boolean = false,
    val slowMode: Boolean = false,
)

data class KickCategory(
    val id: String,
    val slug: String,
    val name: String,
    val imageUrl: String? = null,
    val viewers: Long = 0,
    val directoryName: String? = null,
)

data class KickBadge(
    val name: String? = null,
    val imageUrl: String? = null,
)

data class KickChatMessage(
    val id: String,
    val content: String,
    val type: String? = null,
    val createdAt: String? = null,
    val senderUsername: String? = null,
    val senderColor: String? = null,
    val badges: List<KickBadge> = emptyList(),
    /** True for system-ish lines we synthesize locally (host, reconnect notices). */
    val system: Boolean = false,
) {
    companion object {
        /** Kick inline emote token: `[emote:<numeric id>:<name>]`. */
        val EMOTE_REGEX = Regex("""\[emote:(\d+):([^\]]+)\]""")

        fun system(text: String) = KickChatMessage(id = "sys-${System.nanoTime()}", content = text, system = true)
    }
}

data class KickPage<T>(val items: List<T>, val nextCursor: String?)

// ---- lenient JSON helpers (unit-tested, no Android dependencies) ----

fun JsonObject?.str(key: String): String? =
    (this?.get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

fun JsonObject?.int(key: String): Int? {
    val p = this?.get(key) as? JsonPrimitive ?: return null
    return p.intOrNull ?: p.contentOrNull?.toIntOrNull() ?: p.doubleOrNull?.toInt()
}

fun JsonObject?.long(key: String): Long? {
    val p = this?.get(key) as? JsonPrimitive ?: return null
    return p.longOrNull ?: p.contentOrNull?.replace(",", "")?.toLongOrNull() ?: p.doubleOrNull?.toLong()
}

fun JsonObject?.bool(key: String): Boolean? =
    (this?.get(key) as? JsonPrimitive)?.booleanOrNull

fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

fun JsonObject?.arr(key: String): JsonArray? = this?.get(key) as? JsonArray

fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

/** First usable image URL from the shapes Kick uses: a bare string, or {src|url|responsive}. */
fun imageUrlOf(element: JsonElement?): String? = when (element) {
    is JsonPrimitive -> element.contentOrNull?.takeIf { it.startsWith("http") }
    is JsonObject -> element.str("src") ?: element.str("url") ?: element.str("image_url")
        ?: element.str("responsive")?.substringBefore(',')?.substringBefore(' ')
    else -> null
}

/** Unwrap {"status":…, "data": {…}} envelopes when present; otherwise the object itself. */
fun JsonObject.unwrapped(): JsonObject = obj("data") ?: this

object KickParsers {

    /** One item of GET api.kick.com/private/v1/livestreams -> data.livestreams[]. */
    fun streamFromPrivate(item: JsonObject): KickStream? {
        val streamer = item.obj("streamer") ?: return null
        val user = streamer.obj("user")
        val channel = streamer.obj("channel")
        val slug = channel.str("slug") ?: user.str("username") ?: return null
        val meta = item.obj("metadata")
        val category = meta?.obj("category")
        return KickStream(
            streamId = item.str("id"),
            slug = slug,
            username = user.str("username") ?: slug,
            avatarUrl = user.str("profile_picture"),
            title = meta.str("title"),
            categoryName = category.str("name"),
            categorySlug = category.str("slug"),
            categoryImageUrl = category.str("image_url"),
            viewers = item.int("viewers_count") ?: item.int("viewer_count") ?: 0,
            thumbnailUrl = item.str("thumbnail_url"),
            startedAt = item.str("started_at"),
            isLive = true,
        )
    }

    /** One item of GET api.kick.com/private/v1/categories -> data.categories[]. */
    fun categoryFromPrivate(item: JsonObject): KickCategory? {
        val slug = item.str("slug") ?: return null
        return KickCategory(
            id = item.str("id") ?: slug,
            slug = slug,
            name = item.str("name") ?: slug,
            imageUrl = imageUrlOf(item["image_url"]) ?: imageUrlOf(item["banner"]),
            viewers = item.long("viewers_count") ?: item.long("viewers") ?: 0,
            directoryName = item.obj("directory")?.str("name"),
        )
    }

    /** One item of GET kick.com/api/v1/categories/top (numeric ids, banner{src}). */
    fun categoryFromTop(item: JsonObject): KickCategory? {
        val slug = item.str("slug") ?: return null
        return KickCategory(
            id = item.int("id")?.toString() ?: item.str("id") ?: slug,
            slug = slug,
            name = item.str("name") ?: slug,
            imageUrl = imageUrlOf(item["banner"]),
            viewers = item.long("viewers") ?: item.long("viewers_count") ?: 0,
            directoryName = item.obj("category")?.str("name"),
        )
    }

    /**
     * GET kick.com/api/v2/channels/{slug} (top level, wrapped or not).
     * [fallbackLivestream] is the parsed /livestream endpoint, used when this
     * payload carries no livestream object but the channel is actually live.
     */
    fun channel(root: JsonObject, fallbackLivestream: JsonObject? = null): KickChannel? {
        val data = root.unwrapped()
        val id = data.int("id") ?: return null
        val slug = data.str("slug") ?: return null
        val user = data.obj("user")
        val chatroom = data.obj("chatroom")
        val live = data.obj("livestream") ?: fallbackLivestream
        val liveCategory = live?.obj("category") ?: live?.arr("categories")?.firstOrNull()?.asObj()
        val catBanner = liveCategory?.let { imageUrlOf(it["banner"]) }
        return KickChannel(
            id = id,
            slug = slug,
            username = user.str("username") ?: slug,
            avatarUrl = user.str("profile_pic") ?: user.str("profile_picture"),
            bio = user.str("bio"),
            followers = data.long("followers_count") ?: data.long("followersCount"),
            verified = data.bool("verified") ?: false,
            isLive = live?.bool("is_live") ?: (live != null),
            title = live?.str("session_title") ?: live?.str("title"),
            categoryName = liveCategory?.str("name"),
            categorySlug = liveCategory?.str("slug"),
            categoryImageUrl = catBanner ?: liveCategory?.str("image_url"),
            viewers = live?.int("viewer_count") ?: live?.int("viewers") ?: 0,
            thumbnailUrl = live?.let { imageUrlOf(it["thumbnail"]) } ?: live?.str("thumbnail_url"),
            startedAt = live?.str("created_at") ?: live?.str("start_time") ?: live?.str("started_at"),
            playbackUrl = data.str("playback_url") ?: live?.str("playback_url"),
            chatroomId = chatroom?.int("id") ?: id,
            followersMode = chatroom?.bool("followers_mode") ?: false,
            slowMode = chatroom?.bool("slow_mode") ?: false,
        )
    }

    /** GET kick.com/api/v2/channels/{channelId}/messages -> data.messages[], and WS ChatMessageEvent data. */
    fun chatMessage(item: JsonObject, system: Boolean = false): KickChatMessage? {
        val id = item.str("id") ?: return null
        val sender = item.obj("sender")
        val identity = sender?.obj("identity")
        val badges = identity?.arr("badges_v2").orEmpty()
            .mapNotNull { it.asObj() }
            .filter { (it.bool("selected") ?: true) }
            .map { KickBadge(name = it.str("name"), imageUrl = it.str("image_url")) }
        return KickChatMessage(
            id = id,
            content = item.str("content") ?: "",
            type = item.str("type"),
            createdAt = item.str("created_at"),
            senderUsername = sender?.str("username") ?: sender?.str("slug"),
            senderColor = identity?.str("color"),
            badges = badges,
            system = system,
        )
    }
}
