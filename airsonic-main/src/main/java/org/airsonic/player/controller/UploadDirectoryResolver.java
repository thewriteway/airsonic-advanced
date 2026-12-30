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
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.expression.ExpressionException;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Map;

/** Finds the folder that the upload form suggests to a user. */
@Component
public class UploadDirectoryResolver {

    private static final Logger LOG = LoggerFactory.getLogger(UploadDirectoryResolver.class);

    private final SettingsService settingsService;
    private final MediaFolderService mediaFolderService;

    public UploadDirectoryResolver(SettingsService settingsService, MediaFolderService mediaFolderService) {
        this.settingsService = settingsService;
        this.mediaFolderService = mediaFolderService;
    }

    /**
     * A pattern that can't be resolved for this user, such as the default one for a user without music
     * folders, leaves the field empty for the user to fill in.
     */
    String resolve(User user) {
        String pattern = settingsService.getUploadsFolder();
        try {
            return settingsService.resolveContextualString(pattern, () -> createContext(user));
        } catch (ExpressionException e) {
            LOG.warn("Could not resolve uploads folder pattern {} for user {}: {}", pattern, user.getUsername(), e.getMessage());
            return "";
        }
    }

    private Map<String, Object> createContext(User user) {
        Map<String, Object> context = settingsService.buildSpelContext();
        if (StringUtils.isNotEmpty(user.getUsername())) {
            context.put("USER_NAME", user.getUsername());
            context.put("USER_MUSIC_FOLDERS", mediaFolderService.getMusicFoldersForUser(user.getUsername()).stream()
                    .map(MusicFolder::getPath).map(Path::toString).toList());
        }
        return context;
    }
}
