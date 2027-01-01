package com.musicdesk.android;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppSettingsTest {
    @Test public void onlyTheSharedSettingsLeaveThePage() {
        assertTrue(AppSettings.accepts("musicdesk-favorites", "[]"));
        assertTrue(AppSettings.accepts("musicdesk-recent-days", "7"));
        assertFalse(AppSettings.accepts("musicdesk-api-config", "{}"));
        assertFalse(AppSettings.accepts("anything", "1"));
        assertFalse(AppSettings.accepts("musicdesk-favorites", null));
    }

    @Test public void thereIsRoomForALibraryFullOfFavorites() {
        StringBuilder favorites = new StringBuilder();
        for (int song = 0; song < LibraryScan.MAX_SONGS; song++) favorites.append(String.format("%-400s", song));
        assertTrue(AppSettings.accepts("musicdesk-favorites", favorites.toString()));
    }
}
