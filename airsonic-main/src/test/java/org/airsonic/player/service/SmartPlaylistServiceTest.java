/*
 This file is part of Airsonic.

 Airsonic is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 Airsonic is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.

 You should have received a copy of the GNU General Public License
 along with Airsonic.  If not, see <http://www.gnu.org/licenses/>.

 Copyright 2026 (C) Airsonic Authors
 */
package org.airsonic.player.service;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.RandomSearchCriteria;
import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.domain.SmartPlaylistRule.Order;
import org.airsonic.player.domain.SmartPlaylistRule.Period;
import org.airsonic.player.domain.SmartPlaylistTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SmartPlaylistServiceTest {

    private static final String OWNER = "owner";
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
    private static final String RULE_JSON = "{\"size\":10,\"starred\":true,\"lastPlayed\":\"SIX_MONTHS\",\"musicFolderId\":3}";

    @Mock
    private PlaylistService playlistService;
    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private MediaFolderService mediaFolderService;
    @Mock
    private TaskSchedulingService taskService;
    @Mock
    private MusicFolder folder;

    private SmartPlaylistService service;

    @BeforeEach
    void setUp() {
        service = new SmartPlaylistService(playlistService, mediaFileService, mediaFolderService, taskService,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Playlist playlist(int id, String rule, Instant refreshed) {
        Playlist playlist = new Playlist();
        playlist.setId(id);
        playlist.setUsername(OWNER);
        playlist.setSmartRule(rule);
        playlist.setSmartRefreshed(refreshed);
        return playlist;
    }

    @Test
    void createStoresTheRuleAndPicksSongs() {
        SmartPlaylistRule rule = SmartPlaylistRule.builder(20).genre("Rock").years(1990, 2000).starred(false).albumRating(2, 5)
                .playedWithin(Period.WEEK).playCount(1, 9).format("flac").addedWithin(Period.MONTH).artist("Beatles").minutes(1, 9)
                .bitRate(128, 320).order(Order.NEWEST).build();
        ArgumentCaptor<Playlist> created = ArgumentCaptor.forClass(Playlist.class);
        when(playlistService.createPlaylist(created.capture())).thenAnswer(invocation -> {
            Playlist playlist = invocation.getArgument(0);
            playlist.setId(7);
            return playlist;
        });
        when(playlistService.getPlaylist(7)).thenAnswer(invocation -> created.getValue());
        when(mediaFolderService.getMusicFoldersForUser(OWNER, null)).thenReturn(List.of(folder));
        List<MediaFile> songs = List.of(new MediaFile());
        when(mediaFileService.getRandomSongs(any(), eq(OWNER))).thenReturn(songs);

        assertEquals(7, service.create(OWNER, "Rock week", rule));

        assertEquals("Rock week", created.getValue().getName());
        assertEquals(OWNER, created.getValue().getUsername());
        assertFalse(created.getValue().getShared());
        assertEquals(Optional.of(rule), service.getRule(created.getValue()));
        verify(playlistService).setSmartPlaylistFiles(7, songs, true, NOW);
    }

    @ParameterizedTest
    @CsvSource({"NEVER_PLAYED, , Never played", "DECADE, 1990, 1990s"})
    void templatesAreCreatedWithTheirName(SmartPlaylistTemplate template, Integer decade, String name) {
        ArgumentCaptor<Playlist> created = ArgumentCaptor.forClass(Playlist.class);
        when(playlistService.createPlaylist(created.capture())).thenAnswer(invocation -> {
            Playlist playlist = invocation.getArgument(0);
            playlist.setId(7);
            return playlist;
        });

        assertEquals(7, service.create(OWNER, template, decade, Locale.ENGLISH));

        assertEquals(name, created.getValue().getName());
        assertEquals(template.toRule(decade), service.getRule(created.getValue()).orElseThrow());
    }

    @Test
    void updateStoresTheLimitedRuleAndPicksSongsByIt() {
        // the playlist still has the old rule, as if it was read before the change
        when(playlistService.getPlaylist(7)).thenReturn(playlist(7, RULE_JSON, null));
        when(mediaFolderService.getMusicFoldersForUser(OWNER, null)).thenReturn(List.of(folder));
        ArgumentCaptor<RandomSearchCriteria> criteria = ArgumentCaptor.forClass(RandomSearchCriteria.class);
        when(mediaFileService.getRandomSongs(criteria.capture(), eq(OWNER))).thenReturn(List.of());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);

        service.update(7, SmartPlaylistRule.builder(1000).genre("Jazz").order(Order.NEWEST).build());

        verify(playlistService).setSmartRule(eq(7), json.capture());
        assertEquals(SmartPlaylistRule.builder(100).genre("Jazz").order(Order.NEWEST).build(),
                service.getRule(playlist(7, json.getValue(), null)).orElseThrow());
        assertEquals("Jazz", criteria.getValue().getGenre());
        assertEquals(100, criteria.getValue().getCount());
        verify(playlistService).setSmartPlaylistFiles(7, List.of(), true, NOW);
    }

    @Test
    void refreshEvaluatesTheRuleForTheOwner() {
        Playlist playlist = playlist(7, RULE_JSON, null);
        playlist.setShared(true);
        when(playlistService.getPlaylist(7)).thenReturn(playlist);
        when(mediaFolderService.getMusicFoldersForUser(OWNER, 3)).thenReturn(List.of(folder));
        ArgumentCaptor<RandomSearchCriteria> criteria = ArgumentCaptor.forClass(RandomSearchCriteria.class);
        when(mediaFileService.getRandomSongs(criteria.capture(), eq(OWNER))).thenReturn(List.of());
        when(playlistService.setSmartPlaylistFiles(7, List.of(), false, NOW)).thenReturn(true);

        assertTrue(service.refresh(7));

        assertEquals(10, criteria.getValue().getCount());
        assertEquals(List.of(folder), criteria.getValue().getMusicFolders());
        assertFalse(criteria.getValue().isShowUnstarredSongs());
        assertTrue(criteria.getValue().getMaxLastPlayedDate().isBefore(NOW));
        verify(playlistService).broadcastFileChange(7, true, true);
    }

    @ParameterizedTest
    @CsvSource({"1000000, 100", "100, 100", "0, 1", "-5, 1"})
    void theNumberOfSongsIsLimited(int size, int expected) {
        ArgumentCaptor<Playlist> created = ArgumentCaptor.forClass(Playlist.class);
        when(playlistService.createPlaylist(created.capture())).thenAnswer(invocation -> {
            Playlist playlist = invocation.getArgument(0);
            playlist.setId(7);
            return playlist;
        });

        service.create(OWNER, "Large", SmartPlaylistRule.builder(size).build());

        assertEquals(expected, service.getRule(created.getValue()).orElseThrow().size());

        // a stored rule is limited as well
        when(playlistService.getPlaylist(7)).thenReturn(playlist(7, "{\"size\":" + size + "}", null));
        when(mediaFolderService.getMusicFoldersForUser(OWNER, null)).thenReturn(List.of(folder));
        ArgumentCaptor<RandomSearchCriteria> criteria = ArgumentCaptor.forClass(RandomSearchCriteria.class);
        when(mediaFileService.getRandomSongs(criteria.capture(), eq(OWNER))).thenReturn(List.of());
        service.refresh(7);
        assertEquals(expected, criteria.getValue().getCount());
    }

    @Test
    void unchangedSongsAreNotBroadcast() {
        when(playlistService.getPlaylist(7)).thenReturn(playlist(7, RULE_JSON, null));
        when(mediaFolderService.getMusicFoldersForUser(OWNER, 3)).thenReturn(List.of(folder));

        assertFalse(service.refresh(7));

        verify(playlistService).setSmartPlaylistFiles(7, List.of(), false, NOW);
        verify(playlistService, never()).broadcastFileChange(anyInt(), anyBoolean(), anyBoolean());
    }

    @Test
    void songsAreKeptWhileNoMusicFolderIsAvailable() {
        when(playlistService.getPlaylist(7)).thenReturn(playlist(7, RULE_JSON, null));
        when(mediaFolderService.getMusicFoldersForUser(OWNER, 3)).thenReturn(List.of());

        assertFalse(service.refresh(7));

        verify(playlistService, never()).setSmartPlaylistFiles(anyInt(), any(), anyBoolean(), any());
    }

    @Test
    void normalMissingAndUnreadablePlaylistsAreLeftAlone() {
        when(playlistService.getPlaylist(1)).thenReturn(playlist(1, null, null));
        when(playlistService.getPlaylist(2)).thenReturn(null);
        when(playlistService.getPlaylist(3)).thenReturn(playlist(3, "not json", null));

        assertFalse(service.refresh(1));
        assertFalse(service.refresh(2));
        assertFalse(service.refresh(3));

        verify(playlistService, never()).setSmartPlaylistFiles(anyInt(), any(), anyBoolean(), any());
        verifyNoInteractions(mediaFileService);
    }

    @Test
    void rulesOfNewerVersionsCanBeRead() {
        Playlist playlist = playlist(7, "{\"size\":10,\"someNewFilter\":\"x\"}", null);

        assertEquals(10, service.getRule(playlist).orElseThrow().size());
    }

    @Test
    void playlistsAreRefreshedOncePerDayAndFailuresDoNotStopTheOthers() {
        Playlist failing = playlist(1, RULE_JSON, null);
        Playlist yesterday = playlist(2, RULE_JSON, Instant.parse("2026-12-26T23:59:00Z"));
        Playlist today = playlist(3, RULE_JSON, Instant.parse("2026-12-27T00:01:00Z"));
        when(playlistService.getSmartPlaylists()).thenReturn(List.of(failing, yesterday, today));
        when(playlistService.getPlaylist(1)).thenThrow(new IllegalStateException("test"));
        when(playlistService.getPlaylist(2)).thenReturn(yesterday);
        when(mediaFolderService.getMusicFoldersForUser(OWNER, 3)).thenReturn(List.of(folder));

        service.refreshDue();

        verify(playlistService).setSmartPlaylistFiles(eq(2), any(), eq(false), eq(NOW));
        verify(playlistService, never()).getPlaylist(3);
    }
}
