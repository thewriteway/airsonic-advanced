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

 Copyright 2024 (C) Y.Tory
 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.controller;

import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.UserSettings;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PersonalSettingsService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.PlaylistService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SmartPlaylistService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.HashMap;
import java.util.Map;

/**
 * Controller for the playlist page.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/playlist", "/playlist.view"})
public class PlaylistController {

    private final SecurityService securityService;
    private final PlaylistService playlistService;
    private final PersonalSettingsService personalSettingsService;
    private final PlayerService playerService;
    private final SmartPlaylistService smartPlaylistService;
    private final MediaFolderService mediaFolderService;

    public PlaylistController(SecurityService securityService, PlaylistService playlistService,
            PersonalSettingsService personalSettingsService, PlayerService playerService,
            SmartPlaylistService smartPlaylistService, MediaFolderService mediaFolderService) {
        this.securityService = securityService;
        this.playlistService = playlistService;
        this.personalSettingsService = personalSettingsService;
        this.playerService = playerService;
        this.smartPlaylistService = smartPlaylistService;
        this.mediaFolderService = mediaFolderService;
    }

    @GetMapping
    public ModelAndView get(@RequestParam(name = "id", required = true) Integer id, HttpServletRequest request, HttpServletResponse response) throws Exception {
        Map<String, Object> map = new HashMap<>();

        User user = securityService.getCurrentUser(request);
        String username = user.getUsername();
        UserSettings userSettings = personalSettingsService.getUserSettings(username);
        Player player = playerService.getPlayer(request, response, username);
        Playlist playlist = playlistService.getPlaylist(id);
        if (playlist == null) {
            return new ModelAndView(new RedirectView("notFound"));
        }
        if (!playlistService.isReadAllowed(playlist, username)) {
            return new ModelAndView(new RedirectView("accessDenied"));
        }

        map.put("playlist", playlist);
        map.put("user", user);
        map.put("player", player);
        map.put("visibility", userSettings.getPlaylistVisibility());
        boolean editAllowed = username.equals(playlist.getUsername()) || securityService.isAdmin(username);
        map.put("editAllowed", editAllowed);
        map.put("songsEditAllowed", editAllowed && !playlist.isSmart());
        if (editAllowed) {
            // not for other users, who may not know of the music folder it names
            smartPlaylistService.getRule(playlist).ifPresent(rule -> {
                map.put("smartRule", rule);
                map.put("smartRuleFolder", getFolderName(rule.musicFolderId()));
            });
        }
        map.put("partyMode", userSettings.getPartyModeEnabled());
        map.put("initialPaginationSize", userSettings.getPaginationSizePlaylist());

        return new ModelAndView("playlist","model",map);
    }

    private String getFolderName(Integer musicFolderId) {
        if (musicFolderId == null) {
            return null;
        }
        MusicFolder folder = mediaFolderService.getMusicFolderById(musicFolderId, true, true);
        return folder == null ? "?" : folder.getName();
    }




}
