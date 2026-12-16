package it.ron1n.tvos.wallpaper

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class RedditTest {
    @Test fun `tiene solo immagini orizzontali e non NSFW`() {
        val raw = """
            {"data":{"children":[
              {"data":{"url":"https://i.redd.it/a.jpg","preview":{"images":[{"source":{"url":"https://preview/a.jpg?x=1&amp;y=2","width":3840,"height":2160}}]}}},
              {"data":{"url":"https://i.redd.it/b.jpg","preview":{"images":[{"source":{"width":1080,"height":1920}}]}}},
              {"data":{"url":"https://i.redd.it/c.jpg","over_18":true}},
              {"data":{"url":"https://www.reddit.com/gallery/x","preview":{"images":[{"source":{"url":"https://preview/d.jpg?a=1&amp;b=2","width":2560,"height":1440}}]}}}
            ]}}
        """
        assertEquals(
            listOf("https://i.redd.it/a.jpg", "https://preview/d.jpg?a=1&b=2"),
            WallpaperRepository.parseRedditListing(Json.parseToJsonElement(raw)),
        )
    }
}
