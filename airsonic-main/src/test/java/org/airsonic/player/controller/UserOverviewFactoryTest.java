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

import org.airsonic.player.controller.UserOverviewFactory.UserOverview;
import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.UserCredential;
import org.airsonic.player.repository.PlaylistRepository;
import org.airsonic.player.repository.ShareRepository;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserOverviewFactoryTest {

    private static final User USER = new User("listener", null);

    @Mock
    private SecurityService securityService;
    @Mock
    private PlayerService playerService;
    @Mock
    private PlaylistRepository playlistRepository;
    @Mock
    private ShareRepository shareRepository;
    @InjectMocks
    private UserOverviewFactory factory;

    private static LocalDate yearsAgo(int years) {
        return LocalDate.now().minusYears(years);
    }

    private static Instant instant(LocalDate date) {
        return date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant();
    }

    private void credentials(UserCredential... credentials) {
        when(securityService.getCredentials(eq("listener"), any(UserCredential.App[].class))).thenReturn(List.of(credentials));
    }

    private static UserCredential credential(LocalDate created, String comment) {
        UserCredential credential = new UserCredential(USER, "listener", "secret", "noop", UserCredential.App.AIRSONIC, comment);
        credential.setCreated(instant(created));
        return credential;
    }

    @Test
    void firstPasswordTellsWhenTheUserWasCreated() {
        credentials(credential(yearsAgo(1), "Created by user"),
                credential(yearsAgo(3), SecurityService.NEW_USER_CRED_COMMENT + " | Migrated to nonlegacy by admin"));
        UserOverview overview = factory.create(USER, Locale.ENGLISH);
        assertEquals(yearsAgo(3), overview.since());
        assertTrue(overview.sinceExact());
        assertEquals(3, overview.age().getYears());
    }

    @Test
    void olderPlaylistMakesTheDateAnEstimate() {
        credentials(credential(yearsAgo(1), SecurityService.NEW_USER_CRED_COMMENT));
        Playlist playlist = new Playlist();
        playlist.setCreated(instant(yearsAgo(5)));
        when(playlistRepository.findByUsername("listener")).thenReturn(List.of(playlist));
        UserOverview overview = factory.create(USER, Locale.ENGLISH);
        assertEquals(yearsAgo(5), overview.since());
        assertFalse(overview.sinceExact());
        assertEquals(1, overview.playlists());
    }

    @Test
    void otherPasswordsOnlyGiveAnEstimate() {
        credentials(credential(yearsAgo(2), "Created by admin"));
        assertFalse(factory.create(USER, Locale.ENGLISH).sinceExact());
    }

    @Test
    void lastPlayedIgnoresPlayersThatNeverPlayed() {
        credentials();
        Player old = new Player();
        old.setType("browser");
        old.setLastSeen(instant(yearsAgo(2)));
        Player recent = new Player();
        recent.setType("browser");
        recent.setLastSeen(instant(yearsAgo(1)));
        Player unused = new Player();
        unused.setLastSeen(Instant.now());
        when(playerService.getPlayersForUser("listener")).thenReturn(List.of(old, recent, unused));
        UserOverview overview = factory.create(USER, Locale.ENGLISH);
        assertEquals(instant(yearsAgo(1)), overview.lastPlayed());
        assertEquals(3, overview.players());
        assertNull(overview.since());
        assertNull(overview.age());
    }
}
