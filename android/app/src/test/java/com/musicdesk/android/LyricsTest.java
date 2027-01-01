package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class LyricsTest {
    /** The page passes the same samples in tests/test_lyrics_samples.js. */
    @Test public void linesAreTheSameAsInThePage() throws Exception {
        String name = null;
        List<String> text = new ArrayList<>(), shown = new ArrayList<>();
        int samples = 0;
        List<String> file = new ArrayList<>(Files.readAllLines(Paths.get("../../tests/lyrics_samples.txt"), StandardCharsets.UTF_8));
        file.add("= end");
        for (String line : file) {
            if (line.startsWith("= ")) {
                if (name != null) {
                    assertEquals(name, shown, shownBy(new Lyrics(String.join("\n", text))));
                    samples++;
                }
                name = line.substring(2);
                text.clear();
                shown.clear();
            } else if (line.startsWith("<")) text.add(unescape(line.length() < 2 ? "" : line.substring(2)));
            else if (line.startsWith("> ")) shown.add(line.substring(2));
        }
        assertTrue(samples >= 11);
    }

    private static String unescape(String text) {
        for (String code : new String[]{"3000", "FEFF", "00A0"}) text = text.replace("\\u" + code, "" + (char) Integer.parseInt(code, 16));
        return text.replace("\\r", "\r").replace("\\t", "\t");
    }

    private static List<String> shownBy(Lyrics lyrics) {
        List<String> lines = new ArrayList<>();
        for (Lyrics.Line line : lyrics.lines) {
            double seconds = Math.round(line.time * 1000) / 1000.0;
            String time = !lyrics.timed ? "-" : seconds == (long) seconds ? "" + (long) seconds : "" + seconds;
            lines.add(time + "|" + line.text + (line.translations.isEmpty() ? "" : "|" + String.join("|", line.translations)));
        }
        return lines;
    }

    @Test public void findsTheLineBeingSung() {
        Lyrics lyrics = new Lyrics("[00:02.00]a\n[00:04.00]b\n[00:04.00]B");
        assertEquals(-1, lyrics.at(1.9));
        assertEquals(0, lyrics.at(2));
        assertEquals(0, lyrics.at(3.99));
        assertEquals(1, lyrics.at(400));
        assertEquals(0.5, lyrics.untilNext(1.5), 1e-9);
        assertEquals(-1, lyrics.untilNext(4), 0);
        assertTrue(lyrics.translated());
    }

    @Test public void lyricsWithoutTimesAreNotFollowed() {
        Lyrics lyrics = new Lyrics("a\nb");
        assertFalse(lyrics.timed);
        assertEquals(-1, lyrics.at(10));
        assertEquals(-1, lyrics.untilNext(10), 0);
        assertFalse(lyrics.translated());
    }

    @Test public void editedSongsAreReadAgain() {
        assertFalse(SongLyrics.key("content://x/1", 5).equals(SongLyrics.key("content://x/1", 6)));
    }
}
