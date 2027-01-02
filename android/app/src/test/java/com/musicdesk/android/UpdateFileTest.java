package com.musicdesk.android;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class UpdateFileTest {
    private static final String URL = "https://github.com/shengpeiyap/music_downloader/releases/download/v9/app.apk";
    /** SHA-256 of "abc". */
    private static final String DIGEST = "sha256:BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD";
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static ByteArrayInputStream data(String text) { return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)); }
    private static UpdateFile abc() { return UpdateFile.of("app.apk", URL, 3, DIGEST); }

    @Test public void onlyThisProjectsPackagesWithAChecksumAreOffered() {
        assertNotNull(abc());
        assertNull(UpdateFile.of("app.zip", URL, 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", "https://github.com/someone/else/releases/download/v9/app.apk", 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", URL.replace("v9", "../../../../else"), 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", URL.replace("https", "http"), 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", URL, 3, ""));
        assertNull(UpdateFile.of("app.apk", URL, 0, DIGEST));
        assertNull(UpdateFile.of("app.apk", URL, Long.MAX_VALUE, DIGEST));
    }

    @Test public void updatesGoOnAfterTheProjectIsRenamed() {
        String renamed = URL.replace("music_downloader", "MusicDesk");
        assertNotNull(UpdateFile.of("app.apk", renamed, 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", renamed.replace("shengpeiyap", "someone"), 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", renamed.replace("MusicDesk", "MusicDesk-copy"), 3, DIGEST));
        assertNull(UpdateFile.of("app.apk", renamed.replace("v9", "../../../../else"), 3, DIGEST));
    }

    @Test public void onlyGitHubMayAnswerTheDownload() {
        assertTrue(UpdateFile.trusted("https://release-assets.githubusercontent.com/a?b=c"));
        assertTrue(UpdateFile.trusted(URL));
        assertFalse(UpdateFile.trusted("http://release-assets.githubusercontent.com/a"));
        assertFalse(UpdateFile.trusted("https://githubusercontent.com.example.org/a"));
        assertFalse(UpdateFile.trusted("https://evilgithubusercontent.com/a"));
        assertFalse(UpdateFile.trusted("not an address"));
    }

    @Test public void onlyAHigherVersionIsNewer() {
        assertTrue(UpdateFile.newer("v0.5.0", "0.4.9"));
        assertTrue(UpdateFile.newer("v0.10.0", "0.9.0"));
        assertTrue(UpdateFile.newer("v0.4.1", "0.4.0-debug"));
        assertTrue(UpdateFile.newer("v1.0.1", "1.0"));
        assertFalse(UpdateFile.newer("v0.4.0", "0.4.0"));
        assertFalse(UpdateFile.newer("v0.4", "0.4.0-debug"));
        assertFalse(UpdateFile.newer("v0.3.9", "0.4.0"));
        assertFalse(UpdateFile.newer("", "0.4.0"));
        assertFalse(UpdateFile.newer("v0.5.0", "unknown"));
    }

    @Test public void aCompleteDownloadIsKeptAndRecognisedLater() throws IOException {
        File target = new File(temp.getRoot(), "app.apk");
        int[] last = {0};
        assertTrue(abc().save(data("abc"), target, percent -> { last[0] = percent; return true; }));
        assertEquals(100, last[0]);
        assertTrue(abc().matches(target));
        Files.write(target.toPath(), new byte[]{1, 2, 3});
        assertFalse(abc().matches(target));
        assertFalse(abc().matches(new File(temp.getRoot(), "missing")));
    }

    @Test public void aWrongDownloadLeavesNothing() {
        for (String wrong : new String[]{"abd", "ab", "abcd"}) {
            File target = new File(temp.getRoot(), "app.apk");
            assertThrows(IOException.class, () -> abc().save(data(wrong), target, percent -> true));
            assertEquals(0, temp.getRoot().list().length);
        }
    }

    @Test public void aStoppedDownloadLeavesNothingAndIsNoError() throws IOException {
        assertFalse(abc().save(data("abc"), new File(temp.getRoot(), "app.apk"), percent -> false));
        assertEquals(0, temp.getRoot().list().length);
    }
}
