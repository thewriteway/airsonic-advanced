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

import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.User;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UploadDirectoryResolverTest {

    /** The same as the default in {@link SettingsService}, which is private. */
    private static final String DEFAULT_PATTERN = "%{['USER_MUSIC_FOLDERS'][0]}/Incoming";
    private static final User USER = new User("testuser", null);

    @Mock
    private SettingsService settingsService;
    @Mock
    private MediaFolderService mediaFolderService;
    @InjectMocks
    private UploadDirectoryResolver resolver;

    @BeforeEach
    void setUp() {
        lenient().when(settingsService.buildSpelContext()).thenAnswer(invocation -> new HashMap<String, Object>());
        when(settingsService.resolveContextualString(any(), any())).thenCallRealMethod();
        when(settingsService.getUploadsFolder()).thenReturn(DEFAULT_PATTERN);
    }

    @Test
    void suggestsTheFirstMusicFolderOfTheUser() {
        Path folder = Path.of("music").toAbsolutePath();
        when(mediaFolderService.getMusicFoldersForUser("testuser"))
                .thenReturn(List.of(new MusicFolder(1, folder, "Music", MusicFolder.Type.MEDIA, true, Instant.now())));
        assertEquals(folder + "/Incoming", resolver.resolve(USER));
    }

    @Test
    void suggestsNothingWithoutMusicFolders() {
        when(mediaFolderService.getMusicFoldersForUser("testuser")).thenReturn(List.of());
        assertEquals("", resolver.resolve(USER));
    }

    @Test
    void suggestsNothingForInvalidPattern() {
        when(settingsService.getUploadsFolder()).thenReturn("%{[}/Incoming");
        assertEquals("", resolver.resolve(USER));
    }
}
