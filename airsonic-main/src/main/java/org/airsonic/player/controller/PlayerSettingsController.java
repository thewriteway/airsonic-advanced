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

 Copyright 2023 (C) Y.Tory
 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.controller;

import org.airsonic.player.command.PlayerSettingsCommand;
import org.airsonic.player.config.AirsonicHomeConfig;
import org.airsonic.player.domain.*;
import org.airsonic.player.service.PlayQueueService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.TranscodingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.ServletRequestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * Controller for the player settings page.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/playerSettings", "/playerSettings.view"})
public class PlayerSettingsController {

    @Autowired
    private PlayerService playerService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private TranscodingService transcodingService;
    @Autowired
    private PlayQueueService playQueueService;
    @Autowired
    private AirsonicHomeConfig homeConfig;

    @GetMapping
    protected String displayForm() {
        return "playerSettings";
    }

    @ModelAttribute
    protected void formBackingObject(HttpServletRequest request, Model model) throws Exception {

        User user = securityService.requireCurrentUser(request);
        handleRequestParameters(request, user);
        List<Player> players = getPlayers(user);

        PlayerSettingsCommand command = new PlayerSettingsCommand();
        Player player = null;
        Integer playerId = ServletRequestUtils.getIntParameter(request, "id");
        if (playerId != null) {
            player = getManagedPlayer(playerId, user);
        } else if (!players.isEmpty()) {
            player = players.get(0);
        }

        if (player != null) {
            command.setPlayerId(player.getId());
            command.setName(player.getName());
            command.setDescription(player.toString());
            command.setType(player.getType());
            command.setLastSeen(player.getLastSeen());
            command.setDynamicIp(player.getDynamicIp());
            command.setAutoControlEnabled(player.getAutoControlEnabled());
            command.setM3uBomEnabled(player.getM3uBomEnabled());
            command.setTranscodeSchemeName(player.getTranscodeScheme().name());
            command.setTechnologyName(player.getTechnology().name());
            command.setAllTranscodings(transcodingService.getAllTranscodings());
            List<Transcoding> activeTranscodings = transcodingService.getTranscodingsForPlayer(player);
            command.setActiveTranscodingIds(activeTranscodings.stream().map(Transcoding::getId).toList());
        }

        command.setTranscodingSupported(transcodingService.isDownsamplingSupported(null));
        command.setTranscodeDirectory(homeConfig.getTranscodeDirectory().toString());
        command.setTranscodeSchemes(TranscodeScheme.values());
        command.setTechnologies(PlayerTechnology.values());
        command.setPlayers(players.toArray(new Player[players.size()]));
        command.setAdmin(user.isAdminRole());

        model.addAttribute("command",command);
    }

    @PostMapping
    protected String doSubmitAction(@ModelAttribute("command") PlayerSettingsCommand command, HttpServletRequest request,
            RedirectAttributes redirectAttributes) {
        Player original = getManagedPlayer(command.getPlayerId(), securityService.requireCurrentUser(request));
        Player updated = playerService.updateByCommand(command);
        if (original != null && updated != null) {
            boolean stopped = false;
            if (original.getTranscodeScheme() != updated.getTranscodeScheme()) {
                if (!stopped) {
                    playQueueService.stop(original);
                    stopped = true;
                }
            }
            if (original.getTechnology() != updated.getTechnology()) {
                if (!stopped) {
                    playQueueService.stop(original);
                    stopped = true;
                }
            }
            redirectAttributes.addFlashAttribute("settings_toast", true);
            return "redirect:playerSettings.view?id=" + command.getPlayerId();
        } else {
            return "redirect:notFound";
        }
    }

    private List<Player> getPlayers(User user) {
        String username = user.getUsername();
        if (user.isAdminRole()) {
            return playerService.getAllPlayers();
        } else {
            return playerService.getPlayersForUser(username);
        }
    }

    /**
     * Returns the player with the given ID, or <code>null</code> if there is none. Only administrators may manage the
     * players of other users.
     */
    private Player getManagedPlayer(Integer playerId, User user) {
        Player player = playerService.getPlayerById(playerId);
        if (player != null && !user.isAdminRole() && !user.getUsername().equals(player.getUsername())) {
            throw new AccessDeniedException("Player " + playerId + " does not belong to " + user.getUsername());
        }
        return player;
    }

    private void handleRequestParameters(HttpServletRequest request, User user) throws ServletRequestBindingException {
        if (request.getParameter("delete") != null) {
            Player player = getManagedPlayer(ServletRequestUtils.getIntParameter(request, "delete"), user);
            if (player != null) {
                playerService.removePlayerById(player.getId());
            }
        } else if (request.getParameter("clone") != null) {
            Player player = getManagedPlayer(ServletRequestUtils.getIntParameter(request, "clone"), user);
            if (player != null) {
                playerService.clonePlayer(player.getId());
            }
        }
    }

}
