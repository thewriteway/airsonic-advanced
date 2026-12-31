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
package org.airsonic.player.theme;

import org.airsonic.player.domain.Theme;
import org.airsonic.player.domain.UserSettings;
import org.airsonic.player.service.PersonalSettingsService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Settings may still name a theme that a later version removed, such as buuftheme. */
@ExtendWith(MockitoExtension.class)
public class ThemeServiceTest {

    private static final String REMOVED_THEME = "buuftheme";

    @Mock
    private SecurityService securityService;
    @Mock
    private SettingsService settingsService;
    @Mock
    private PersonalSettingsService personalSettingsService;
    @InjectMocks
    private ThemeService themeService;

    @BeforeEach
    public void setUp() {
        UserSettings userSettings = new UserSettings("user");
        userSettings.setThemeId(REMOVED_THEME);
        when(securityService.getCurrentUsername(any())).thenReturn("user");
        when(personalSettingsService.getUserSettings("user")).thenReturn(userSettings);
        when(settingsService.getAvailableThemes()).thenReturn(new Theme[] {new Theme("default", "Light"), new Theme("dark", "Dark")});
    }

    @Test
    public void removedUserThemeFallsBackToSystemTheme() {
        when(settingsService.getThemeId()).thenReturn("dark");
        assertEquals("dark", themeService.getCurrentTheme(new MockHttpServletRequest()));
    }

    @Test
    public void removedSystemThemeFallsBackToDefault() {
        when(settingsService.getThemeId()).thenReturn(REMOVED_THEME);
        assertEquals("default", themeService.getCurrentTheme(new MockHttpServletRequest()));
    }
}
