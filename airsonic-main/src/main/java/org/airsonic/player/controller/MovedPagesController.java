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

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Keeps the addresses of pages that were merged into others working, for bookmarks and for links in
 * welcome messages.
 */
@Controller
public class MovedPagesController {

    @GetMapping({"/advancedSettings", "/advancedSettings.view"})
    public String advancedSettings() {
        return "redirect:/userSettings.view";
    }

    @GetMapping({"/dlnaSettings", "/dlnaSettings.view", "/sonosSettings", "/sonosSettings.view"})
    public String networkSettings() {
        return "redirect:/networkSettings.view";
    }

    @GetMapping({"/internetRadioSettings", "/internetRadioSettings.view"})
    public String internetRadioSettings() {
        return "redirect:/musicFolderSettings.view?radio=open";
    }

    @GetMapping({"/podcastSettings", "/podcastSettings.view"})
    public String podcastSettings() {
        return "redirect:/podcastChannels.view?rules=open";
    }

    @GetMapping({"/shareSettings", "/shareSettings.view"})
    public String shareSettings() {
        return "redirect:/shares.view";
    }

    @GetMapping({"/more", "/more.view"})
    public String more() {
        return "redirect:/mixes.view";
    }
}
