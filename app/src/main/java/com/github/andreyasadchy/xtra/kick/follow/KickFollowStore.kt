package com.github.andreyasadchy.xtra.kick.follow

import android.content.Context
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import org.json.JSONArray
import org.json.JSONObject

/** A followed Kick channel (display cache kept locally for instant lists). */
data class KickFollowedChannel(
    val slug: String,
    val username: String,
    val avatarUrl: String? = null,
)

/**
 * Kick follows, stored ONLY in this app's private preferences
 * (`kick_follows` file) — completely separate from Twitch follows, which
 * live in the app's Twitch database and are untouched by the Kick feature.
 */
object KickFollowStore {

    private const val PREFS = "kick_follows"
    private const val KEY = "channels_json"

    fun all(context: Context): List<KickFollowedChannel> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val obj = array.getJSONObject(index)
                KickFollowedChannel(
                    slug = obj.getString("slug"),
                    username = obj.optString("username").ifBlank { obj.getString("slug") },
                    avatarUrl = obj.optString("avatarUrl").takeIf { it.isNotBlank() },
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun isFollowing(context: Context, slug: String): Boolean =
        all(context).any { it.slug.equals(slug, ignoreCase = true) }

    /** Toggles the follow state; returns the new state (true = now following). */
    fun toggle(context: Context, channel: KickChannel): Boolean {
        val current = all(context).toMutableList()
        val existing = current.firstOrNull { it.slug.equals(channel.slug, ignoreCase = true) }
        return if (existing != null) {
            current.remove(existing)
            save(context, current)
            false
        } else {
            current += KickFollowedChannel(channel.slug, channel.username, channel.avatarUrl)
            save(context, current)
            true
        }
    }

    /** Refreshes the cached display data of an already-followed channel. */
    fun update(context: Context, channel: KickChannel) {
        val current = all(context).map { followed ->
            if (followed.slug.equals(channel.slug, ignoreCase = true)) {
                followed.copy(username = channel.username, avatarUrl = channel.avatarUrl ?: followed.avatarUrl)
            } else {
                followed
            }
        }
        save(context, current)
    }

    fun remove(context: Context, slug: String) =
        save(context, all(context).filterNot { it.slug.equals(slug, ignoreCase = true) })

    private fun save(context: Context, channels: List<KickFollowedChannel>) {
        val array = JSONArray()
        channels.forEach { channel ->
            array.put(JSONObject().apply {
                put("slug", channel.slug)
                put("username", channel.username)
                put("avatarUrl", channel.avatarUrl ?: "")
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, array.toString())
            .apply()
    }
}
