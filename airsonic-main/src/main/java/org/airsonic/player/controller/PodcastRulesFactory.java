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

import org.airsonic.player.command.PodcastSettingsCommand;
import org.airsonic.player.command.PodcastSettingsCommand.PodcastRule;
import org.airsonic.player.domain.MusicFolder.Type;
import org.airsonic.player.domain.PodcastChannel;
import org.airsonic.player.domain.PodcastChannelRule;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PodcastPersistenceService;
import org.airsonic.player.service.SettingsService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toMap;

/** Collects the podcast download rules, which administrators edit on the Podcasts page. */
@Component
public class PodcastRulesFactory {

    private final SettingsService settingsService;
    private final PodcastPersistenceService podcastPersistenceService;
    private final MediaFolderService mediaFolderService;

    public PodcastRulesFactory(SettingsService settingsService, PodcastPersistenceService podcastPersistenceService,
            MediaFolderService mediaFolderService) {
        this.settingsService = settingsService;
        this.podcastPersistenceService = podcastPersistenceService;
        this.mediaFolderService = mediaFolderService;
    }

    PodcastSettingsCommand create() {
        PodcastSettingsCommand command = new PodcastSettingsCommand();

        command.setFolderId(mediaFolderService.getAllMusicFolders().stream()
                .filter(f -> f.getType() == Type.PODCAST)
                .findFirst()
                .map(f -> f.getId())
                .orElse(null));

        command.setFolders(mediaFolderService.getAllMusicFolders(true, true)
                .stream()
                .filter(f -> f.getType() == Type.PODCAST)
                .collect(toMap(f -> f.getId(), f -> f.getId() + " - " + f.getName())));

        List<PodcastChannel> channels = podcastPersistenceService.getAllChannels();
        List<PodcastChannelRule> rules = podcastPersistenceService.getAllChannelRules();
        PodcastRule defaultRule = new PodcastRule(new PodcastChannelRule(-1, settingsService.getPodcastUpdateInterval(),
                settingsService.getPodcastEpisodeRetentionCount(), settingsService.getPodcastEpisodeDownloadCount()), "DEFAULT");
        command.setRules(Stream.concat(
                rules.stream().map(cr -> new PodcastRule(
                        cr,
                        channels.stream()
                            .filter(c -> c.getId().equals(cr.getId()))
                            .findFirst()
                            .map(c -> c.getTitle()).orElse(null))),
                Stream.of(defaultRule)).toList());

        command.setNewRule(new PodcastRule());
        command.setNoRuleChannels(channels.stream()
                .filter(c -> rules.stream().noneMatch(r -> r.getId().equals(c.getId())))
                .map(c -> new PodcastRule(c.getId(), c.getTitle()))
                .toList());

        return command;
    }
}
