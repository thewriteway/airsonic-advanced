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
package org.airsonic.player.controller;

import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.RandomSearchCriteria;
import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.domain.SmartPlaylistRule.Order;
import org.airsonic.player.domain.SmartPlaylistRule.Period;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PlayQueueService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SmartPlaylistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

@ExtendWith(MockitoExtension.class)
class RandomPlayQueueControllerTest {

    private static final String USER = "user";

    @Mock
    private PlayerService playerService;
    @Mock
    private SecurityService securityService;
    @Mock
    private PlayQueueService playQueueService;
    @Mock
    private MediaFolderService mediaFolderService;
    @Mock
    private SmartPlaylistService smartPlaylistService;
    @InjectMocks
    private RandomPlayQueueController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(securityService.getCurrentUsername(any())).thenReturn(USER);
    }

    private static MockHttpServletRequestBuilder form(String playCountComp) {
        return post("/randomPlayQueue.view")
                .param("size", "20").param("genre", "Rock").param("year", "1990 2000").param("songRating", "starred")
                .param("lastPlayedComp", "lt").param("lastPlayedValue", "6months")
                .param("albumRatingComp", "ge").param("albumRatingValue", "3")
                .param("playCountComp", playCountComp).param("playCountValue", "5")
                .param("musicFolderId", "4").param("format", "flac");
    }

    private RandomSearchCriteria queuedCriteria(MockHttpServletRequestBuilder request, boolean append, boolean radio) throws Exception {
        Player player = new Player();
        when(playerService.getPlayer(any(), any(), eq(USER))).thenReturn(player);
        ArgumentCaptor<RandomSearchCriteria> criteria = ArgumentCaptor.forClass(RandomSearchCriteria.class);

        mockMvc.perform(request).andExpect(redirectedUrl("mixes.view"));

        verify(playQueueService).addRandomCriteria(same(player), eq(append), criteria.capture(), eq(radio));
        verifyNoInteractions(smartPlaylistService);
        return criteria.getValue();
    }

    @Test
    void filtersAreSavedAsSmartPlaylist() throws Exception {
        SmartPlaylistRule rule = SmartPlaylistRule.builder(20).genre("Rock").years(1990, 2000).musicFolderId(4).starred(true)
                .albumRating(3, null).notPlayedWithin(Period.SIX_MONTHS).playCount(null, 4).format("flac")
                .addedWithin(Period.MONTH).artist("Beatles").minutes(null, 4).bitRate(320, null).order(Order.NEWEST).build();
        when(smartPlaylistService.create(USER, "Old rock", rule)).thenReturn(7);

        mockMvc.perform(form("lt").param("smartPlaylistName", " Old rock ")
                .param("addedWithin", "1month").param("artist", " Beatles ").param("lengthComp", "lt").param("lengthValue", "4")
                .param("bitRateComp", "ge").param("bitRateValue", "320").param("order", "newest"))
                .andExpect(redirectedUrl("playlist.view?id=7"));

        verifyNoInteractions(playQueueService);
    }

    @Test
    void filtersAreAppliedToTheQueue() throws Exception {
        when(mediaFolderService.getMusicFoldersForUser(USER, 4)).thenReturn(List.of());

        RandomSearchCriteria criteria = queuedCriteria(form("gt").param("addToPlaylist", "Add")
                .param("addedWithin", "1week").param("artist", "Beatles").param("lengthComp", "gt").param("lengthValue", "10")
                .param("bitRateComp", "lt").param("bitRateValue", "192").param("order", "newest"), true, false);

        assertEquals("Rock", criteria.getGenre());
        assertEquals(1990, criteria.getFromYear());
        assertEquals(2000, criteria.getToYear());
        assertEquals(3, criteria.getMinAlbumRating());
        assertNull(criteria.getMaxAlbumRating());
        assertEquals(6, criteria.getMinPlayCount());
        assertNull(criteria.getMaxPlayCount());
        assertNull(criteria.getMinLastPlayedDate());
        assertNotNull(criteria.getMaxLastPlayedDate());
        assertEquals("flac", criteria.getFormat());
        assertNotNull(criteria.getMinCreatedDate());
        assertEquals("Beatles", criteria.getArtist());
        assertEquals(10, criteria.getLongerThanMinutes());
        assertNull(criteria.getShorterThanMinutes());
        assertNull(criteria.getMinBitRate());
        assertEquals(191, criteria.getMaxBitRate());
        assertNull(criteria.getOrder(), "the queue is always shuffled");
    }

    @Test
    void anyMeansNoFilter() throws Exception {
        RandomSearchCriteria criteria = queuedCriteria(post("/randomPlayQueue.view")
                .param("size", "10").param("genre", "any").param("year", "any").param("songRating", "any")
                .param("lastPlayedComp", "lt").param("lastPlayedValue", "any")
                .param("albumRatingComp", "ge").param("albumRatingValue", "")
                .param("playCountComp", "lt").param("playCountValue", "")
                .param("musicFolderId", "-1").param("format", "any").param("addedWithin", "any").param("artist", " ")
                .param("lengthComp", "lt").param("lengthValue", "").param("bitRateComp", "ge").param("bitRateValue", "")
                .param("order", "any").param("autoRandom", "Radio"), false, true);

        verify(mediaFolderService).getMusicFoldersForUser(USER, null);
        assertNull(criteria.getGenre());
        assertNull(criteria.getFromYear());
        assertNull(criteria.getMinAlbumRating());
        assertNull(criteria.getMaxPlayCount());
        assertNull(criteria.getMaxLastPlayedDate());
        assertNull(criteria.getFormat());
        assertNull(criteria.getMinCreatedDate());
        assertNull(criteria.getArtist());
        assertNull(criteria.getLongerThanMinutes());
        assertNull(criteria.getShorterThanMinutes());
        assertNull(criteria.getMinBitRate());
        assertNull(criteria.getMaxBitRate());
        assertTrue(criteria.isShowStarredSongs());
        assertTrue(criteria.isShowUnstarredSongs());
    }
}
