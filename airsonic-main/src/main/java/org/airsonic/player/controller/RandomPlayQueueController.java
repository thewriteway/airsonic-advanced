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

import org.airsonic.player.command.SmartPlaylistForm;
import org.airsonic.player.domain.*;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PlayQueueService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SmartPlaylistService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.time.Instant;
import java.util.*;

/**
 * Controller for creating a random play queue, or a smart playlist with the same filters.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/randomPlayQueue.view", "/randomPlayQueue"})
public class RandomPlayQueueController {

    private final PlayerService playerService;
    private final SecurityService securityService;
    private final PlayQueueService playQueueService;
    private final MediaFolderService mediaFolderService;
    private final SmartPlaylistService smartPlaylistService;

    public RandomPlayQueueController(PlayerService playerService, SecurityService securityService,
            PlayQueueService playQueueService, MediaFolderService mediaFolderService,
            SmartPlaylistService smartPlaylistService) {
        this.playerService = playerService;
        this.securityService = securityService;
        this.playQueueService = playQueueService;
        this.mediaFolderService = mediaFolderService;
        this.smartPlaylistService = smartPlaylistService;
    }

    @PostMapping
    protected String handleRandomPlayQueue(
            ModelMap model,
            HttpServletRequest request,
            HttpServletResponse response,
            @ModelAttribute SmartPlaylistForm form,
            @RequestParam(value = "autoRandom", required = false) String autoRandom,
            @RequestParam(value = "smartPlaylistName", required = false) String smartPlaylistName
    ) throws Exception {
        String username = securityService.getCurrentUsername(request);

        // Do we save the filters or use them now? Only a playlist has an order, the queue is always shuffled.
        if (StringUtils.isNotBlank(smartPlaylistName)) {
            return "redirect:playlist.view?id=" + smartPlaylistService.create(username, smartPlaylistName.trim(), form.toRule().build());
        }

        // Do we add to the current playqueue or do we replace it?
        boolean shouldAddToPlaylist = request.getParameter("addToPlaylist") != null;

        // Search the database using these criteria
        SmartPlaylistRule queueRule = form.toRule().order(null).build();
        List<MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, queueRule.musicFolderId());
        RandomSearchCriteria criteria = queueRule.toCriteria(musicFolders, Instant.now());
        Player player = playerService.getPlayer(request, response, username);
        playQueueService.addRandomCriteria(player, shouldAddToPlaylist, criteria, autoRandom != null);

        return "redirect:mixes.view";
    }
}
