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

import org.airsonic.player.domain.Playlist;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.PlaylistService;
import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Apps may rename or share a smart playlist, but not change the songs its rule picks. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SubsonicRESTControllerSmartPlaylistTest {

    private static final String USER = "user";

    @Mock
    private SecurityService securityService;
    @Mock
    private PlayerService playerService;
    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private PlaylistService playlistService;
    @Spy
    private JAXBWriter jaxbWriter = new JAXBWriter();
    @InjectMocks
    private SubsonicRESTController controller;

    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeEach
    void setUp() {
        Playlist playlist = new Playlist();
        playlist.setId(7);
        playlist.setUsername(USER);
        playlist.setSmartRule("{}");
        when(securityService.getCurrentUsername(any())).thenReturn(USER);
        when(playlistService.getPlaylist(7)).thenReturn(playlist);
        when(playlistService.isWriteAllowed(playlist, USER)).thenReturn(true);
        request.setParameter("playlistId", "7");
        request.setParameter("name", "Renamed");
    }

    private void assertRefused() throws Exception {
        assertTrue(response.getContentAsString().contains("smart playlist"), response.getContentAsString());
        verify(playlistService, never()).setFilesInPlaylist(anyInt(), any());
        verify(playlistService, never()).updatePlaylist(any(), any(), any(), any());
    }

    @Test
    void songsCannotBeReplaced() throws Exception {
        request.setParameter("songId", "1");
        controller.createPlaylist(request, response);
        assertRefused();
    }

    @Test
    void songsCannotBeAdded() throws Exception {
        request.setParameter("songIdToAdd", "1");
        controller.updatePlaylist(request, response);
        assertRefused();
    }

    @Test
    void songsCannotBeRemoved() throws Exception {
        request.setParameter("songIndexToRemove", "0");
        controller.updatePlaylist(request, response);
        assertRefused();
    }

    @Test
    void theNameCanBeChanged() throws Exception {
        controller.updatePlaylist(request, response);

        assertFalse(response.getContentAsString().contains("error"), response.getContentAsString());
        verify(playlistService).updatePlaylist(7, "Renamed", null, null);
    }
}
