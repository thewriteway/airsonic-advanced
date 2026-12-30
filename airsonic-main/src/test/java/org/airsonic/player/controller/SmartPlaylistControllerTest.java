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

import org.airsonic.player.domain.Genre;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.domain.SmartPlaylistRule.Order;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PlaylistService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SmartPlaylistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ExtendWith(MockitoExtension.class)
class SmartPlaylistControllerTest {

    private static final String USER = "user";

    @Mock
    private SecurityService securityService;
    @Mock
    private PlaylistService playlistService;
    @Mock
    private SmartPlaylistService smartPlaylistService;
    @Mock
    private MediaFolderService mediaFolderService;
    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private MusicFolder folder;
    @InjectMocks
    private SmartPlaylistController controller;

    private MockMvc mockMvc;
    private Playlist playlist;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        playlist = new Playlist();
        playlist.setId(7);
        playlist.setUsername("owner");
        playlist.setSmartRule("{}");
        lenient().when(securityService.getCurrentUsername(any())).thenReturn(USER);
        lenient().when(playlistService.getPlaylist(7)).thenReturn(playlist);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> editPage() throws Exception {
        return (Map<String, Object>) mockMvc.perform(get("/smartPlaylist.view").param("id", "7"))
                .andExpect(status().isOk()).andExpect(view().name("smartPlaylist"))
                .andReturn().getModelAndView().getModel().get("model");
    }

    @Test
    void theFormShowsTheRuleAndTheFoldersOfTheOwner() throws Exception {
        when(securityService.isAdmin(USER)).thenReturn(true);
        SmartPlaylistRule rule = SmartPlaylistRule.builder(50).years(1990, 1999).musicFolderId(4).build();
        when(smartPlaylistService.getRule(playlist)).thenReturn(Optional.of(rule));
        when(mediaFolderService.getMusicFoldersForUser("owner")).thenReturn(List.of(folder));
        List<Genre> genres = List.of(new Genre("Rock", 5, 1));
        when(mediaFileService.getTopGenres()).thenReturn(genres);

        Map<String, Object> model = editPage();

        assertEquals(Map.of("size", "50", "year", "1990 1999", "musicFolderId", "4"), model.get("values"));
        assertEquals(Map.of("year", "1990 \u2013 1999", "musicFolderId", "?"), model.get("labels"));
        assertEquals(List.of(folder), model.get("musicFolders"));
        assertEquals(genres, model.get("genres"));
    }

    @Test
    void thePageOpensInsideTheShell() {
        assertTrue(ShellPages.isPage("/smartPlaylist.view?id=7"));
    }

    @Test
    void anUnreadableRuleCanBeReplaced() throws Exception {
        when(playlistService.isWriteAllowed(playlist, USER)).thenReturn(true);
        when(smartPlaylistService.getRule(playlist)).thenReturn(Optional.empty());

        assertEquals(Map.of("size", "20"), editPage().get("values"));
    }

    @Test
    void theNewRuleIsSaved() throws Exception {
        when(playlistService.isWriteAllowed(playlist, USER)).thenReturn(true);

        mockMvc.perform(post("/smartPlaylist.view").param("id", "7").param("size", "30").param("genre", "Jazz").param("year", "any")
                .param("playCountComp", "lt").param("playCountValue", "").param("musicFolderId", "-1").param("order", "newest"))
                .andExpect(redirectedUrl("playlist.view?id=7"));

        verify(smartPlaylistService).update(7, SmartPlaylistRule.builder(30).genre("Jazz").order(Order.NEWEST).build());
    }

    private void assertRefused(int id, String target) throws Exception {
        mockMvc.perform(get("/smartPlaylist").param("id", String.valueOf(id))).andExpect(redirectedUrl(target));
        mockMvc.perform(post("/smartPlaylist").param("id", String.valueOf(id)).param("size", "10")).andExpect(redirectedUrl(target));
        verify(smartPlaylistService, never()).update(anyInt(), any());
    }

    @Test
    void playlistsOfOtherUsersAreRefused() throws Exception {
        assertRefused(7, "accessDenied");
    }

    @Test
    void normalPlaylistsAreRefused() throws Exception {
        lenient().when(playlistService.isWriteAllowed(playlist, USER)).thenReturn(true);
        playlist.setSmartRule(null);

        assertRefused(7, "accessDenied");
    }

    @Test
    void missingPlaylistsAreRefused() throws Exception {
        assertRefused(8, "notFound");
    }
}
