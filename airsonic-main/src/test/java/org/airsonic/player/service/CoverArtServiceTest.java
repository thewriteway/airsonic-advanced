/*
 * This file is part of Airsonic
 *
 *  Airsonic is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.

 * Airsonic is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.

 * You should have received a copy of the GNU General Public License
 * along with Airsonic.  If not, see <http://www.gnu.org/licenses/>.

 * Copyright 2023 (C) Y.Tory
 */

package org.airsonic.player.service;

import org.airsonic.player.config.AirsonicHomeConfig;
import org.airsonic.player.domain.Album;
import org.airsonic.player.domain.Artist;
import org.airsonic.player.domain.CoverArt;
import org.airsonic.player.domain.CoverArt.EntityType;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.repository.CoverArtRepository;
import org.airsonic.player.service.cache.CoverArtCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class CoverArtServiceTest {

    @Mock
    private CoverArtRepository coverArtRepository;

    @Mock
    private CoverArtCache coverArtCache;

    @Mock
    private MediaFolderService mediaFolderService;

    @Captor
    private ArgumentCaptor<Runnable> taskCaptor;

    @Mock
    private AirsonicHomeConfig homeConfig;

    @Mock
    private TaskSchedulingService taskSchedulingService;

    @TempDir
    private Path tempDir;

    @InjectMocks
    private CoverArtService coverArtService;

    @Mock
    private MusicFolder mockedFolder;

    @Mock
    private MediaFile mockedMediaFile;

    @Mock
    private Album mockedAlbum;

    @Mock
    private Artist mockedArtist;

    @Captor
    private ArgumentCaptor<CoverArt> coverArtCaptor;


    @Test
    public void testGetReturnsCachedCoverArt() {
        CoverArt coverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/image.jpg", null, false);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.of(coverArt));
        CoverArt result = coverArtService.getMediaFileArt(1);
        assertEquals(coverArt, result);
        verify(coverArtRepository, times(1)).findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1);
    }

    @Test
    public void testGetReturnsNullForNonexistentCoverArt() {
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.ofNullable(null));
        CoverArt result = coverArtService.getMediaFileArt(1);
        assertEquals(CoverArt.NULL_ART, result);
        verify(coverArtRepository, times(1)).findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1);
    }

    @ParameterizedTest
    @MethodSource("coverArtWithNullAndNULLART")
    public void testGetFullPathReturnsNullForNullCoverArt(CoverArt coverArt) {
        Path result = coverArtService.getFullPath(coverArt);
        assertNull(result);
    }

    @Test
    public void testGetFullPathReturnsRelativePathIfNoMusicFolderId() {
        CoverArt coverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/image.jpg", null, false);
        Path result = coverArtService.getFullPath(coverArt);
        assertEquals(Paths.get("path/to/image.jpg"), result);
    }

    @Test
    public void testGetFullPathReturnsFullPath() {
        CoverArt coverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/image.jpg", mockedFolder, false);
        when(mockedFolder.getPath()).thenReturn(Paths.get("music"));
        Path result = coverArtService.getFullPath(coverArt);
        assertEquals(Paths.get("music/path/to/image.jpg"), result);
    }

    @Test
    public void testGetFullPathWithTypeAndId() {
        CoverArt coverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/image.jpg", mockedFolder, false);
        when(mockedFolder.getPath()).thenReturn(Paths.get("music"));
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.of(coverArt));
        Path result = coverArtService.getMediaFileArtPath(1);
        assertEquals(Paths.get("music/path/to/image.jpg"), result);
    }

    private static Stream<CoverArt> coverArtWithNullAndNULLART() {
        return Stream.of(null, CoverArt.NULL_ART);
    }

    @Test
    public void testsaveWithCoverArt() {
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.empty());
        CoverArt coverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/image.jpg", mockedFolder, false);
        coverArtService.upsert(coverArt);
        verify(coverArtRepository, times(1)).save(coverArt);
    }

    @Test
    public void testUpsertUpdatesExistingCoverArtWithoutSave() {
        CoverArt existing = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/old-image.jpg", null, false);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.of(existing));
        CoverArt coverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/image.jpg", mockedFolder, true);
        coverArtService.upsert(coverArt);
        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertEquals("path/to/image.jpg", existing.getPath());
        assertEquals(mockedFolder, existing.getFolder());
        assertTrue(existing.getOverridden());
    }

    @Test
    void testExpunge() {
        coverArtService.expunge();
        verify(coverArtCache, times(1)).clear();
        verify(coverArtRepository, times(1)).deleteOrphaned(EntityType.ALBUM, EntityType.ARTIST, EntityType.MEDIA_FILE);
        verify(coverArtRepository, never()).findAll();
    }

    @Test
    void testDelete() {
        coverArtService.delete(EntityType.MEDIA_FILE, 1);
        verify(coverArtRepository, times(1)).deleteByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1);
    }


    @ParameterizedTest
    @MethodSource("coverArtWithNullAndNULLART")
    void testPersistIfNeededWithMediaFileWithoutCoverArtShouldDoNothing(CoverArt coverArt) {
        when(mockedMediaFile.getArt()).thenReturn(coverArt);
        coverArtService.persistIfNeeded(mockedMediaFile);
        verify(coverArtRepository, never()).save(any());
    }

    @Test
    void testPersistIfNeededWithMediaFileShouldNotOverrideOverriddenCoverArt() {
        MediaFile mediaFile = new MediaFile();
        mediaFile.setId(1);

        CoverArt existingCoverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/art.jpg", null, true);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.of(existingCoverArt));

        CoverArt artToPersist = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/updated-art.jpg", null, false);
        mediaFile.setArt(artToPersist);

        coverArtService.persistIfNeeded(mediaFile);

        verify(coverArtRepository).findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1);
        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(mediaFile.getArt());
    }

    @Test
    void testPersistIfNeededWithMediaFileShouldUpdateExistingCoverArt() {
        MediaFile mediaFile = new MediaFile();
        mediaFile.setId(1);

        CoverArt existingCoverArt = new CoverArt(1, EntityType.MEDIA_FILE, "path/to/art.jpg", null, false);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.of(existingCoverArt));

        CoverArt artToPersist = new CoverArt(-1, EntityType.MEDIA_FILE, "path/to/updated-art.jpg", null, false);
        mediaFile.setArt(artToPersist);

        coverArtService.persistIfNeeded(mediaFile);

        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(mediaFile.getArt());
        assertEquals("path/to/updated-art.jpg", existingCoverArt.getPath());
        assertFalse(existingCoverArt.getOverridden());
    }

    @Test
    void testPersistIfNeededWithMediaFileShouldSaveNewCoverArt() {
        MediaFile mediaFile = new MediaFile();
        mediaFile.setId(1);

        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 1)).thenReturn(Optional.empty());

        CoverArt artToPersist = new CoverArt(-1, EntityType.MEDIA_FILE, "path/to/updated-art.jpg", null, false);
        mediaFile.setArt(artToPersist);

        coverArtService.persistIfNeeded(mediaFile);

        verify(coverArtRepository).save(coverArtCaptor.capture());
        assertNull(mediaFile.getArt());
        CoverArt persistedCoverArt = coverArtCaptor.getValue();
        assertEquals(EntityType.MEDIA_FILE, persistedCoverArt.getEntityType());
        assertEquals(mediaFile.getId(), persistedCoverArt.getEntityId());
        assertEquals("path/to/updated-art.jpg", persistedCoverArt.getPath());
        assertFalse(persistedCoverArt.getOverridden());
    }

    @ParameterizedTest
    @MethodSource("coverArtWithNullAndNULLART")
    void testPersistIfNeededWithAlbumWithoutCoverArtShouldDoNothing(CoverArt coverArt) {
        when(mockedAlbum.getArt()).thenReturn(coverArt);
        coverArtService.persistIfNeeded(mockedAlbum);
        verify(coverArtRepository, never()).save(any());
    }

    @Test
    void testPersistIfNeededWithAlbumShouldNotOverrideOverriddenCoverArt() {
        Album album = new Album();
        album.setId(1);

        CoverArt existingCoverArt = new CoverArt(1, EntityType.ALBUM, "path/to/art.jpg", null, true);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.ALBUM, 1)).thenReturn(Optional.of(existingCoverArt));

        CoverArt artToPersist = new CoverArt(1, EntityType.ALBUM, "path/to/updated-art.jpg", null, false);
        album.setArt(artToPersist);

        coverArtService.persistIfNeeded(album);

        verify(coverArtRepository).findByEntityTypeAndEntityId(EntityType.ALBUM, 1);
        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(album.getArt());
    }

    @Test
    void testPersistIfNeededWithAlbumShouldUpdateExistingCoverArt() {
        Album album = new Album();
        album.setId(1);

        CoverArt existingCoverArt = new CoverArt(1, EntityType.ALBUM, "path/to/art.jpg", null, false);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.ALBUM, 1)).thenReturn(Optional.of(existingCoverArt));

        CoverArt artToPersist = new CoverArt(-1, EntityType.ALBUM, "path/to/updated-art.jpg", null, false);
        album.setArt(artToPersist);

        coverArtService.persistIfNeeded(album);

        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(album.getArt());
        assertEquals("path/to/updated-art.jpg", existingCoverArt.getPath());
        assertFalse(existingCoverArt.getOverridden());
    }

    @Test
    void testPersistIfNeededWithAlbumShouldSaveNewCoverArt() {
        Album album = new Album();
        album.setId(1);

        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.ALBUM, 1)).thenReturn(Optional.empty());

        CoverArt artToPersist = new CoverArt(-1, EntityType.ALBUM, "path/to/updated-art.jpg", null, false);
        album.setArt(artToPersist);

        coverArtService.persistIfNeeded(album);

        verify(coverArtRepository).save(coverArtCaptor.capture());
        assertNull(album.getArt());
        CoverArt persistedCoverArt = coverArtCaptor.getValue();
        assertEquals(EntityType.ALBUM, persistedCoverArt.getEntityType());
        assertEquals(album.getId(), persistedCoverArt.getEntityId());
        assertEquals("path/to/updated-art.jpg", persistedCoverArt.getPath());
        assertFalse(persistedCoverArt.getOverridden());
    }

    @ParameterizedTest
    @MethodSource("coverArtWithNullAndNULLART")
    void testPersistIfNeededWithArtistWithoutCoverArtShouldDoNothing(CoverArt coverArt) {
        when(mockedArtist.getArt()).thenReturn(coverArt);
        coverArtService.persistIfNeeded(mockedArtist);
        verify(coverArtRepository, never()).save(any());
    }

    @Test
    void testPersistIfNeededWithArtistShouldNotOverrideOverriddenCoverArt() {
        Artist artist = new Artist();
        artist.setId(1);

        CoverArt existingCoverArt = new CoverArt(1, EntityType.ARTIST, "path/to/art.jpg", null, true);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.ARTIST, 1)).thenReturn(Optional.of(existingCoverArt));

        CoverArt artToPersist = new CoverArt(1, EntityType.ARTIST, "path/to/updated-art.jpg", null, false);
        artist.setArt(artToPersist);

        coverArtService.persistIfNeeded(artist);

        verify(coverArtRepository).findByEntityTypeAndEntityId(EntityType.ARTIST, 1);
        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(artist.getArt());
    }

    @Test
    void testPersistIfNeededWithArtistShouldUpdateExistingCoverArt() {
        Artist artist = new Artist();
        artist.setId(1);

        CoverArt existingCoverArt = new CoverArt(1, EntityType.ARTIST, "path/to/art.jpg", null, false);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.ARTIST, 1)).thenReturn(Optional.of(existingCoverArt));

        CoverArt artToPersist = new CoverArt(-1, EntityType.ARTIST, "path/to/updated-art.jpg", null, false);
        artist.setArt(artToPersist);

        coverArtService.persistIfNeeded(artist);

        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(artist.getArt());
        assertEquals("path/to/updated-art.jpg", existingCoverArt.getPath());
        assertFalse(existingCoverArt.getOverridden());
    }

    @Test
    void testPersistIfNeededWithArtistShouldSaveNewCoverArt() {
        Artist artist = new Artist();
        artist.setId(1);

        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.ARTIST, 1)).thenReturn(Optional.empty());

        CoverArt artToPersist = new CoverArt(-1, EntityType.ARTIST, "path/to/updated-art.jpg", null, false);
        artist.setArt(artToPersist);

        coverArtService.persistIfNeeded(artist);

        verify(coverArtRepository).save(coverArtCaptor.capture());
        assertNull(artist.getArt());
        CoverArt persistedCoverArt = coverArtCaptor.getValue();
        assertEquals(EntityType.ARTIST, persistedCoverArt.getEntityType());
        assertEquals(artist.getId(), persistedCoverArt.getEntityId());
        assertEquals("path/to/updated-art.jpg", persistedCoverArt.getPath());
        assertFalse(persistedCoverArt.getOverridden());
    }

    private record Ref(EntityType entityType, Integer entityId, String path, Integer folderId)
            implements CoverArtRepository.ImageRef {
        public EntityType getEntityType() {
            return entityType;
        }

        public Integer getEntityId() {
            return entityId;
        }

        public String getPath() {
            return path;
        }

        public Integer getFolderId() {
            return folderId;
        }
    }

    private MusicFolder createFolder(int id, String name) throws Exception {
        return new MusicFolder(id, Files.createDirectories(tempDir.resolve(name)), name, MusicFolder.Type.MEDIA, true, Instant.now());
    }

    /** Creates the cached thumbnail of the given image, in one size directory. */
    private Path createThumbnail(MusicFolder folder, String path) throws Exception {
        Path home = Files.createDirectories(tempDir.resolve("home"));
        lenient().when(homeConfig.getAirsonicHome()).thenReturn(home);
        Path dir = Files.createDirectories(home.resolve("thumbs").resolve("160"));
        return Files.createFile(dir.resolve(CoverArtService.getThumbnailBaseName(CoverArt.imageKey(folder.getId(), path)) + ".jpeg"));
    }

    @Test
    void testPersistIfNeededRemovesArtOfDirectoryWithoutImage() throws Exception {
        MusicFolder folder = createFolder(1, "music");
        String path = "artist/album/cover.jpg";
        Path thumbnail = createThumbnail(folder, path);
        CoverArt folderArt = new CoverArt(10, EntityType.MEDIA_FILE, path, folder, false);
        CoverArt albumArt = new CoverArt(20, EntityType.ALBUM, path, folder, false);
        CoverArt artistArt = new CoverArt(30, EntityType.ARTIST, path, folder, false);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 10)).thenReturn(Optional.of(folderArt));
        when(coverArtRepository.findByFolderAndPath(folder, path)).thenReturn(List.of(folderArt, albumArt, artistArt));
        MediaFile dir = new MediaFile();
        dir.setId(10);
        dir.setArt(CoverArt.NULL_ART);

        coverArtService.persistIfNeeded(dir);

        verify(coverArtRepository).deleteAll(List.of(folderArt, albumArt, artistArt));
        verify(coverArtCache).removeCoverArt(albumArt);
        verify(coverArtRepository, never()).save(any(CoverArt.class));
        assertNull(dir.getArt());
        assertFalse(Files.exists(thumbnail));
    }

    @Test
    void testPersistIfNeededKeepsOverriddenArtWhoseImageExists() throws Exception {
        MusicFolder folder = createFolder(1, "music");
        String path = "album/cover.jpg";
        Files.createDirectories(folder.getPath().resolve("album"));
        Files.createFile(folder.getPath().resolve(path));
        CoverArt folderArt = new CoverArt(10, EntityType.MEDIA_FILE, path, folder, true);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 10)).thenReturn(Optional.of(folderArt));
        MediaFile dir = new MediaFile();
        dir.setId(10);
        dir.setArt(CoverArt.NULL_ART);

        coverArtService.persistIfNeeded(dir);

        verify(coverArtRepository, never()).deleteAll(any());
        assertNull(dir.getArt());
    }

    @Test
    void testPersistIfNeededRemovesUnmatchedImageButKeepsOverriddenCopies() throws Exception {
        // the image still exists, but the scanner no longer picks it, e.g. after the cover art file types changed
        MusicFolder folder = createFolder(1, "music");
        String path = "album/cover.jpg";
        Files.createDirectories(folder.getPath().resolve("album"));
        Files.createFile(folder.getPath().resolve(path));
        Path thumbnail = createThumbnail(folder, path);
        CoverArt folderArt = new CoverArt(10, EntityType.MEDIA_FILE, path, folder, false);
        CoverArt albumArt = new CoverArt(20, EntityType.ALBUM, path, folder, true);
        when(coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, 10)).thenReturn(Optional.of(folderArt));
        when(coverArtRepository.findByFolderAndPath(folder, path)).thenReturn(List.of(folderArt, albumArt));
        MediaFile dir = new MediaFile();
        dir.setId(10);
        dir.setArt(CoverArt.NULL_ART);

        coverArtService.persistIfNeeded(dir);

        verify(coverArtRepository).deleteAll(List.of(folderArt));
        assertTrue(Files.exists(thumbnail));
    }

    @Test
    void testExpungeDeletesArtWithMissingImages() throws Exception {
        MusicFolder music = createFolder(1, "music");
        MusicFolder unmounted = new MusicFolder(2, tempDir.resolve("unmounted"), "unmounted", MusicFolder.Type.MEDIA, true, Instant.now());
        Files.createDirectories(music.getPath().resolve("kept"));
        Files.createFile(music.getPath().resolve("kept/cover.jpg"));
        Path lostThumbnail = createThumbnail(music, "lost/cover.jpg");
        Path keptThumbnail = createThumbnail(music, "kept/cover.jpg");
        when(mediaFolderService.getAllMusicFolders(true, true, true)).thenReturn(List.of(music, unmounted));
        when(coverArtRepository.findAllImageRefs()).thenReturn(List.of(
                new Ref(EntityType.MEDIA_FILE, 10, "lost/cover.jpg", 1),
                new Ref(EntityType.ALBUM, 20, "lost/cover.jpg", 1),
                new Ref(EntityType.MEDIA_FILE, 11, "kept/cover.jpg", 1),
                new Ref(EntityType.MEDIA_FILE, 12, "gone/cover.jpg", 2)));
        when(coverArtRepository.deleteByEntityTypeAndEntityIdIn(any(), any())).thenReturn(1);

        coverArtService.expunge();

        verify(coverArtRepository).deleteByEntityTypeAndEntityIdIn(EntityType.MEDIA_FILE, List.of(10));
        verify(coverArtRepository).deleteByEntityTypeAndEntityIdIn(EntityType.ALBUM, List.of(20));
        verify(coverArtRepository, times(2)).deleteByEntityTypeAndEntityIdIn(any(), any());
        assertFalse(Files.exists(lostThumbnail));
        assertTrue(Files.exists(keptThumbnail));
    }

    @Test
    void testRemoveMissingImagesReportsWhatItChecked() throws Exception {
        MusicFolder music = createFolder(1, "music");
        MusicFolder unmounted = new MusicFolder(2, tempDir.resolve("unmounted"), "unmounted", MusicFolder.Type.MEDIA, true, Instant.now());
        // a folder that is missing but holds no cover art is no reason to warn
        MusicFolder podcasts = new MusicFolder(3, tempDir.resolve("podcasts"), "podcasts", MusicFolder.Type.PODCAST, true, Instant.now());
        Files.createDirectories(music.getPath().resolve("kept"));
        Files.createFile(music.getPath().resolve("kept/cover.jpg"));
        when(mediaFolderService.getAllMusicFolders(true, true, true)).thenReturn(List.of(music, unmounted, podcasts));
        when(coverArtRepository.findAllImageRefs()).thenReturn(List.of(
                new Ref(EntityType.MEDIA_FILE, 10, "lost/cover.jpg", 1),
                new Ref(EntityType.ALBUM, 20, "lost/cover.jpg", 1),
                new Ref(EntityType.MEDIA_FILE, 11, "kept/cover.jpg", 1),
                new Ref(EntityType.MEDIA_FILE, 12, "gone/cover.jpg", 2)));
        when(coverArtRepository.deleteByEntityTypeAndEntityIdIn(any(), any())).thenReturn(1);
        when(homeConfig.getAirsonicHome()).thenReturn(tempDir.resolve("home"));

        CoverArtService.MissingImageCheck check = coverArtService.removeMissingImages();

        // the shared image is looked for once, and the unmounted folder not at all
        assertEquals(2, check.checked());
        assertEquals(2, check.removed());
        assertEquals(1, check.unreachableFolders());
        verify(coverArtCache).clear();
        verify(coverArtRepository, never()).deleteOrphaned(any(), any(), any());
    }

    @Test
    void testStartMissingImageCheckRunsOneAtATime() {
        when(mediaFolderService.getAllMusicFolders(true, true, true)).thenReturn(List.of());

        assertTrue(coverArtService.startMissingImageCheck());
        assertTrue(coverArtService.isCheckingMissingImages());
        assertFalse(coverArtService.startMissingImageCheck());
        verify(taskSchedulingService).scheduleOnce(anyString(), taskCaptor.capture(), any(Instant.class), anyBoolean());
        assertNull(coverArtService.getLastMissingImageCheck());

        taskCaptor.getValue().run();

        assertFalse(coverArtService.isCheckingMissingImages());
        assertEquals(0, coverArtService.getLastMissingImageCheck().removed());
        assertTrue(coverArtService.startMissingImageCheck());
    }

    @Test
    void testStartMissingImageCheckCanRunAgainAfterAFailure() {
        when(mediaFolderService.getAllMusicFolders(true, true, true)).thenThrow(new IllegalStateException("database down"));

        assertTrue(coverArtService.startMissingImageCheck());
        verify(taskSchedulingService).scheduleOnce(anyString(), taskCaptor.capture(), any(Instant.class), anyBoolean());
        taskCaptor.getValue().run();

        assertFalse(coverArtService.isCheckingMissingImages());
        assertNull(coverArtService.getLastMissingImageCheck());
    }

}
