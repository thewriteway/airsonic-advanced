/*
 * This file is part of Airsonic.
 *
 *  Airsonic is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  Airsonic is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with Airsonic.  If not, see <http://www.gnu.org/licenses/>.
 *
 *  Copyright 2015 (C) Sindre Mehus
 */

package org.airsonic.player.service;

import org.airsonic.player.domain.Playlist;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.xml.ws.WebServiceContext;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SonosServiceTest {

    @Test
    public void testParsePlaylistIndices() {
        SonosService sonosService = new SonosService();
        assertEquals("[]", sonosService.parsePlaylistIndices("").toString());
        assertEquals("[999]", sonosService.parsePlaylistIndices("999").toString());
        assertEquals("[1, 2, 3]", sonosService.parsePlaylistIndices("1,2,3").toString());
        assertEquals("[1, 2, 3]", sonosService.parsePlaylistIndices("2,1,3").toString());
        assertEquals("[1, 2, 4, 5, 6, 7]", sonosService.parsePlaylistIndices("1,2,4-7").toString());
        assertEquals("[11, 12, 15, 20, 21, 22]", sonosService.parsePlaylistIndices("11-12,15,20-22").toString());
    }

    @Test
    public void testSongsOfSmartPlaylistsAreNotChanged() {
        Playlist playlist = new Playlist();
        playlist.setId(7);
        playlist.setUsername("user");
        PlaylistService playlistService = mock(PlaylistService.class);
        when(playlistService.getPlaylist(7)).thenReturn(playlist);
        when(playlistService.isWriteAllowed(playlist, "user")).thenReturn(true);
        lenient().when(playlistService.getFilesInPlaylist(7)).thenReturn(List.of());
        WebServiceContext context = mock(WebServiceContext.class);
        Principal principal = () -> "user";
        when(context.getUserPrincipal()).thenReturn(principal);
        SonosService sonosService = new SonosService();
        ReflectionTestUtils.setField(sonosService, "playlistService", playlistService);
        ReflectionTestUtils.setField(sonosService, "context", context);

        playlist.setSmartRule("{}");
        sonosService.addToContainer("1", "playlist:7", -1, null);
        sonosService.reorderContainer("playlist:7", "", 0, null);
        sonosService.removeFromContainer("playlist:7", "0", null);
        verify(playlistService, never()).setFilesInPlaylist(anyInt(), any());

        playlist.setSmartRule(null);
        sonosService.removeFromContainer("playlist:7", "0", null);
        verify(playlistService).setFilesInPlaylist(7, List.of());
    }
}