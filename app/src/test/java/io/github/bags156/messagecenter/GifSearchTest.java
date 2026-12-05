package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class GifSearchTest {
    private static final String ANSWER = "{\"data\":["
        + "{\"id\":\"abc1\",\"title\":\"Happy Dance\",\"images\":{"
        + "\"fixed_width\":{\"url\":\"https://media.giphy.com/media/abc1/200w.gif\",\"webp\":\"https://media.giphy.com/media/abc1/200w.webp\",\"width\":\"200\",\"height\":\"150\",\"size\":\"480000\"},"
        + "\"downsized\":{\"url\":\"https://media.giphy.com/media/abc1/giphy-downsized.gif\",\"size\":\"1800000\"},"
        + "\"original\":{\"url\":\"https://media.giphy.com/media/abc1/giphy.gif\",\"size\":\"6000000\"}}},"
        + "{\"id\":\"nope\",\"images\":{}},"                                                         // nothing to show: skipped
        + "{\"id\":\"http\",\"images\":{\"fixed_width\":{\"url\":\"http://insecure/200w.gif\"},\"downsized\":{\"url\":\"http://insecure/d.gif\"}}}" // not https: skipped
        + "],\"meta\":{\"status\":200}}";

    @Test public void rcsGetsTheLargerGif() throws Exception {
        List<GifSearch.Gif> gifs = GifSearch.parse(ANSWER, false);
        assertEquals(1, gifs.size());
        GifSearch.Gif g = gifs.get(0);
        assertEquals("abc1", g.id);
        assertEquals("Happy Dance", g.title);
        assertEquals("https://media.giphy.com/media/abc1/200w.webp", g.preview);   // the grid plays the small webp
        assertEquals("https://media.giphy.com/media/abc1/giphy-downsized.gif", g.send); // under 2 MB for RCS
        assertEquals(200, g.width);
    }
    @Test public void textChatsGetTheSmallOne() throws Exception {
        GifSearch.Gif g = GifSearch.parse(ANSWER, true).get(0);
        assertEquals("https://media.giphy.com/media/abc1/200w.gif", g.send);       // 200 px wide for SMS/MMS
        assertEquals(480000, g.sendSize);
    }
    @Test public void emptyAnswers() throws Exception {
        assertTrue(GifSearch.parse("{\"data\":[]}", false).isEmpty());
        assertTrue(GifSearch.parse("{}", false).isEmpty());
    }
}
