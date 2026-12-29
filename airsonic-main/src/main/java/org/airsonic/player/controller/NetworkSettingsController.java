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

import org.airsonic.player.command.DLNACommand;
import org.airsonic.player.service.SettingsService;
import org.airsonic.player.service.SonosService;
import org.airsonic.player.util.NetworkUtil;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import jakarta.servlet.http.HttpServletRequest;

import java.util.HashMap;
import java.util.Map;

/**
 * Displays the "Network devices" settings page. Its two sections are saved separately, by
 * {@link DLNASettingsController} and {@link SonosSettingsController}, because saving either one
 * restarts or registers its service.
 */
@Controller
@RequestMapping({"/networkSettings", "/networkSettings.view"})
public class NetworkSettingsController {

    private final SettingsService settingsService;
    private final SonosService sonosService;

    public NetworkSettingsController(SettingsService settingsService, SonosService sonosService) {
        this.settingsService = settingsService;
        this.sonosService = sonosService;
    }

    @GetMapping
    public String doGet(HttpServletRequest request, Model model) {
        model.addAttribute("command", new DLNACommand(
                settingsService.isDlnaEnabled(),
                settingsService.getDlnaServerName(),
                settingsService.getDlnaBaseLANURL()));

        Map<String, Object> sonos = new HashMap<>();
        sonos.put("sonosEnabled", settingsService.isSonosEnabled());
        sonos.put("sonosServiceName", settingsService.getSonosServiceName());
        sonos.put("sonosLinkMethod", settingsService.getSonosLinkMethod());
        sonos.put("callbackHostAddress", settingsService.getSonosCallbackHostAddress(NetworkUtil.getBaseUrl(request)));
        sonos.put("existingLinks", sonosService.getExistingSonosLinks());
        sonos.put("pendingLinks", sonosService.getPendingSonosLinks());
        model.addAttribute("sonos", sonos);
        return "networkSettings";
    }
}
