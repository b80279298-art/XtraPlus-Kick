package com.github.andreyasadchy.xtra.kick.player

import com.github.andreyasadchy.xtra.model.VideoQuality
import java.net.URI

/**
 * Parses a Kick (AWS IVS) HLS master playlist into the app's existing
 * [VideoQuality] model, so the existing player can offer the exact variants
 * the broadcast actually has — nothing invented.
 *
 * Variant names come from the playlist's own VIDEO attribute
 * ("chunked", "720p60", "480p30", …), the same naming the Twitch player uses.
 */
object KickHls {

    fun parseMasterPlaylist(text: String, baseUrl: String): List<VideoQuality> {
        val qualities = mutableListOf<VideoQuality>()
        val lines = text.lineSequence().map { it.trim() }.toList()
        for (index in lines.indices) {
            val line = lines[index]
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
            val uriLine = lines.getOrNull(index + 1)?.takeIf { it.isNotBlank() && !it.startsWith("#") } ?: continue
            val attrs = parseAttributes(line.substringAfter(':'))
            val resolution = attrs["RESOLUTION"]
            val height = resolution?.substringAfter('x')?.toIntOrNull()
            val frameRate = attrs["FRAME-RATE"]?.toFloatOrNull()
            val bitrate = (attrs["BANDWIDTH"] ?: attrs["AVERAGE-BANDWIDTH"])?.toIntOrNull()
            val name = attrs["VIDEO"]?.takeIf { it.isNotBlank() }
                ?: height?.let { h ->
                    val fps = frameRate?.toInt()
                    if (fps != null && fps > 0) "${h}p$fps" else "${h}p"
                }
                ?: "source"
            val url = resolve(baseUrl, uriLine)
            qualities += VideoQuality(
                name = name,
                resolution = height,
                frameRate = frameRate,
                bitrate = bitrate,
                codecs = attrs["CODECS"],
                url = url,
            )
        }
        return qualities.sortedByDescending { it.bitrate ?: 0 }
    }

    private fun parseAttributes(source: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < source.length) {
            val eq = source.indexOf('=', i)
            if (eq < 0) break
            val key = source.substring(i, eq).trim()
            var j = eq + 1
            val value: String
            if (j < source.length && source[j] == '"') {
                val endQuote = source.indexOf('"', j + 1)
                if (endQuote < 0) break
                value = source.substring(j + 1, endQuote)
                j = endQuote + 1
            } else {
                var end = source.indexOf(',', j)
                if (end < 0) end = source.length
                value = source.substring(j, end).trim()
                j = end
            }
            if (key.isNotEmpty()) out[key] = value
            val comma = source.indexOf(',', j)
            i = if (comma < 0) source.length else comma + 1
        }
        return out
    }

    private fun resolve(baseUrl: String, uri: String): String = try {
        URI(baseUrl).resolve(uri).toString()
    } catch (e: Exception) {
        uri
    }
}
