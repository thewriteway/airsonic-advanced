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

import org.airsonic.player.command.InternetRadioCommand;
import org.airsonic.player.command.MusicFolderSettingsCommand;
import org.airsonic.player.command.MusicFolderSettingsCommand.MusicFolderInfo;
import org.airsonic.player.domain.MediaLibraryStatistics;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.MusicFolder.Type;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.service.AlbumService;
import org.airsonic.player.service.ArtistService;
import org.airsonic.player.service.CoverArtService;
import org.airsonic.player.service.InternetRadioService;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.MediaScannerService;
import org.airsonic.player.service.PlaylistFileService;
import org.airsonic.player.service.PlaylistService;
import org.airsonic.player.service.SettingsService;
import org.airsonic.player.service.search.IndexManager;
import org.airsonic.player.util.StringUtil;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.tuple.Triple;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Comparator;
import java.util.List;

import static java.util.stream.Collectors.toList;

/**
 * Controller for the page used to administer the set of music folders.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/musicFolderSettings", "/musicFolderSettings.view"})
public class MusicFolderSettingsController {

    private static final Logger LOG = LoggerFactory.getLogger(MusicFolderSettingsController.class);
    private static final String REDIRECT_TO_SETTINGS = "redirect:musicFolderSettings.view";
    private static final String SETTINGS_TOAST = "settings_toast";
    private static final String SETTINGS_RELOAD = "settings_reload";

    private final SettingsService settingsService;
    private final MediaScannerService mediaScannerService;
    private final MediaFolderService mediaFolderService;
    private final ArtistService artistService;
    private final AlbumService albumService;
    private final MediaFileService mediaFileService;
    private final IndexManager indexManager;
    private final PlaylistService playlistService;
    private final CoverArtService coverArtService;
    private final PlaylistFileService playlistFileService;
    private final InternetRadioService internetRadioService;

    @Autowired
    public MusicFolderSettingsController(SettingsService settingsService, MediaScannerService mediaScannerService,
            MediaFolderService mediaFolderService, ArtistService artistService, AlbumService albumService,
            MediaFileService mediaFileService, IndexManager indexManager, PlaylistService playlistService,
            CoverArtService coverArtService, PlaylistFileService playlistFileService,
            InternetRadioService internetRadioService) {
        this.settingsService = settingsService;
        this.mediaScannerService = mediaScannerService;
        this.mediaFolderService = mediaFolderService;
        this.artistService = artistService;
        this.albumService = albumService;
        this.mediaFileService = mediaFileService;
        this.indexManager = indexManager;
        this.playlistService = playlistService;
        this.coverArtService = coverArtService;
        this.playlistFileService = playlistFileService;
        this.internetRadioService = internetRadioService;
    }

    @GetMapping
    protected String displayForm() {
        return "musicFolderSettings";
    }

    @ModelAttribute
    protected void formBackingObject(@RequestParam(value = "scanNow", required = false) String scanNow,
                                       @RequestParam(value = "expunge", required = false) String expunge,
                                       Model model) {
        MusicFolderSettingsCommand command = new MusicFolderSettingsCommand();

        if (scanNow != null) {
            mediaFolderService.clearMusicFolderCache();
            mediaScannerService.scanLibrary();
        }
        if (expunge != null) {
            expunge();
        }

        command.setInterval(String.valueOf(settingsService.getIndexCreationInterval()));
        command.setHour(String.valueOf(settingsService.getIndexCreationHour()));
        command.setFastCache(settingsService.isFastCacheEnabled());
        command.setOrganizeByFolderStructure(settingsService.isOrganizeByFolderStructure());
        command.setScanning(mediaScannerService.isScanning());
        command.setMusicFolders(wrap(mediaFolderService.getAllMusicFolders(true, true)));
        command.setNewMusicFolder(new MusicFolderSettingsCommand.MusicFolderInfo());
        command.setDeletedMusicFolders(wrap(mediaFolderService.getDeletedMusicFolders()));
        command.setUploadsFolder(settingsService.getUploadsFolder());
        command.setExcludePatternString(settingsService.getExcludePatternString());
        command.setIgnoreSymLinks(settingsService.getIgnoreSymLinks());
        command.setEnableCueIndexing(settingsService.getEnableCueIndexing());
        command.setHideVirtualTracks(settingsService.getHideVirtualTracks());
        command.setFullScan(settingsService.getFullScan());
        command.setClearFullScanSettingAfterScan(!settingsService.getFullScan() ? settingsService.getFullScan() : settingsService.getClearFullScanSettingAfterScan());

        command.setPlaylistFolder(settingsService.getPlaylistFolder());
        command.setMusicFileTypes(settingsService.getMusicFileTypes());
        command.setVideoFileTypes(settingsService.getVideoFileTypes());
        command.setCoverArtFileTypes(settingsService.getCoverArtFileTypes());
        command.setCoverArtSource(settingsService.getCoverArtSource());
        command.setCoverArtQuality(settingsService.getCoverArtQuality());
        command.setCoverArtConcurrency(settingsService.getCoverArtConcurrency());
        command.setIndex(settingsService.getIndexString());
        command.setIgnoredArticles(settingsService.getIgnoredArticles());
        command.setGenreSeparators(settingsService.getGenreSeparators());
        command.setShortcuts(settingsService.getShortcuts());
        command.setSortAlbumsByYear(settingsService.isSortAlbumsByYear());

        model.addAttribute("command", command);
        model.addAttribute("musicFileTypesDefaults", SettingsService.DEFAULT_MUSIC_FILE_TYPES);
        model.addAttribute("videoFileTypesDefaults", SettingsService.DEFAULT_VIDEO_FILE_TYPES);
        model.addAttribute("coverArtFileTypesDefaults", SettingsService.DEFAULT_COVER_ART_FILE_TYPES);
        model.addAttribute("ignoredArticlesDefaults", SettingsService.DEFAULT_IGNORED_ARTICLES);
        model.addAttribute("shortcutsDefaults", SettingsService.DEFAULT_SHORTCUTS);
        model.addAttribute("radioCommand", new InternetRadioCommand(internetRadioService.getAllInternetRadios()));
        model.addAttribute("coverArtCheckRunning", coverArtService.isCheckingMissingImages());
        model.addAttribute("coverArtCheck", coverArtService.getLastMissingImageCheck());
    }

    @PostMapping(params = "checkMissingCoverArt")
    protected String checkMissingCoverArt(RedirectAttributes redirectAttributes) {
        if (mediaScannerService.isScanning()) {
            // the scanner rewrites cover art as it goes, so a check now could remove art it just found
            LOG.warn("Not checking cover art: a media library scan is in progress. Wait for it to finish and try again.");
            redirectAttributes.addFlashAttribute("coverArtCheckRefused", true);
        } else {
            coverArtService.startMissingImageCheck();
        }
        return REDIRECT_TO_SETTINGS;
    }

    @PostMapping(params = "migrate")
    protected String migrate(@RequestParam("migrateOld") String migrateOld,
                             @RequestParam("migrateNew") String migrateNew,
                             RedirectAttributes redirectAttributes) {
        if (mediaScannerService.isScanning()) {
            LOG.warn("Not migrating music folder roots: a media library scan is in progress. Wait for it to finish and try again.");
            redirectAttributes.addFlashAttribute(SETTINGS_TOAST, false);
            redirectAttributes.addFlashAttribute(SETTINGS_RELOAD, false);
            return REDIRECT_TO_SETTINGS;
        }
        boolean success;
        try {
            int migrated = mediaFolderService.migrateRootPath(migrateOld, migrateNew);
            success = migrated > 0;
            if (migrated == 0) {
                String safeMigrateOld = StringUtil.sanitizeForLog(migrateOld);
                LOG.warn("No music folders matched root {} for migration", safeMigrateOld);
            } else {
                LOG.info("Music folder migration finished, starting media library scan");
                mediaFolderService.clearMusicFolderCache();
                mediaScannerService.scanLibrary();
            }
        } catch (Exception e) {
            LOG.warn("Could not migrate music folder roots {} -> {}", StringUtil.sanitizeForLog(migrateOld), StringUtil.sanitizeForLog(migrateNew), e);
            success = false;
        }
        redirectAttributes.addFlashAttribute(SETTINGS_TOAST, success);
        redirectAttributes.addFlashAttribute(SETTINGS_RELOAD, success);
        return REDIRECT_TO_SETTINGS;
    }

    private void expunge() {
        // to be before dao#expunge
        MediaLibraryStatistics statistics = indexManager.getStatistics();
        if (statistics != null) {
            LOG.info("Cleaning search index...");
            if (indexManager.startIndexing()) {
                indexManager.expunge();
                indexManager.stopIndexing(statistics);
                LOG.info("Search index cleanup complete.");
            } else {
                LOG.info("Search index is currently being updated. Skipping cleanup.");
            }
        } else {
            LOG.warn("Missing index statistics - index probably hasn't been created yet. Not expunging index.");
        }

        LOG.info("Cleaning database...");
        LOG.info("Deleting non-present cover art...");
        coverArtService.expunge();
        LOG.info("Deleting non-present artists...");
        artistService.expunge();
        LOG.info("Deleting non-present albums...");
        albumService.expunge();
        LOG.info("Deleting non-present media files...");
        mediaFileService.expunge();
        LOG.info("Deleting non-present media folders...");
        mediaFolderService.expunge();
        LOG.info("Refreshing playlist stats...");
        List<Playlist> playlists = playlistService.refreshPlaylistsStats();
        playlists.forEach(p -> {
            playlistService.broadcastFileChange(p.getId(), false, false);
        });
        LOG.info("Database cleanup complete.");
    }

    private List<MusicFolderSettingsCommand.MusicFolderInfo> wrap(List<MusicFolder> musicFolders) {
        return musicFolders.stream().map(f -> {
            Triple<List<MusicFolder>, List<MusicFolder>, List<MusicFolder>> overlaps = MediaFolderService.getMusicFolderPathOverlaps(f, mediaFolderService.getAllMusicFolders(true, true));
            return new MusicFolderSettingsCommand.MusicFolderInfo(f, !overlaps.getLeft().isEmpty() || !overlaps.getMiddle().isEmpty() || !overlaps.getRight().isEmpty(), MediaFolderService.logMusicFolderOverlap(overlaps));
        }).sorted(Comparator.comparing(MusicFolderInfo::getType).thenComparing(MusicFolderInfo::getId)).collect(toList());
    }

    @PostMapping
    protected String onSubmit(@ModelAttribute("command") MusicFolderSettingsCommand command, RedirectAttributes redirectAttributes) {

        boolean success = true;
        for (MusicFolderSettingsCommand.MusicFolderInfo musicFolderInfo : command.getMusicFolders()) {
            if (musicFolderInfo.getDelete()) {
                // either not a podcast or there is more than 1 podcast to delete (prevents deleting the last one)
                if (!musicFolderInfo.getType().equals(Type.PODCAST.name()) ||
                        mediaFolderService.getAllMusicFolders(true, true).stream().filter(m -> m.getType() == Type.PODCAST).count() > 1) {
                    mediaFolderService.deleteMusicFolder(musicFolderInfo.getId());
                }
            } else {
                try {
                    mediaFolderService.updateMusicFolderByInfo(musicFolderInfo);
                } catch (Exception e) {
                    LOG.warn("Could not update music folder id {} ({})", musicFolderInfo.getId(), musicFolderInfo.getName(), e);
                    success = false;
                }
            }
        }
        List<MusicFolder> podcastFolders = mediaFolderService.getAllMusicFolders(true, true).stream().filter(m -> m.getType() == Type.PODCAST).toList();
        long enabledPodcasts = podcastFolders.stream().filter(pf -> pf.isEnabled()).count();
        if (enabledPodcasts != 1) {
            podcastFolders.stream().findFirst().ifPresent(pf -> mediaFolderService.enablePodcastFolder(pf.getId()));
        }

        MusicFolder newMusicFolder = command.getNewMusicFolder().toMusicFolder();
        if (newMusicFolder != null) {
            try {
                mediaFolderService.createMusicFolder(newMusicFolder);
                if (newMusicFolder.getType() == Type.PODCAST && newMusicFolder.isEnabled()) {
                    mediaFolderService.enablePodcastFolder(newMusicFolder.getId());
                }
            } catch (Exception e) {
                LOG.warn("Could not create music folder {}", newMusicFolder.getName(), e);
                success = false;
            }
        }

        settingsService.setIndexCreationInterval(Integer.parseInt(command.getInterval()));
        settingsService.setIndexCreationHour(Integer.parseInt(command.getHour()));
        settingsService.setFastCacheEnabled(command.isFastCache());
        settingsService.setOrganizeByFolderStructure(command.isOrganizeByFolderStructure());
        settingsService.setUploadsFolder(command.getUploadsFolder());
        settingsService.setExcludePatternString(command.getExcludePatternString());
        settingsService.setIgnoreSymLinks(command.getIgnoreSymLinks());
        settingsService.setEnableCueIndexing(command.isEnableCueIndexing());
        settingsService.setHideVirtualTracks(command.isHideVirtualTracks());
        settingsService.setFullScan(command.getFullScan());
        settingsService.setClearFullScanSettingAfterScan(!command.getFullScan() ? command.getFullScan() : command.getClearFullScanSettingAfterScan());
        // if cover art source is changing then we need to do at least one full scan
        if (settingsService.getCoverArtSource() != command.getCoverArtSource() && !settingsService.getFullScan()) {
            settingsService.setFullScan(true);
            settingsService.setClearFullScanSettingAfterScan(true);
        }
        settingsService.setCoverArtSource(command.getCoverArtSource());
        settingsService.setMusicFileTypes(command.getMusicFileTypes());
        settingsService.setVideoFileTypes(command.getVideoFileTypes());
        settingsService.setCoverArtFileTypes(command.getCoverArtFileTypes());
        settingsService.setCoverArtQuality(command.getCoverArtQuality());
        settingsService.setCoverArtConcurrency(command.getCoverArtConcurrency());
        settingsService.setIndexString(command.getIndex());
        settingsService.setIgnoredArticles(command.getIgnoredArticles());
        settingsService.setGenreSeparators(command.getGenreSeparators());
        settingsService.setShortcuts(command.getShortcuts());
        settingsService.setSortAlbumsByYear(command.isSortAlbumsByYear());
        boolean playlistFolderChanged = !Strings.CS.equals(settingsService.getPlaylistFolder(), command.getPlaylistFolder());
        settingsService.setPlaylistFolder(command.getPlaylistFolder());
        settingsService.save();
        if (playlistFolderChanged) {
            playlistFileService.addPlaylistFolderWatcher();
            playlistFileService.importPlaylists();
        }

        redirectAttributes.addFlashAttribute(SETTINGS_TOAST, success);
        redirectAttributes.addFlashAttribute(SETTINGS_RELOAD, success);

        mediaScannerService.schedule();
        return REDIRECT_TO_SETTINGS;
    }

}
