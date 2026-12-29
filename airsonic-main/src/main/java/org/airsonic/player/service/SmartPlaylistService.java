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
package org.airsonic.player.service;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.domain.SmartPlaylistTemplate;
import org.airsonic.player.util.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.ResourceBundle;

/**
 * Keeps smart playlists up to date: playlists whose songs are picked by a {@link SmartPlaylistRule}.
 *
 * The picked songs are stored like those of any other playlist, so everything that reads playlists (Subsonic apps,
 * DLNA, Sonos, exports) sees a normal playlist that stays the same between two refreshes. The rule is evaluated for
 * the owner of the playlist, with their stars, ratings and music folders, whoever else it is shared with.
 */
@Service
public class SmartPlaylistService {

    private static final Logger LOG = LoggerFactory.getLogger(SmartPlaylistService.class);

    /** Each playlist is refreshed once a day; checking more often catches up after the server was off. */
    private static final Duration CHECK_INTERVAL = Duration.ofHours(1);

    /** The most songs a smart playlist may have, which is also the most the form offers. */
    static final int MAX_SONGS = 100;

    private final ObjectMapper objectMapper = Util.jsonMapperBuilder().build();

    private final PlaylistService playlistService;
    private final MediaFileService mediaFileService;
    private final MediaFolderService mediaFolderService;
    private final TaskSchedulingService taskService;
    private final Clock clock;

    @Autowired
    public SmartPlaylistService(PlaylistService playlistService, MediaFileService mediaFileService,
            MediaFolderService mediaFolderService, TaskSchedulingService taskService) {
        this(playlistService, mediaFileService, mediaFolderService, taskService, Clock.systemDefaultZone());
    }

    SmartPlaylistService(PlaylistService playlistService, MediaFileService mediaFileService,
            MediaFolderService mediaFolderService, TaskSchedulingService taskService, Clock clock) {
        this.playlistService = playlistService;
        this.mediaFileService = mediaFileService;
        this.mediaFolderService = mediaFolderService;
        this.taskService = taskService;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void schedule() {
        taskService.scheduleAtFixedRate("smart-playlist-refresh", this::refreshDue,
                Instant.now(clock).plusSeconds(120), CHECK_INTERVAL, true);
    }

    /**
     * Creates a smart playlist and picks its first songs, at most {@link #MAX_SONGS}.
     *
     * @return the id of the playlist
     */
    public int create(String username, String name, SmartPlaylistRule rule) {
        Playlist playlist = new Playlist();
        playlist.setUsername(username);
        playlist.setName(name);
        playlist.setSmartRule(objectMapper.writeValueAsString(rule.limitedTo(MAX_SONGS)));
        Integer id = playlistService.createPlaylist(playlist).getId();
        if (id == null) {
            throw new IllegalStateException("Smart playlist was not saved");
        }
        refresh(id);
        return id;
    }

    /**
     * Creates one of the ready-made smart playlists, named in the given language.
     *
     * @param decade the first year of the decade, for that template only
     * @return the id of the playlist
     */
    public int create(String username, SmartPlaylistTemplate template, Integer decade, Locale locale) {
        SmartPlaylistRule rule = template.toRule(decade);
        ResourceBundle bundle = ResourceBundle.getBundle("org.airsonic.player.i18n.ResourceBundle", locale);
        String name = bundle.getString("playlist2.smart.template." + template.getCode());
        return create(username, name.replace("{0}", String.valueOf(decade)), rule);
    }

    /**
     * The rule of the playlist, or empty if it is a normal playlist or its rule can't be read.
     */
    public Optional<SmartPlaylistRule> getRule(Playlist playlist) {
        if (!playlist.isSmart()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(objectMapper.readValue(playlist.getSmartRule(), SmartPlaylistRule.class));
        } catch (JacksonException e) {
            LOG.warn("Could not read the rule of smart playlist {}", playlist.getId(), e);
            return Optional.empty();
        }
    }

    /**
     * Changes the rule of a smart playlist and picks its songs again, at most {@link #MAX_SONGS}.
     */
    public synchronized void update(int id, SmartPlaylistRule rule) {
        SmartPlaylistRule limited = rule.limitedTo(MAX_SONGS);
        playlistService.setSmartRule(id, objectMapper.writeValueAsString(limited));
        Playlist playlist = playlistService.getPlaylist(id);
        if (playlist != null && playlist.isSmart()) {
            refresh(playlist, limited);
        }
    }

    /** Refreshes the smart playlists that were not refreshed today yet. */
    void refreshDue() {
        LocalDate today = LocalDate.now(clock);
        for (Playlist playlist : playlistService.getSmartPlaylists()) {
            Instant refreshed = playlist.getSmartRefreshed();
            if (refreshed != null && !LocalDate.ofInstant(refreshed, clock.getZone()).isBefore(today)) {
                continue;
            }
            try {
                refresh(playlist.getId());
            } catch (Exception e) {
                LOG.warn("Could not refresh smart playlist {}", playlist.getId(), e);
            }
        }
    }

    /**
     * Picks the songs of a smart playlist again. Synchronized, as a user may ask for it during the daily refresh.
     *
     * @return whether the playlist has other songs now
     */
    public synchronized boolean refresh(int id) {
        Playlist playlist = playlistService.getPlaylist(id);
        SmartPlaylistRule rule = playlist == null ? null : getRule(playlist).orElse(null);
        return rule != null && refresh(playlist, rule);
    }

    private boolean refresh(Playlist playlist, SmartPlaylistRule rule) {
        int id = playlist.getId();
        String owner = playlist.getUsername();
        List<MusicFolder> folders = mediaFolderService.getMusicFoldersForUser(owner, rule.musicFolderId());
        if (folders.isEmpty()) {
            // e.g. a drive that is not mounted: keep the songs rather than empty the playlist
            LOG.info("Not refreshing smart playlist {}: none of its music folders is available", id);
            return false;
        }
        Instant now = Instant.now(clock);
        List<MediaFile> songs = mediaFileService.getRandomSongs(rule.limitedTo(MAX_SONGS).toCriteria(folders, now), owner);
        boolean changed = playlistService.setSmartPlaylistFiles(id, songs, rule.order() != null, now);
        if (changed) {
            playlistService.broadcastFileChange(id, playlist.getShared(), true);
        }
        LOG.debug("Refreshed smart playlist {}: {} songs, changed: {}", id, songs.size(), changed);
        return changed;
    }
}
