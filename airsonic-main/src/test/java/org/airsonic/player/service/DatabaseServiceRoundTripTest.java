package org.airsonic.player.service;

import org.airsonic.player.config.AirsonicHomeConfig;
import org.airsonic.player.domain.Lyrics;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MediaFile.MediaType;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.MusicFolder.Type;
import org.airsonic.player.domain.UserTransferSnapshot;
import org.airsonic.player.repository.LyricsRepository;
import org.airsonic.player.repository.MediaFileRepository;
import org.airsonic.player.repository.MusicFolderRepository;
import org.airsonic.player.repository.UserTransferSnapshotRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What is exported must come back with an import, which replaces the whole database. */
@SpringBootTest
@EnableConfigurationProperties({ AirsonicHomeConfig.class })
class DatabaseServiceRoundTripTest {

    @TempDir
    private static Path home;
    @TempDir
    private Path musicDir;

    @Autowired
    private DatabaseService databaseService;
    @Autowired
    private LyricsRepository lyricsRepository;
    @Autowired
    private UserTransferSnapshotRepository snapshotRepository;
    @Autowired
    private MediaFileRepository mediaFileRepository;
    @Autowired
    private MusicFolderRepository musicFolderRepository;

    @BeforeAll
    static void setUp() {
        System.setProperty("airsonic.home", home.toString());
    }

    @AfterAll
    static void cleanUp() {
        System.clearProperty("airsonic.home");
    }

    @Test
    void lyricsAndTransferHistorySurviveExportAndImport() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        MusicFolder folder = musicFolderRepository.saveAndFlush(new MusicFolder(musicDir, "music", Type.MEDIA, true, now));
        MediaFile song = new MediaFile();
        song.setFolder(folder);
        song.setPath("song.mp3");
        song.setMediaType(MediaType.MUSIC);
        song.setIndexPath("song.mp3");
        song.setStartPosition(MediaFile.NOT_INDEXED);
        song.setCreated(now);
        song.setChanged(now);
        song.setLastScanned(now);
        song.setChildrenLastUpdated(now);
        song = mediaFileRepository.saveAndFlush(song);
        String text = "First line; with 'quotes' & <tags>\nZweite Zeile: \u00fcber\n\u6b4c\u8a5e";
        lyricsRepository.saveAndFlush(new Lyrics(text, song.getId(), "test"));
        LocalDate day = LocalDate.of(2026, 12, 30);
        snapshotRepository.saveAndFlush(new UserTransferSnapshot("admin", day, 1L, 2L, 3L));

        Path zip = databaseService.exportDB();
        Files.delete(zip);
        lyricsRepository.deleteAll();
        snapshotRepository.deleteAll();
        databaseService.importDB(zip.getParent());

        assertFalse(mediaFileRepository.findById(song.getId()).isEmpty());
        assertEquals(text, lyricsRepository.findByMediaFileId(song.getId()).orElseThrow().getLyrics());
        assertEquals(3L, snapshotRepository.findByUsernameAndSnapshotDate("admin", day).orElseThrow().getBytesUploaded());
    }
}
