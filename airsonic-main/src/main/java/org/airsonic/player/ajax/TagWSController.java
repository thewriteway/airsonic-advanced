package org.airsonic.player.ajax;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.User;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.metadata.MetaData;
import org.airsonic.player.service.metadata.MetaDataParser;
import org.airsonic.player.service.metadata.MetaDataParserFactory;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;

import java.security.Principal;
import java.util.Objects;

@Controller
@MessageMapping("/tags")
public class TagWSController {
    private static final Logger LOG = LoggerFactory.getLogger(TagWSController.class);

    @Autowired
    private MetaDataParserFactory metaDataParserFactory;
    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private SecurityService securityService;

    /**
     * Updated tags for a given music file.
     *
     * @return "UPDATED" if the new tags were updated, "SKIPPED" if no update was necessary.
     *         Otherwise the error message is returned.
     */
    @MessageMapping("/edit")
    @SendToUser(broadcast = false)
    public String setTags(Principal principal, @Validated TagData data) {
        try {
            // WebSocket messages bypass the URL rules that limit the tag editor page to the cover art role
            User user = securityService.getUserByName(principal.getName());
            if (user == null || !user.isCoverArtRole()) {
                return "Permission denied: editing tags requires the cover art role.";
            }
            MediaFile file = mediaFileService.getMediaFile(data.getMediaFileId());
            if (file == null || !securityService.isFolderAccessAllowed(file, user.getUsername())) {
                return "Media file not found: " + data.getMediaFileId();
            }

            if (file.isIndexedTrack()) {
                // the track is only a part of the file, whose tags would be overwritten
                return "Tracks of a cue sheet or audiobook can't be edited, only the whole file.";
            }

            MetaDataParser parser = metaDataParserFactory.getParser(file.getFullPath());

            if (!parser.isEditingSupported()) {
                return "Tag editing of " + FilenameUtils.getExtension(file.getPath()) + " files is not supported.";
            }

            if (Strings.CS.equals(data.getArtist(), file.getArtist())
                    && Strings.CS.equals(data.getAlbum(), file.getAlbumName())
                    && Strings.CS.equals(data.getTitle(), file.getTitle())
                    && Objects.equals(data.getYear(), file.getYear())
                    && Strings.CS.equals(data.getGenre(), file.getGenre())
                    && Objects.equals(data.getTrack(), file.getTrackNumber())) {
                return "SKIPPED";
            }

            MetaData newMetaData = parser.getMetaData(file.getFullPath());

            // The album artist is not user-changeable, so leave the file's tag alone. If there is none, the parser
            // returned the old artist or the name of a folder, which must not end up in the file.
            newMetaData.setAlbumArtist(null);
            newMetaData.setArtist(data.getArtist());
            newMetaData.setAlbumName(data.getAlbum());
            newMetaData.setTitle(data.getTitle());
            newMetaData.setYear(data.getYear());
            newMetaData.setGenre(data.getGenre());
            newMetaData.setTrackNumber(data.getTrack());
            parser.setMetaData(file, newMetaData);

            mediaFileService.refreshMediaFile(file);
            mediaFileService.refreshMediaFile(mediaFileService.getParentOf(file));
            return "UPDATED";

        } catch (Exception x) {
            LOG.warn("Failed to update tags for {}", data.getMediaFileId(), x);
            return x.getMessage();
        }
    }

    public void setMediaFileService(MediaFileService mediaFileService) {
        this.mediaFileService = mediaFileService;
    }

    public void setSecurityService(SecurityService securityService) {
        this.securityService = securityService;
    }

    public void setMetaDataParserFactory(MetaDataParserFactory metaDataParserFactory) {
        this.metaDataParserFactory = metaDataParserFactory;
    }

    public static class TagData {
        @NotNull
        private Integer mediaFileId;
        private Integer track;
        private String artist;
        private String album;
        private String title;
        private Integer year;
        private String genre;

        public Integer getMediaFileId() {
            return mediaFileId;
        }

        public void setMediaFileId(Integer mediaFileId) {
            this.mediaFileId = mediaFileId;
        }

        public Integer getTrack() {
            return track;
        }

        public void setTrack(Integer track) {
            this.track = track;
        }

        public String getArtist() {
            return StringUtils.trimToNull(artist);
        }

        public void setArtist(String artist) {
            this.artist = artist;
        }

        public String getAlbum() {
            return StringUtils.trimToNull(album);
        }

        public void setAlbum(String album) {
            this.album = album;
        }

        public String getTitle() {
            return StringUtils.trimToNull(title);
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public Integer getYear() {
            return year;
        }

        public void setYear(Integer year) {
            this.year = year;
        }

        public String getGenre() {
            return StringUtils.trimToNull(genre);
        }

        public void setGenre(String genre) {
            this.genre = genre;
        }
    }
}
