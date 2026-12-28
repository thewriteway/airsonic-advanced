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

import org.airsonic.player.TestCaseUtils;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.MusicFolder.Type;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.domain.SmartPlaylistRule.Order;
import org.airsonic.player.domain.SmartPlaylistRule.Period;
import org.airsonic.player.repository.MediaFileRepository;
import org.airsonic.player.repository.MusicFolderRepository;
import org.airsonic.player.repository.PlaylistRepository;
import org.airsonic.player.service.PlaylistTidyService.Fix;
import org.airsonic.player.service.PlaylistTidyService.Problem;
import org.airsonic.player.service.PlaylistTidyService.Report;
import org.airsonic.player.util.MusicFolderTestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Smart playlists against a real database and a scanned music folder. */
@SpringBootTest
class SmartPlaylistServiceTestCase {

    private static final String USER = "admin";

    @TempDir
    private static Path tempDir;

    @Autowired
    private SmartPlaylistService smartPlaylistService;
    @Autowired
    private PlaylistService playlistService;
    @Autowired
    private PlaylistTidyService playlistTidyService;
    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private MediaFolderService mediaFolderService;
    @Autowired
    private MediaScannerService mediaScannerService;
    @Autowired
    private MediaFileRepository mediaFileRepository;
    @Autowired
    private MusicFolderRepository musicFolderRepository;
    @Autowired
    private PlaylistRepository playlistRepository;

    private MusicFolder folder;
    private List<MediaFile> songs;
    private Integer playlistId;

    @BeforeAll
    static void beforeAll() {
        System.setProperty("airsonic.home", tempDir.toString());
    }

    @BeforeEach
    void setUp() {
        TestCaseUtils.waitForScanFinish(mediaScannerService);
        Path path = MusicFolderTestData.resolveMusicFolderPath();
        musicFolderRepository.deleteAll(musicFolderRepository.findAll().stream().filter(f -> f.getPath().equals(path)).toList());
        folder = new MusicFolder(path, "SmartPlaylistTest", Type.MEDIA, true, Instant.now().truncatedTo(ChronoUnit.MICROS));
        musicFolderRepository.save(folder);
        mediaFolderService.clearMusicFolderCache();
        mediaFolderService.setMusicFoldersForUser(USER, List.of(folder.getId()));
        TestCaseUtils.execScan(mediaScannerService);
        songs = mediaFileRepository.findByFolderAndPresentTrue(folder).stream()
                .filter(f -> f.getMediaType() == MediaFile.MediaType.MUSIC && f.getIndexPath() == null)
                .toList();
        assertTrue(songs.size() >= 3, "fixture should contain several songs");
    }

    @AfterEach
    void tearDown() {
        if (playlistId != null) {
            playlistService.deletePlaylist(playlistId);
        }
        mediaFolderService.setMusicFoldersForUser(USER, List.of());
        musicFolderRepository.delete(folder);
        mediaFolderService.clearMusicFolderCache();
    }

    private Set<Integer> playlistSongs() {
        return playlistService.getFilesInPlaylist(playlistId).stream().map(MediaFile::getId).collect(Collectors.toSet());
    }

    private void setLastPlayed(MediaFile song, Instant lastPlayed) {
        MediaFile stored = mediaFileRepository.findById(song.getId()).orElseThrow();
        stored.setLastPlayed(lastPlayed);
        mediaFileRepository.save(stored);
    }

    @Test
    void starredSongsNotPlayedLatelyFollowTheLibrary() {
        MediaFile neverPlayed = songs.get(0);
        MediaFile playedLately = songs.get(1);
        MediaFile notStarred = songs.get(2);
        mediaFileService.starMediaFiles(List.of(neverPlayed.getId(), playedLately.getId()), USER);
        setLastPlayed(playedLately, Instant.now().minus(1, ChronoUnit.DAYS));
        SmartPlaylistRule rule = SmartPlaylistRule.builder(100).musicFolderId(folder.getId()).starred(true)
                .notPlayedWithin(Period.SIX_MONTHS).build();

        playlistId = smartPlaylistService.create(USER, "Forgotten favourites", rule);

        assertEquals(Set.of(neverPlayed.getId()), playlistSongs());
        Playlist created = playlistRepository.findById(playlistId).orElseThrow();
        assertTrue(created.isSmart());
        assertEquals(1, created.getFileCount());
        assertEquals(rule, smartPlaylistService.getRule(created).orElseThrow());
        assertEquals(List.of(created), playlistService.getSmartPlaylists());

        // nothing changed: the playlist keeps its changed time, but was refreshed
        assertFalse(smartPlaylistService.refresh(playlistId));
        Playlist unchanged = playlistRepository.findById(playlistId).orElseThrow();
        assertEquals(created.getChanged(), unchanged.getChanged());
        assertTrue(unchanged.getSmartRefreshed().isAfter(created.getSmartRefreshed()));

        mediaFileService.starMediaFiles(List.of(notStarred.getId()), USER);
        setLastPlayed(playedLately, Instant.now().minus(400, ChronoUnit.DAYS));
        assertTrue(smartPlaylistService.refresh(playlistId));
        assertEquals(Set.of(neverPlayed.getId(), playedLately.getId(), notStarred.getId()), playlistSongs());

        // shrinks again, down to nothing
        mediaFileService.unstarMediaFiles(songs.stream().map(MediaFile::getId).toList(), USER);
        assertTrue(smartPlaylistService.refresh(playlistId));
        assertEquals(Set.of(), playlistSongs());
        assertEquals(0, playlistRepository.findById(playlistId).orElseThrow().getFileCount());
    }

    @Test
    void sizeLimitsTheSongs() {
        playlistId = smartPlaylistService.create(USER, "Two songs", SmartPlaylistRule.builder(2).build());

        assertEquals(2, playlistSongs().size());
    }

    @Test
    void theRuleCanBeChanged() {
        playlistId = smartPlaylistService.create(USER, "Two songs", SmartPlaylistRule.builder(2).build());
        SmartPlaylistRule rule = SmartPlaylistRule.builder(3).order(Order.NEWEST).build();

        smartPlaylistService.update(playlistId, rule);

        assertEquals(3, playlistSongs().size());
        assertEquals(rule, smartPlaylistService.getRule(playlistService.getPlaylist(playlistId)).orElseThrow());
        assertEquals("Two songs", playlistService.getPlaylist(playlistId).getName());

        // songs can't be picked now: they stay, and the next check tries again rather than the next day
        mediaFolderService.setMusicFoldersForUser(USER, List.of());
        smartPlaylistService.update(playlistId, SmartPlaylistRule.builder(1).build());
        assertEquals(3, playlistSongs().size());
        assertNull(playlistRepository.findById(playlistId).orElseThrow().getSmartRefreshed());
        mediaFolderService.setMusicFoldersForUser(USER, List.of(folder.getId()));
        smartPlaylistService.refreshDue();
        assertEquals(1, playlistSongs().size());

        // a normal playlist does not become a smart one
        int normal = playlistService.createPlaylist("Normal", false, USER).getId();
        smartPlaylistService.update(normal, rule);
        assertFalse(playlistRepository.findById(normal).orElseThrow().isSmart());
        playlistService.deletePlaylist(normal);
    }

    private void change(MediaFile song, Consumer<MediaFile> change) {
        MediaFile stored = mediaFileRepository.findById(song.getId()).orElseThrow();
        change.accept(stored);
        mediaFileRepository.save(stored);
    }

    /** The ids of the songs that match, in order. */
    private List<Integer> matches(SmartPlaylistRule.Builder rule) {
        return mediaFileService.getRandomSongs(rule.musicFolderId(folder.getId()).build().toCriteria(List.of(folder), Instant.now()), USER)
                .stream().map(MediaFile::getId).toList();
    }

    @Test
    void songsAreFilteredByTheirProperties() {
        Instant longAgo = Instant.now().minus(900, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS);
        songs.forEach(song -> change(song, s -> {
            s.setCreated(longAgo);
            s.setArtist("Someone");
            s.setAlbumArtist(null);
            s.setDuration(240.0);
            s.setBitRate(192);
            s.setFormat("mp3");
        }));
        Integer first = songs.get(0).getId();
        Integer second = songs.get(1).getId();
        change(songs.get(0), s -> {
            s.setCreated(Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS));
            s.setArtist("The 100% Band");
            s.setDuration(239.0);
            s.setBitRate(900);
            s.setFormat("flac");
        });
        change(songs.get(1), s -> {
            s.setAlbumArtist("Various 100x");
            s.setDuration(601.0);
            s.setBitRate(128);
            s.setFormat("wav");
        });

        assertEquals(List.of(first), matches(SmartPlaylistRule.builder(100).addedWithin(Period.WEEK)));
        assertEquals(List.of(), matches(SmartPlaylistRule.builder(100).addedWithin(Period.DAY)));
        assertEquals(Set.of(first, second), Set.copyOf(matches(SmartPlaylistRule.builder(100).artist("100"))));
        assertEquals(List.of(first), matches(SmartPlaylistRule.builder(100).artist("100% BAND")));
        assertEquals(List.of(first), matches(SmartPlaylistRule.builder(100).minutes(null, 4)));
        assertEquals(List.of(second), matches(SmartPlaylistRule.builder(100).minutes(10, null)));
        assertEquals(List.of(first), matches(SmartPlaylistRule.builder(100).bitRate(320, null)));
        assertEquals(List.of(second), matches(SmartPlaylistRule.builder(100).bitRate(null, 191)));
        assertEquals(Set.of(first, second), Set.copyOf(matches(SmartPlaylistRule.builder(100).format("lossless"))));
        assertEquals(List.of(first), matches(SmartPlaylistRule.builder(100).format("flac")));
    }

    @Test
    void orderedPlaylistsFollowTheOrder() {
        songs.forEach(song -> change(song, s -> {
            s.setPlayCount(0);
            s.setLastPlayed(null);
        }));
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (int i = 0; i < 3; i++) {
            int nr = i;
            change(songs.get(i), s -> {
                s.setPlayCount(nr);
                s.setCreated(now.plus(nr + 1, ChronoUnit.DAYS));
                s.setLastPlayed(nr == 0 ? null : now.minus(nr, ChronoUnit.HOURS));
            });
        }
        Integer id0 = songs.get(0).getId();
        Integer id1 = songs.get(1).getId();
        Integer id2 = songs.get(2).getId();
        assertEquals(List.of(id2, id1, id0), matches(SmartPlaylistRule.builder(3).order(Order.NEWEST)));
        assertEquals(List.of(id1, id2), matches(SmartPlaylistRule.builder(3).order(Order.RECENTLY_PLAYED)));

        playlistId = smartPlaylistService.create(USER, "Most played",
                SmartPlaylistRule.builder(3).musicFolderId(folder.getId()).order(Order.MOST_PLAYED).build());
        assertEquals(List.of(id2, id1), playlistOrder());
        assertFalse(smartPlaylistService.refresh(playlistId));

        // the same songs in another order
        change(songs.get(1), s -> s.setPlayCount(9));
        assertTrue(smartPlaylistService.refresh(playlistId));
        assertEquals(List.of(id1, id2), playlistOrder());
    }

    private List<Integer> playlistOrder() {
        return playlistService.getFilesInPlaylist(playlistId).stream().map(MediaFile::getId).toList();
    }

    @Test
    void missingSongsAreReplacedWithAnotherCopy() {
        MediaFile missing = songs.get(0);
        MediaFile copy = songs.get(1);
        MediaFile other = songs.get(2);
        for (MediaFile song : List.of(missing, copy)) {
            change(song, s -> {
                s.setArtist("Same Artist");
                s.setTitle("Same Title");
                s.setDuration(200.0);
            });
        }
        change(missing, s -> s.setPresent(false));
        playlistId = playlistService.createPlaylist("Normal", false, USER).getId();
        playlistService.setFilesInPlaylist(playlistId, Stream.of(missing, other, other)
                .map(s -> mediaFileRepository.findById(s.getId()).orElseThrow()).toList());

        assertEquals(3, playlistRepository.findById(playlistId).orElseThrow().getFileCount());
        assertEquals(List.of(other.getId(), other.getId()), playlistOrder());

        Report report = playlistTidyService.check(playlistId, USER);

        assertEquals(2, report.total());
        assertEquals(copy.getId(), report.issues().get(0).replacement().id());
        assertEquals(Problem.REPEATED, report.issues().get(1).problem());
        assertTrue(playlistTidyService.apply(playlistId, report.issues().stream()
                .map(i -> new Fix(i.index(), i.song().id(), i.replacement() == null ? null : i.replacement().id())).toList(), USER));
        assertEquals(List.of(copy.getId(), other.getId()), playlistOrder());
        assertEquals(0, playlistTidyService.check(playlistId, USER).total());
    }
}
