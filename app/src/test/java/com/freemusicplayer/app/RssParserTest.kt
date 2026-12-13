package com.freemusicplayer.app

import com.freemusicplayer.app.data.model.TrackKind
import com.freemusicplayer.app.data.remote.RssParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RssParserTest {
    private val feed = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:content="http://purl.org/rss/1.0/modules/content/">
  <channel>
    <title>Test &amp; Show</title>
    <itunes:author>Jane Host</itunes:author>
    <description><![CDATA[<p>A show about <b>things</b>.</p>]]></description>
    <image><url>https://example.com/img.jpg</url><title>ignored image title</title></image>
    <itunes:image href="https://example.com/itunes.jpg"/>
    <item>
      <title>Episode 2</title>
      <guid isPermaLink="false">ep-2</guid>
      <pubDate>Tue, 08 Dec 2026 10:00:00 +0000</pubDate>
      <itunes:duration>1:02:03</itunes:duration>
      <enclosure url="https://example.com/ep2.mp3" length="123" type="audio/mpeg"/>
      <content:encoded><![CDATA[<p>Notes &amp; links<br/>line two</p>]]></content:encoded>
    </item>
    <item>
      <title>Episode 1</title>
      <pubDate>Mon, 07 Dec 2026 10:00:00 GMT</pubDate>
      <itunes:duration>754</itunes:duration>
      <itunes:image href="https://example.com/ep1.jpg"/>
      <enclosure url="https://example.com/ep1.m4a" type="audio/x-m4a"/>
    </item>
    <item><title>Blog post without audio</title></item>
  </channel>
</rss>"""

    @Test fun parsesRss() {
        val f = RssParser.parse("https://example.com/feed.xml", feed.byteInputStream())
        assertEquals("Test & Show", f.podcast.title)
        assertEquals("Jane Host", f.podcast.author)
        assertEquals("https://example.com/itunes.jpg", f.podcast.artworkUrl)
        assertEquals("A show about things.", f.podcast.description)
        assertEquals(2, f.episodes.size)
        val e2 = f.episodes[0]
        assertEquals("Episode 2", e2.title)
        assertEquals("https://example.com/ep2.mp3", e2.streamUrl)
        assertEquals(3_723_000L, e2.durationMs)
        assertEquals(TrackKind.EPISODE, e2.kind)
        assertEquals("Notes & links\nline two", e2.description)
        assertTrue(e2.publishedAt > f.episodes[1].publishedAt)
        val e1 = f.episodes[1]
        assertEquals(754_000L, e1.durationMs)
        assertEquals("https://example.com/ep1.jpg", e1.artworkUrl)
        // Stable ids: guid when present, otherwise the enclosure URL.
        assertEquals(RssParser.episodeId("https://example.com/feed.xml", "ep-2"), e2.mediaId)
        assertEquals(RssParser.episodeId("https://example.com/feed.xml", "https://example.com/ep1.m4a"), e1.mediaId)
    }

    @Test(expected = java.io.IOException::class)
    fun rejectsHtml() {
        RssParser.parse("https://example.com", "<html><body><p>hi</p></body></html>".byteInputStream())
    }
}
