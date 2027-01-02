package com.musicdesk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class PhoneFoldersTest {
    private static final String LIST = "content://media/external/audio/media/";
    private static final String PICKED = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2F";
    private final PhoneFolders folders = new PhoneFolders();

    private static LibraryIndex.Song listed(int id, String path) { return new LibraryIndex.Song(LIST + id, "", "", 1, "", "", "", path); }

    private static LibraryIndex.Song picked(String name) { return new LibraryIndex.Song(PICKED + name, name, "", 1, name, "", ""); }

    @Test public void shortFilesAreCountedApart() {
        List<PhoneFolders.Audio> files = new ArrayList<>();
        files.add(new PhoneFolders.Audio(listed(1, "primary:Music/a.mp3").lasting(200_000), true));
        files.add(new PhoneFolders.Audio(listed(2, "primary:music/b.mp3").lasting(5_000), true));
        files.add(new PhoneFolders.Audio(listed(3, "primary:Music/Album/c.mp3").lasting(0), true));
        assertEquals(2, PhoneFolders.group(files).get(0).songs);
        PhoneFolders.Folder folder = PhoneFolders.group(files, 30_000).get(0);
        assertEquals(1, folder.songs);
        assertEquals(1, folder.brief);
        assertEquals("only what lies directly inside", 2, PhoneFolders.songsIn("primary:Music", files).size());
        assertEquals(1, PhoneFolders.songsIn("primary:Music/Album", files).size());
    }

    private static PhoneFolders.Audio audio(int id, String path) { return new PhoneFolders.Audio(listed(id, path), true); }

    private static PhoneFolders.Folder folder(String path) { return PhoneFolders.group(Collections.singletonList(audio(1, path + "/a.mp3"))).get(0); }

    private static List<String> uris(List<LibraryIndex.Song> songs) {
        List<String> uris = new ArrayList<>();
        for (LibraryIndex.Song song : songs) uris.add(song.uri);
        return uris;
    }

    @Test public void theSameFileHasTheSamePathEitherWay() {
        assertEquals("primary:Music/纸 飞机+1%.mp3", PhoneFolders.pathOfFile("/storage/emulated/0/Music/纸 飞机+1%.mp3"));
        assertEquals("primary:Music/纸 飞机+1%.mp3", PhoneFolders.pathOfDocument(PICKED + "%E7%BA%B8%20%E9%A3%9E%E6%9C%BA%2B1%25.mp3"));
        assertEquals("12AB-34CD:Songs/a.mp3", PhoneFolders.pathOfFile("/storage/12AB-34CD/Songs/a.mp3"));
        assertEquals("primary:Download/a.mp3", PhoneFolders.pathOfDocument(
                "content://com.android.providers.downloads.documents/tree/x/document/raw%3A%2Fstorage%2Femulated%2F0%2FDownload%2Fa.mp3"));
        assertEquals("", PhoneFolders.pathOfDocument("content://com.android.providers.downloads.documents/tree/x/document/msf%3A12"));
        assertEquals("", PhoneFolders.pathOfDocument("content://files/tree/x/document/broken%"));
        assertEquals("", PhoneFolders.pathOfFile("/data/other/a.mp3"));
        assertEquals("primary:", PhoneFolders.folderOf("primary:a.mp3"));
    }

    @Test public void recordingsAndChatFilesAreNotGuessedToBeMusic() {
        for (String path : Arrays.asList("primary:Recordings/Voice Recorder", "primary:Sounds", "primary:Ringtones", "primary:录音",
                "primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio", "primary:Music/Recordings", "primary:Sounds/CallRecord")) {
            assertFalse(path, PhoneFolders.looksLikeMusic(folder(path)));
        }
        for (String path : Arrays.asList("primary:Music/MusicDesk", "primary:Download/音乐", "primary:Music/Factory Records", "primary:Music/Soundscapes")) {
            assertTrue(path, PhoneFolders.looksLikeMusic(folder(path)));
        }
    }

    @Test public void aHiddenFolderAlsoHidesWhatIsMadeInsideItLater() {
        folders.choose(Collections.singletonMap("primary:Voice", false));
        assertTrue(folders.hides("primary:voice/2027"));
        assertFalse(folders.shows(folder("primary:Voice/2027")));
        assertFalse(folders.hides("primary:Voices"));
        folders.choose(Collections.singletonMap("primary:Voice/2027", true));
        assertTrue(folders.shows(folder("primary:Voice/2027")));
        assertTrue(folders.shows(folder("primary:Voice/2027/songs")));
        assertTrue(folders.hides("primary:Voice/2028"));
    }

    @Test public void hidingLooseFilesAtTheTopDoesNotHideNewFolders() {
        folders.choose(Collections.singletonMap("primary:", false));
        assertTrue(folders.hides("primary:"));
        assertTrue(folders.shows(folder("primary:New album")));
    }

    @Test public void choosingMusicOverridesTheGuess() {
        folders.choose(Collections.singletonMap("primary:Recordings", true));
        assertTrue(folders.shows(folder("primary:Recordings")));
        assertFalse("a new one inside is guessed again", folders.shows(folder("primary:Recordings/Calls")));
    }

    @Test public void songsOnlyCountAsGoneWhenTheirStorageIsThere() {
        List<LibraryIndex.Song> known = Arrays.asList(listed(1, "primary:Music/a.mp3"), listed(2, "primary:Music/b.mp3"), listed(3, "CARD:Music/c.mp3"));
        assertEquals(Collections.singletonList(LIST + 2), PhoneFolders.gone(known, Collections.singletonList(audio(1, "primary:Music/a.mp3"))));
        assertEquals(Collections.emptyList(), PhoneFolders.gone(known, Collections.emptyList()));
    }

    @Test public void oneFileShowsUpOnceAndKeepsTheAddressKnownFirst() {
        LibraryIndex index = new LibraryIndex();
        index.add(Collections.singletonList(picked("a.mp3")));
        index.add(Arrays.asList(listed(1, "primary:music/A.mp3"), listed(2, "primary:Music/b.mp3")));
        assertEquals(Arrays.asList(PICKED + "a.mp3", LIST + 2), uris(index.visible()));
        index.add(Collections.singletonList(picked("b.mp3")));
        assertEquals(Collections.emptyList(), index.visible(Collections.singletonList(picked("b.mp3"))));

        assertTrue(index.hide(PICKED + "a.mp3"));
        assertEquals("not replaced by its twin", Collections.singletonList(LIST + 2), uris(index.visible()));
        index.removeFolder(PICKED);
        assertEquals("restored as the one that is left", Collections.singletonList(LIST + 1), uris(index.unhide(Collections.singletonList(PICKED + "a.mp3"))));
    }

    @Test public void hiddenFoldersApplyOnlyWhileThePhonesListIsUsed() {
        LibraryIndex index = new LibraryIndex();
        index.add(Arrays.asList(picked("a.mp3"), picked("Voice%2Fb.mp3")));
        folders.choose(Collections.singletonMap("primary:Music/Voice", false));
        assertEquals(2, index.visible().size());
        index.useFolders(folders);
        assertEquals(Collections.singletonList(PICKED + "a.mp3"), uris(index.visible()));
        index.useFolders(null);
        assertEquals(2, index.visible().size());
    }

    @Test public void aFileIsOnlyInsideFoldersAboveIt() {
        org.junit.Assert.assertTrue(PhoneFolders.inside("primary:Music", "primary:music/Pop/a.mp3"));
        org.junit.Assert.assertTrue(PhoneFolders.inside("primary:", "primary:a.mp3"));
        org.junit.Assert.assertFalse(PhoneFolders.inside("primary:Music", "primary:Music 2/a.mp3"));
        org.junit.Assert.assertFalse(PhoneFolders.inside("primary:Music/Pop", "primary:Music/a.mp3"));
        org.junit.Assert.assertFalse(PhoneFolders.inside("1234-5678:", "primary:a.mp3"));
        org.junit.Assert.assertFalse(PhoneFolders.inside("", "primary:a.mp3"));
        org.junit.Assert.assertFalse(PhoneFolders.inside("primary:Music", ""));
    }
}
