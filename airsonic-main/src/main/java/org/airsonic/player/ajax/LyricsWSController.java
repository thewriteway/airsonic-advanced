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
package org.airsonic.player.ajax;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.service.LyricsService;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.OnlineLyricsService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.util.StringUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.io.IOException;
import java.security.Principal;

/**
 * Looks up song lyrics from local sources (database, LRC sidecar, embedded tag), then online.
 */
@Controller
@MessageMapping("/lyrics")
public class LyricsWSController {

    private static final Logger LOG = LoggerFactory.getLogger(LyricsWSController.class);

    private final LyricsService lyricsService;

    private final OnlineLyricsService onlineLyricsService;

    private final SecurityService securityService;

    private final MediaFileService mediaFileService;

    public LyricsWSController(
        LyricsService lyricsService,
        OnlineLyricsService onlineLyricsService,
        SecurityService securityService,
        MediaFileService mediaFileService) {
        this.lyricsService = lyricsService;
        this.onlineLyricsService = onlineLyricsService;
        this.securityService = securityService;
        this.mediaFileService = mediaFileService;
    }


    /**
     * Looks up lyrics for the given song. When any are found, they are saved and
     * {@link LyricsStatus#isPersisted()} is set so the client reloads the page to show them.
     * <p/>
     * Local lyrics win, unless the client already shows them and asks for a replacement. The online
     * search uses the artist and song of the request, which the user can change in the lyrics window.
     *
     * @return The lookup status, never <code>null</code>.
     */
    @MessageMapping("/get")
    @SendToUser(broadcast = false)
    public LyricsStatus getLyrics(Principal user, LyricsGetRequest req) {

        LyricsStatus status = new LyricsStatus();
        if (req.getId() == null) {
            return status;
        }
        MediaFile mediaFile = mediaFileService.getMediaFile(req.getId());
        if (mediaFile == null || !securityService.isFolderAccessAllowed(mediaFile, user.getName())) {
            return status;
        }
        try {
            if (!req.isReplace() && lyricsService.getLyricsFromMediaFile(mediaFile) != null) {
                status.setPersisted(true);
                return status;
            }
            String lyrics = onlineLyricsService.getLyrics(req.getArtist(), req.getSong());
            if (lyrics != null) {
                status.setPersisted(lyricsService.saveLyricsForMediaFile(mediaFile, lyrics, OnlineLyricsService.SOURCE));
            }
        } catch (IOException x) {
            LOG.warn("Failed to get online lyrics for media file {}: {}", req.getId(),
                    StringUtil.sanitizeForLog(x.toString()));
            status.setTryLater(true);
        } catch (Exception x) {
            LOG.warn("Failed to get lyrics for media file {}", req.getId(), x);
        }
        return status;
    }

    public static class LyricsGetRequest {
        private String artist;
        private String song;
        private Integer id;
        /** Whether to look online for other lyrics than the ones the song already has. */
        private boolean replace;

        public LyricsGetRequest() {
        }

        public LyricsGetRequest(String artist, String song, Integer id) {
            this.artist = artist;
            this.song = song;
            this.id = id;
        }

        public String getArtist() {
            return artist;
        }

        public void setArtist(String artist) {
            this.artist = artist;
        }

        public String getSong() {
            return song;
        }

        public void setSong(String song) {
            this.song = song;
        }

        public Integer getId() {
            return id;
        }

        public void setId(Integer id) {
            this.id = id;
        }

        public boolean isReplace() {
            return replace;
        }

        public void setReplace(boolean replace) {
            this.replace = replace;
        }
    }
}
