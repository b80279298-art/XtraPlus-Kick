package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickParsers
import com.github.andreyasadchy.xtra.kick.player.KickHls
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KickParsersTest {

    private fun obj(text: String): JsonObject =
        KickApi.kickJson.parseToJsonElement(text).jsonObject

    @Test
    fun `parses private livestream item`() {
        val item = obj(
            """
            {"id":"livestream_ABC","viewers_count":79374,"thumbnail_url":"https://web.kick.com/api/v1/channels/669746/thumbnail.jpeg?height=720","started_at":"2026-12-17T18:47:46Z",
             "streamer":{"user":{"id":"user_1","username":"Westcol","profile_picture":"https://files.kick.com/a.webp","is_verified":true},
                         "channel":{"id":"channel_1","slug":"westcol"}},
             "metadata":{"title":"EN VIVO","language":"es","has_mature_content":false,
                         "category":{"id":"category_1","name":"Special Events","slug":"special-events","image_url":"https://files.kick.com/cat"}}}
            """.trimIndent(),
        )
        val stream = KickParsers.streamFromPrivate(item)
        assertNotNull(stream)
        assertEquals("westcol", stream!!.slug)
        assertEquals("Westcol", stream.username)
        assertEquals(79374, stream.viewers)
        assertEquals("special-events", stream.categorySlug)
        assertTrue(stream.isLive)
    }

    @Test
    fun `parses private category item`() {
        val item = obj(
            """{"id":"category_1","name":"Just Chatting","slug":"just-chatting","image_url":"https://files.kick.com/c.webp","viewers_count":352310,"directory":{"name":"IRL","slug":"irl"}}"""
        )
        val category = KickParsers.categoryFromPrivate(item)
        assertNotNull(category)
        assertEquals("just-chatting", category!!.slug)
        assertEquals(352310L, category.viewers)
        assertEquals("IRL", category.directoryName)
    }

    @Test
    fun `parses v2 channel with string followers and chatroom`() {
        val root = obj(
            """
            {"id":668,"slug":"xqc","followers_count":"2026329","verified":false,
             "playback_url":"https://example.playback.live-video.net/master.m3u8?token=x",
             "user":{"username":"xQc","profile_pic":"https://files.kick.com/p.webp","bio":"hi"},
             "chatroom":{"id":668,"chat_mode":"public","slow_mode":false,"followers_mode":true},
             "livestream":{"is_live":true,"session_title":"Live now","viewer_count":18575,"created_at":"2026-12-17T22:08:51Z",
               "thumbnail":{"src":"https://images.kick.com/t.webp"},
               "categories":[{"id":15,"name":"Just Chatting","slug":"just-chatting","banner":{"url":"https://files.kick.com/b.webp"}}]}}
            """.trimIndent(),
        )
        val channel = KickParsers.channel(root)
        assertNotNull(channel)
        assertEquals(668, channel!!.id)
        assertEquals(2026329L, channel.followers)
        assertEquals(18575, channel.viewers)
        assertEquals("just-chatting", channel.categorySlug)
        assertEquals(668, channel.chatroomId)
        assertTrue(channel.followersMode)
        assertTrue(channel.isLive)
    }

    @Test
    fun `offline channel has no live fields`() {
        val root = obj(
            """{"id":9,"slug":"offlineguy","followers_count":12,"user":{"username":"OfflineGuy"},"chatroom":{"id":9},"livestream":null}"""
        )
        val channel = KickParsers.channel(root)
        assertNotNull(channel)
        assertFalse(channel!!.isLive)
        assertEquals(9, channel.chatroomId)
    }

    @Test
    fun `chat message keeps only selected badges and emote tokens`() {
        val item = obj(
            """
            {"id":"m1","content":"hi [emote:5882722:BANG] there","type":"message","created_at":"2026-12-18T01:27:05+00:00",
             "sender":{"id":5,"username":"ragman","identity":{"color":"#75FD46","badges_v2":[
               {"name":"level","image_url":"https://files.kick.com/badge.png","selected":true},
               {"name":"hidden","image_url":"https://files.kick.com/hidden.png","selected":false}]}}}
            """.trimIndent(),
        )
        val message = KickParsers.chatMessage(item)
        assertNotNull(message)
        assertEquals("ragman", message!!.senderUsername)
        assertEquals(1, message.badges.size)
        val emotes = KickChatMessage.EMOTE_REGEX.findAll(message.content).toList()
        assertEquals(1, emotes.size)
        assertEquals("5882722", emotes[0].groupValues[1])
        assertEquals("BANG", emotes[0].groupValues[2])
    }
}

class KickHlsTest {

    @Test
    fun `parses IVS master variants`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=8556393,RESOLUTION=1920x1080,CODECS="avc1.64002A,mp4a.40.2",VIDEO="chunked",FRAME-RATE=60.000
            https://cdn.example.net/chunked/index.m3u8?token=abc
            #EXT-X-STREAM-INF:BANDWIDTH=3422999,RESOLUTION=1280x720,CODECS="avc1.4D401F,mp4a.40.2",VIDEO="720p60",FRAME-RATE=60.000
            https://cdn.example.net/720p60/index.m3u8?token=abc
            #EXT-X-STREAM-INF:BANDWIDTH=230000,RESOLUTION=284x160,CODECS="avc1.4D401F,mp4a.40.2",VIDEO="160p30",FRAME-RATE=30.000
            rel160/index.m3u8
        """.trimIndent()
        val qualities = KickHls.parseMasterPlaylist(master, "https://cdn.example.net/master.m3u8?token=abc")
        assertEquals(3, qualities.size)
        assertEquals("chunked", qualities[0].name)
        assertEquals(1080, qualities[0].resolution)
        assertEquals(60f, qualities[0].frameRate!!, 0.01f)
        assertEquals("720p60", qualities[1].name)
        assertEquals(160, qualities[2].resolution)
        assertEquals("https://cdn.example.net/rel160/index.m3u8", qualities[2].url)
    }

    @Test
    fun `empty playlist yields no qualities`() {
        assertTrue(KickHls.parseMasterPlaylist("#EXTM3U\n", "https://x.example.net/m.m3u8").isEmpty())
    }
}
