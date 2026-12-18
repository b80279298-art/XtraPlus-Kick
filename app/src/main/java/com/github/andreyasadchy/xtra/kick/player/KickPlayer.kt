package com.github.andreyasadchy.xtra.kick.player

import android.content.Context
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickChannel
import com.github.andreyasadchy.xtra.kick.model.KickStream
import com.github.andreyasadchy.xtra.model.VideoQuality
import com.github.andreyasadchy.xtra.model.ui.Video
import com.github.andreyasadchy.xtra.ui.main.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Adapter from Kick to the Xtra player — WITHOUT touching any Twitch file.
 *
 * How it works: MainActivity.startVideo(video, offset, qualities) already has a
 * generic path (used today for DVR direct-quality playback) where a Video with
 * id == null and a qualities JSON is handed to ExoPlayerService, which plays
 * the given HLS URLs directly (buildVodHlsMediaSource) in the SAME
 * ExoPlayerFragment / controls / quality dialog / PiP / background service /
 * fullscreen used for Twitch. Kick only has to resolve a fresh playback URL,
 * parse its master playlist into VideoQuality entries, and call that path.
 *
 * The Video.channelId is a KickPlaybackKey ("kick:<id>:<chatroomId>:<slug>") so
 * saved playback state can never be confused with a Twitch channel, no Twitch
 * token/session is involved, and the player can reopen the Kick live chat.
 */
object KickPlayer {

    private val json = Json { ignoreUnknownKeys = true }

    sealed interface Result {
        data object Started : Result
        data class Failed(val message: String) : Result
    }

    /** Play a live Kick stream card. */
    suspend fun play(context: Context, stream: KickStream): Result = try {
        val channel = KickApi().channel(stream.slug)
        play(context, channel)
    } catch (e: Exception) {
        Result.Failed(e.message ?: "Could not open this Kick stream")
    }

    /** Play a Kick channel (must be live). */
    suspend fun play(context: Context, channel: KickChannel): Result {
        if (!channel.isLive) return Result.Failed("This channel is offline")
        val playbackUrl = channel.playbackUrl
            ?: return Result.Failed("Kick did not provide a playback URL for this stream")
        val master = try {
            KickApi().fetchText(playbackUrl)
        } catch (e: Exception) {
            return Result.Failed(e.message ?: "Could not load the stream playlist")
        }
        val qualities = KickHls.parseMasterPlaylist(master, playbackUrl)
        if (qualities.isEmpty()) return Result.Failed("No playable video variants in the Kick playlist")
        return startWithQualities(context, channel, qualities)
    }

    /** Builds the generic Video handed to the existing player (pure; unit-tested). */
    fun videoFor(channel: KickChannel): Video = Video(
        id = null,
        channelId = KickPlaybackKey.of(channel),
        // No Twitch login: the Twitch chat/profile machinery must stay out of Kick playback.
        channelLogin = null,
        channelName = channel.username,
        channelImageURL = channel.avatarUrl,
        gameId = null,
        gameSlug = channel.categorySlug,
        gameName = channel.categoryName,
        title = channel.title,
        thumbnailURL = channel.thumbnailUrl,
        createdAt = channel.startedAt,
    )

    fun qualitiesJson(qualities: List<VideoQuality>): String {
        val array = buildJsonArray {
            qualities.forEach { add(json.encodeToJsonElement(it)) }
        }
        return array.toString()
    }

    private suspend fun startWithQualities(
        context: Context,
        channel: KickChannel,
        qualities: List<VideoQuality>,
    ): Result = withContext(Dispatchers.Main) {
        val activity = context as? MainActivity
            ?: return@withContext Result.Failed("Player is only available inside Xtra")
        activity.startVideo(videoFor(channel), 0, qualities = qualitiesJson(qualities))
        Result.Started
    }
}
