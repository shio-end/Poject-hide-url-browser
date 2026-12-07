package com.hideurl.browser;

import android.net.Uri;
import org.junit.Test;
import static org.junit.Assert.*;

public class MusicDestinationTest {
    @Test public void searchAndWebsiteInputUseDifferentDestinations() {
        Uri results = MusicPanel.musicDestination("ฝน & rain");
        assertEquals("www.google.com", results.getHost());
        assertEquals("ฝน & rain", results.getQueryParameter("q"));
        assertEquals("https://bandcamp.com", MusicPanel.musicDestination("bandcamp.com").toString());
        assertEquals("https://example.org/play?a=1", MusicPanel.musicDestination("https://example.org/play?a=1").toString());
        assertNull(MusicPanel.musicDestination("intent://player"));
        assertNull(MusicPanel.musicDestination("file:///sdcard/song"));
    }
}
