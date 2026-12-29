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
package org.airsonic.player.controller;

import org.airsonic.player.domain.User;
import org.airsonic.player.domain.UserSettings;
import org.airsonic.player.service.PersonalSettingsService;
import org.airsonic.player.service.SecurityService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.HashMap;
import java.util.Map;

/**
 * Controller for the "Podcast channels" page.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/podcastChannels", "/podcastChannels.view"})
public class PodcastChannelsController {

    private final PersonalSettingsService personalSettingsService;
    private final SecurityService securityService;
    private final PodcastRulesFactory podcastRulesFactory;

    public PodcastChannelsController(PersonalSettingsService personalSettingsService,
            SecurityService securityService, PodcastRulesFactory podcastRulesFactory) {
        this.personalSettingsService = personalSettingsService;
        this.securityService = securityService;
        this.podcastRulesFactory = podcastRulesFactory;
    }

    @GetMapping
    protected ModelAndView handleRequestInternal(HttpServletRequest request, HttpServletResponse response) {
        User user = securityService.requireCurrentUser(request);
        UserSettings userSettings = personalSettingsService.getUserSettings(user.getUsername());

        Map<String, Object> map = new HashMap<>();
        ModelAndView result = new ModelAndView();
        result.addObject("model", map);

        map.put("user", user);
        map.put("viewAsList", userSettings.getViewAsList());
        map.put("initialPaginationSize", userSettings.getPaginationSizePlaylist());
        map.put("podcastIndexEnabled", userSettings.getPodcastIndexEnabled());
        if (user.isAdminRole()) {
            result.addObject("podcastRules", podcastRulesFactory.create());
            result.addObject("podcastRulesOpen", request.getParameter("rules") != null);
        }
        return result;
    }
}
