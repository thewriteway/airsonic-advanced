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

import org.airsonic.player.command.PodcastSettingsCommand;
import org.airsonic.player.command.PodcastSettingsCommand.PodcastRule;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PodcastManagementService;
import org.airsonic.player.service.SettingsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Optional;

/**
 * Controller for the page used to administrate the Podcast receiver.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/podcastSettings", "/podcastSettings.view"})
public class PodcastSettingsController {

    @Autowired
    private SettingsService settingsService;
    @Autowired
    private PodcastManagementService podcastManagementService;

    @Autowired
    private MediaFolderService mediaFolderService;

    @PostMapping
    protected String doSubmitAction(@ModelAttribute PodcastSettingsCommand command, RedirectAttributes redirectAttributes) {
        command.getRules().stream().filter(PodcastSettingsController::isDefaultRule).findFirst().ifPresent(defaultRule -> {
            settingsService.setPodcastUpdateInterval(defaultRule.getInterval());
            settingsService.setPodcastEpisodeRetentionCount(defaultRule.getEpisodeRetentionCount());
            settingsService.setPodcastEpisodeDownloadCount(defaultRule.getEpisodeDownloadCount());
            settingsService.save();
            podcastManagementService.scheduleDefault();
        });

        boolean success = mediaFolderService.enablePodcastFolder(command.getFolderId());

        command.getRules().stream().filter(r -> !isDefaultRule(r)).forEach(r -> {
            if (r.getDelete()) {
                podcastManagementService.deleteChannelRule(r.getId());
            } else {
                podcastManagementService.createOrUpdateChannelRuleByCommand(r);
            }
        });

        Optional.ofNullable(command.getNewRule())
                .ifPresent(podcastManagementService::createOrUpdateChannelRuleByCommand);

        redirectAttributes.addFlashAttribute("settings_toast", success);
        return "redirect:podcastChannels.view?rules=open";
    }

    private static boolean isDefaultRule(PodcastRule rule) {
        return Integer.valueOf(-1).equals(rule.getId());
    }
}
