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

import org.airsonic.player.command.SmartPlaylistForm;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PlaylistService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SmartPlaylistService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import jakarta.servlet.http.HttpServletRequest;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/**
 * The page to change the rule of a smart playlist.
 */
@Controller
@RequestMapping({"/smartPlaylist", "/smartPlaylist.view"})
public class SmartPlaylistController {

    private static final int DEFAULT_SIZE = 20;

    private final SecurityService securityService;
    private final PlaylistService playlistService;
    private final SmartPlaylistService smartPlaylistService;
    private final MediaFolderService mediaFolderService;
    private final MediaFileService mediaFileService;

    public SmartPlaylistController(SecurityService securityService, PlaylistService playlistService,
            SmartPlaylistService smartPlaylistService, MediaFolderService mediaFolderService, MediaFileService mediaFileService) {
        this.securityService = securityService;
        this.playlistService = playlistService;
        this.smartPlaylistService = smartPlaylistService;
        this.mediaFolderService = mediaFolderService;
        this.mediaFileService = mediaFileService;
    }

    @GetMapping
    public String edit(@RequestParam("id") int id, HttpServletRequest request, Model model) {
        Playlist playlist = playlistService.getPlaylist(id);
        String refusal = getRefusal(playlist, request);
        if (refusal != null) {
            return refusal;
        }
        // a rule that can't be read can be replaced here
        SmartPlaylistRule rule = smartPlaylistService.getRule(playlist).orElseGet(() -> SmartPlaylistRule.builder(DEFAULT_SIZE).build());
        // for values the fields don't offer, such as the years of a decade
        Map<String, String> labels = new HashMap<>();
        labels.put("year", rule.describeYears());
        if (rule.musicFolderId() != null) {
            MusicFolder folder = mediaFolderService.getMusicFolderById(rule.musicFolderId(), true, true);
            labels.put("musicFolderId", folder == null ? "?" : folder.getName());
        }

        Map<String, Object> map = new HashMap<>();
        map.put("playlist", playlist);
        map.put("values", SmartPlaylistForm.valuesOf(rule));
        map.put("labels", labels);
        map.put("genres", mediaFileService.getGenres(false));
        map.put("currentYear", LocalDate.now(ZoneId.systemDefault()).getYear());
        // the songs are picked from the folders of the owner, also if an administrator changes the rule
        map.put("musicFolders", mediaFolderService.getMusicFoldersForUser(playlist.getUsername()));
        model.addAttribute("model", map);
        return "smartPlaylist";
    }

    @PostMapping
    public String save(@RequestParam("id") int id, @ModelAttribute SmartPlaylistForm form, HttpServletRequest request) {
        String refusal = getRefusal(playlistService.getPlaylist(id), request);
        if (refusal != null) {
            return refusal;
        }
        smartPlaylistService.update(id, form.toRule().build());
        return "redirect:playlist.view?id=" + id;
    }

    /** Where to send users who may not change the rule of the playlist, or null if they may. */
    private String getRefusal(Playlist playlist, HttpServletRequest request) {
        if (playlist == null) {
            return "redirect:notFound";
        }
        String username = securityService.getCurrentUsername(request);
        boolean allowed = playlist.isSmart()
                && (playlistService.isWriteAllowed(playlist, username) || securityService.isAdmin(username));
        return allowed ? null : "redirect:accessDenied";
    }
}
