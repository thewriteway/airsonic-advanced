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

import org.airsonic.player.domain.User;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import jakarta.servlet.http.HttpServletRequest;

/** Tells the settings pages which rows of tabs the user may open: their own settings, those of the server or both. */
@ControllerAdvice(assignableTypes = {PersonalSettingsController.class, PlayerSettingsController.class,
    CredentialsManagementController.class, MusicFolderSettingsController.class,
    UserSettingsController.class, TranscodingSettingsController.class, NetworkSettingsController.class,
    GeneralSettingsController.class, DatabaseSettingsController.class})
public class SettingsNavigationAdvice {

    @ModelAttribute
    public void addPermissions(HttpServletRequest request, Model model) {
        model.addAttribute("settingsAllowed", request.isUserInRole(User.Role.SETTINGS.name()));
        model.addAttribute("serverSettingsAllowed", request.isUserInRole(User.Role.ADMIN.name()));
    }
}
