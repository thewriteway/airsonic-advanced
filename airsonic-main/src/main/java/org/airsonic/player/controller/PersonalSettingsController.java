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

 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.controller;

import org.airsonic.player.command.CredentialsManagementCommand.CredentialsCommand;
import org.airsonic.player.command.PersonalSettingsCommand;
import org.airsonic.player.domain.*;
import org.airsonic.player.domain.UserCredential.App;
import org.airsonic.player.service.PersonalSettingsService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpServletRequest;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static java.util.stream.Collectors.toMap;

/**
 * Controller for the page used to administrate per-user settings.
 *
 * @author Sindre Mehus
 */
@Controller
public class PersonalSettingsController {

    private static final String PREFERENCES = "personalSettings";
    private static final String COLUMNS = "columnSettings";
    private static final String SERVICES = "serviceSettings";
    private static final String PICTURE = "pictureSettings";
    private static final Set<App> SERVICE_APPS = EnumSet.of(App.LASTFM, App.LISTENBRAINZ, App.PODCASTINDEX);

    @Autowired
    private SettingsService settingsService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private PersonalSettingsService personalSettingsService;

    @ModelAttribute
    protected void formBackingObject(HttpServletRequest request,Model model) {
        PersonalSettingsCommand command = new PersonalSettingsCommand();

        User user = securityService.requireCurrentUser(request);
        UserSettings userSettings = personalSettingsService.getUserSettings(user.getUsername());

        command.setUser(user);
        command.setLocaleIndex("-1");
        command.setThemeIndex("-1");
        command.setAlbumLists(AlbumListType.values());
        command.setAlbumListId(userSettings.getDefaultAlbumList().getId());
        command.setAvatars(personalSettingsService.getSystemAvatars());
        command.setCustomAvatar(personalSettingsService.getCustomAvatar(user.getUsername()));
        command.setAvatarId(getAvatarId(userSettings));
        command.setPartyModeEnabled(userSettings.getPartyModeEnabled());
        command.setQueueFollowingSongs(userSettings.getQueueFollowingSongs());
        command.setShowNowPlayingEnabled(userSettings.getShowNowPlayingEnabled());
        command.setShowArtistInfoEnabled(userSettings.getShowArtistInfoEnabled());
        command.setNowPlayingAllowed(userSettings.getNowPlayingAllowed());
        command.setMainVisibility(userSettings.getMainVisibility());
        command.setPlaylistVisibility(userSettings.getPlaylistVisibility());
        command.setPlayqueueVisibility(userSettings.getPlayqueueVisibility());
        command.setFinalVersionNotificationEnabled(userSettings.getFinalVersionNotificationEnabled());
        command.setBetaVersionNotificationEnabled(userSettings.getBetaVersionNotificationEnabled());
        command.setSongNotificationEnabled(userSettings.getSongNotificationEnabled());
        command.setAutoHidePlayQueue(userSettings.getAutoHidePlayQueue());
        command.setKeyboardShortcutsEnabled(userSettings.getKeyboardShortcutsEnabled());
        command.setLastFmEnabled(userSettings.getLastFmEnabled());
        command.setListenBrainzEnabled(userSettings.getListenBrainzEnabled());
        command.setListenBrainzUrl(userSettings.getListenBrainzUrl());
        command.setPodcastIndexEnabled(userSettings.getPodcastIndexEnabled());
        command.setPodcastIndexUrl(userSettings.getPodcastIndexUrl());
        command.setPaginationSizeFiles(userSettings.getPaginationSizeFiles());
        command.setPaginationSizeFolders(userSettings.getPaginationSizeFolders());
        command.setPaginationSizePlaylist(userSettings.getPaginationSizePlaylist());
        command.setPaginationSizePlayqueue(userSettings.getPaginationSizePlayqueue());
        command.setPaginationSizeBookmarks(userSettings.getPaginationSizeBookmarks());
        command.setAutoBookmark(userSettings.getAutoBookmark());
        command.setAudioBookmarkFrequency(userSettings.getAudioBookmarkFrequency());
        command.setVideoBookmarkFrequency(userSettings.getVideoBookmarkFrequency());
        command.setSearchCount(userSettings.getSearchCount());

        Locale currentLocale = userSettings.getLocale();
        Locale[] locales = settingsService.getAvailableLocales();
        String[] localeStrings = new String[locales.length];
        for (int i = 0; i < locales.length; i++) {
            localeStrings[i] = locales[i].getDisplayName(locales[i]);
            if (locales[i].equals(currentLocale)) {
                command.setLocaleIndex(String.valueOf(i));
            }
        }
        command.setLocales(localeStrings);

        String currentThemeId = userSettings.getThemeId();
        Theme[] themes = settingsService.getAvailableThemes();
        command.setThemes(themes);
        for (int i = 0; i < themes.length; i++) {
            if (themes[i].getId().equals(currentThemeId)) {
                command.setThemeIndex(String.valueOf(i));
                break;
            }
        }

        model.addAttribute("command", command);

        Map<App, UserCredential> thirdPartyCreds = securityService.getDecodableCredsForApps(user.getUsername(), SERVICE_APPS.toArray(App[]::new));

        model.addAttribute("serviceApps", SERVICE_APPS.stream().collect(toMap(App::name, app -> app)));
        model.addAttribute("serviceLogins", thirdPartyCreds.values().stream()
                .collect(toMap(c -> c.getApp().name(), c -> StringUtils.defaultString(c.getAppUsername()))));
    }

    @GetMapping({"/personalSettings", "/personalSettings.view"})
    protected String displayPreferences() {
        return PREFERENCES;
    }

    @GetMapping({"/columnSettings", "/columnSettings.view"})
    protected String displayColumns() {
        return COLUMNS;
    }

    @GetMapping({"/serviceSettings", "/serviceSettings.view"})
    protected String displayServices() {
        return SERVICES;
    }

    @GetMapping({"/pictureSettings", "/pictureSettings.view"})
    protected String displayPicture() {
        return PICTURE;
    }

    @PostMapping({"/personalSettings", "/personalSettings.view"})
    protected String savePreferences(@ModelAttribute("command") PersonalSettingsCommand command, HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        return save(command, request, redirectAttributes, PREFERENCES);
    }

    @PostMapping({"/columnSettings", "/columnSettings.view"})
    protected String saveColumns(@ModelAttribute("command") PersonalSettingsCommand command, HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        return save(command, request, redirectAttributes, COLUMNS);
    }

    @PostMapping({"/serviceSettings", "/serviceSettings.view"})
    protected String saveServices(@ModelAttribute("command") PersonalSettingsCommand command, HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        return save(command, request, redirectAttributes, SERVICES);
    }

    @PostMapping({"/pictureSettings", "/pictureSettings.view"})
    protected String savePicture(@ModelAttribute("command") PersonalSettingsCommand command, HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        return save(command, request, redirectAttributes, PICTURE);
    }

    /** Stores the login for a connected service. The newest login is the one in use, so this also changes it. */
    @PostMapping("/serviceSettings/login")
    protected String saveServiceLogin(@RequestParam("app") App app,
            @RequestParam(name = "username", required = false) String username,
            @RequestParam(name = "credential", required = false) String credential,
            @RequestParam(name = "confirmCredential", required = false) String confirmCredential,
            HttpServletRequest request, RedirectAttributes redirectAttributes) {
        String error = null;
        if (!SERVICE_APPS.contains(app)) {
            error = "servicesettings.unknownservice";
        } else if (app.getUsernameRequired() && StringUtils.isBlank(username)) {
            error = "usersettings.nousername";
        } else if (StringUtils.isBlank(credential)) {
            error = "usersettings.nopassword";
        } else if (!credential.equals(confirmCredential)) {
            error = "usersettings.wrongpassword";
        }

        if (error == null) {
            CredentialsCommand login = new CredentialsCommand();
            login.setApp(app);
            login.setUsername(username);
            login.setCredential(credential);
            // the service needs the password itself, so it can't be stored as a hash
            login.setEncoder(securityService.getPreferredPasswordEncoder(false));
            redirectAttributes.addFlashAttribute("settings_toast",
                    securityService.createCredential(securityService.getCurrentUsername(request), login, "Created by user"));
        } else {
            redirectAttributes.addFlashAttribute("loginError", error);
            redirectAttributes.addFlashAttribute("loginApp", app);
        }
        return "redirect:/serviceSettings.view";
    }

    /** The command starts out with the current settings, so those that the submitted page doesn't show are kept. */
    private String save(PersonalSettingsCommand command, HttpServletRequest request, RedirectAttributes redirectAttributes, String page) {

        int localeIndex = Integer.parseInt(command.getLocaleIndex());
        Locale locale = null;
        if (localeIndex != -1) {
            locale = settingsService.getAvailableLocales()[localeIndex];
        }

        int themeIndex = Integer.parseInt(command.getThemeIndex());
        String themeId = null;
        if (themeIndex != -1) {
            themeId = settingsService.getAvailableThemes()[themeIndex].getId();
        }

        personalSettingsService.updateByCommand(securityService.getCurrentUsername(request), locale, themeId, command);

        // nothing outside the services page shows the connected services
        redirectAttributes.addFlashAttribute("settings_reload", !SERVICES.equals(page));
        redirectAttributes.addFlashAttribute("settings_toast", true);

        return "redirect:/" + page + ".view";
    }

    private int getAvatarId(UserSettings userSettings) {
        AvatarScheme avatarScheme = userSettings.getAvatarScheme();
        return avatarScheme == AvatarScheme.SYSTEM ? userSettings.getSystemAvatarId() : avatarScheme.getCode();
    }
}
