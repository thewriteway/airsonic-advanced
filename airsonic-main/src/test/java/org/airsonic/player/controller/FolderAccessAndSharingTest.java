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

import org.airsonic.player.ajax.MediaFileWSController;
import org.airsonic.player.command.EditTagsCommand;
import org.airsonic.player.command.MusicFolderSettingsCommand.MusicFolderInfo;
import org.airsonic.player.domain.Album;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.entity.Share;
import org.airsonic.player.repository.AlbumRepository;
import org.airsonic.player.service.AlbumService;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.airsonic.player.service.ShareService;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZMethod;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What users may access, share and upload, across several music folders.
 */
@SpringBootTest
@AutoConfigureMockMvc
class FolderAccessAndSharingTest {

    private static final Path MEDIAS = Paths.get("src", "test", "resources", "MEDIAS");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private MediaFolderService mediaFolderService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private SettingsService settingsService;
    @Autowired
    private ShareService shareService;
    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private AlbumService albumService;
    @Autowired
    private AlbumRepository albumRepository;
    @Autowired
    private MediaFileWSController mediaFileWSController;

    @TempDir
    private static Path home;
    @TempDir
    private Path allowedPath;
    @TempDir
    private Path otherPath;
    private MusicFolder allowed;
    private MusicFolder other;
    private String username;

    @BeforeAll
    static void setup() {
        System.setProperty("airsonic.home", home.toString());
    }

    @BeforeEach
    void createUserAndFolders() {
        username = "user" + System.nanoTime();
        createUser(username);
        allowed = createFolder(allowedPath);
        other = createFolder(otherPath);
        if (!securityService.checkDefaultAdminCredsPresent()) {
            securityService.recoverCredential("admin", "admin", "Test admin credential");
        }
    }

    private void createUser(String name) {
        User user = new User(name, null);
        user.setRoles(Set.of(User.Role.STREAM));
        securityService.createUser(user, "secret", "test");
    }

    private MusicFolder createFolder(Path path) {
        MusicFolder folder = new MusicFolder(path, "music" + path.getFileName(), MusicFolder.Type.MEDIA, true, Instant.now());
        mediaFolderService.createMusicFolder(folder);
        return folder;
    }

    private MediaFile addSong(Path root, String name) throws IOException {
        Path song = root.resolve(name);
        Files.createDirectories(song.getParent());
        Files.copy(MEDIAS.resolve("piano.mp3"), song);
        return mediaFileService.getMediaFile(song);
    }

    private Set<Integer> foldersOf(String name) {
        mediaFolderService.clearMusicFolderCache();
        return Set.copyOf(MusicFolder.toIdList(mediaFolderService.getMusicFoldersForUser(name)));
    }

    private ResultActions rest(String method, String user, String password, String... params) throws Exception {
        var request = get("/rest/" + method).param("u", user).param("p", password).param("v", "1.15.0").param("c", "test").param("f", "json");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andExpect(status().isOk());
    }

    private ResultActions restAsAdmin(String method, String... params) throws Exception {
        return rest(method, "admin", "admin", params);
    }

    @Test
    void updatingAUserKeepsAccessToAnUnmountedFolder() throws Exception {
        mediaFolderService.setMusicFoldersForUser(username, List.of(allowed.getId(), other.getId()));
        Path unmounted = otherPath.resolveSibling(otherPath.getFileName() + "-unmounted");
        Files.move(otherPath, unmounted);
        try {
            restAsAdmin("updateUser", "username", username, "email", "new@example.com")
                    .andExpect(jsonPath("$.subsonic-response.status").value("ok"));
        } finally {
            Files.move(unmounted, otherPath);
        }
        assertEquals(Set.of(allowed.getId(), other.getId()), foldersOf(username));
    }

    @Test
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "SETTINGS"})
    void savingTheUserPageKeepsAccessToADisabledFolderOnly() throws Exception {
        MusicFolder disabled = createFolder(Files.createDirectory(home.resolve("disabled" + username)));
        mediaFolderService.setMusicFoldersForUser(username, List.of(allowed.getId(), other.getId(), disabled.getId()));
        setEnabled(disabled, false);

        // the page doesn't offer the disabled folder; the other one is unticked
        mvc.perform(post("/userSettings").with(csrf()).param("username", username).param("streamRole", "true")
                .param("transcodeSchemeName", "OFF").param("allowedMusicFolderIds", String.valueOf(allowed.getId())))
                .andExpect(status().is3xxRedirection());

        setEnabled(disabled, true);
        assertEquals(Set.of(allowed.getId(), disabled.getId()), foldersOf(username));
    }

    @Test
    void aNewUserGetsNoAccessToADisabledFolder() throws Exception {
        setEnabled(other, false);
        restAsAdmin("createUser", "username", username + "new", "password", "secret", "email", "new@example.com",
                "musicFolderId", String.valueOf(allowed.getId())).andExpect(jsonPath("$.subsonic-response.status").value("ok"));

        setEnabled(other, true);
        assertEquals(Set.of(allowed.getId()), foldersOf(username + "new"));
    }

    private void setEnabled(MusicFolder folder, boolean enabled) {
        folder.setEnabled(enabled);
        mediaFolderService.updateMusicFolderByInfo(new MusicFolderInfo(folder, false, null));
    }

    @Test
    void unsupportedBitRateLeavesTheUserUnchanged() throws Exception {
        restAsAdmin("updateUser", "username", username, "adminRole", "true", "maxBitRate", "100")
                .andExpect(jsonPath("$.subsonic-response.error.message").value("Unsupported maxBitRate: 100"));
        assertFalse(securityService.getUserByName(username).isAdminRole());

        restAsAdmin("updateUser", "username", username, "adminRole", "true", "maxBitRate", "128")
                .andExpect(jsonPath("$.subsonic-response.status").value("ok"));
        assertTrue(securityService.getUserByName(username).isAdminRole());
    }

    @Test
    void songsAndAlbumsOfOtherFoldersAreNotListed() throws Exception {
        MediaFile visible = addSong(allowedPath, "album/visible.mp3");
        MediaFile hidden = addSong(otherPath, "album/hidden.mp3");
        for (MediaFile song : List.of(visible, hidden)) {
            song.setArtist(username);
            song.setAlbumArtist(username);
            song.setAlbumName("Shared");
            mediaFileService.updateMediaFile(song);
        }
        Album shared = albumRepository.save(new Album("album", "Shared", username, Instant.now(), Instant.now(), true, other));
        mediaFolderService.setMusicFoldersForUser(username, List.of(allowed.getId()));

        // the album has a song in a folder of the user
        rest("getAlbum", username, "secret", "id", String.valueOf(shared.getId()))
                .andExpect(jsonPath("$.subsonic-response.album.song.length()").value(1))
                .andExpect(jsonPath("$.subsonic-response.album.song[0].id").value(String.valueOf(visible.getId())));
        assertEquals(List.of(visible.getId()), mediaFileService.getSongsByArtist(0, 10, username, List.of(allowed)).stream()
                .map(MediaFile::getId).toList());

        // the web page may ask for several directories at once
        MediaFileWSController.MediaDirectoryRequest request = new MediaFileWSController.MediaDirectoryRequest();
        request.setIds(List.of(visible.getId(), hidden.getId()));
        var directory = (MediaFileWSController.MediaFileDirectoryEntry) mediaFileWSController.get(() -> username, request, null);
        assertEquals(List.of(visible.getId()), directory.getFiles().stream().map(f -> f.getId()).toList());

        // without any song the user may access, the album is refused
        visible.setAlbumName("Another");
        mediaFileService.updateMediaFile(visible);
        rest("getAlbum", username, "secret", "id", String.valueOf(shared.getId()))
                .andExpect(jsonPath("$.subsonic-response.error.code").value(50));
    }

    @Test
    void albumsByYearInReverseOrder() {
        for (int year : List.of(1991, 1999, 2010)) {
            Album album = new Album("album" + year, "Album " + year, username, Instant.now(), Instant.now(), true, allowed);
            album.setYear(year);
            albumRepository.save(album);
        }
        assertEquals(List.of(1999, 1991), albumService.getAlbumsByYear(0, 10, 2000, 1990, List.of(allowed)).stream()
                .map(Album::getYear).toList());
    }

    @Test
    void aChangedFolderKeepsTheDateItWasAdded() throws Exception {
        MediaFile album = mediaFileService.getParentOf(addSong(allowedPath, "album/song.mp3"));
        Instant added = mediaFileService.getMediaFile(album.getId(), true).getCreated();
        Instant changed = Instant.parse("2100-01-01T00:00:00Z");
        Files.setLastModifiedTime(album.getFullPath(), FileTime.from(changed));

        mediaFileService.refreshMediaFile(album);

        MediaFile refreshed = mediaFileService.getMediaFile(album.getId(), true);
        assertEquals(changed, refreshed.getChanged());
        assertEquals(added, refreshed.getCreated());
    }

    @Test
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "SHARE", "SETTINGS"})
    void savingTheSharesPageOnlyChangesWhatItShows() throws Exception {
        Share shown = createShare("shown.mp3");
        Share notShown = createShare("not shown.mp3");

        mvc.perform(post("/shares").with(csrf()).param("description[" + shown.getId() + "]", ""))
                .andExpect(status().is3xxRedirection());

        assertEquals(null, shareService.getShareById(shown.getId()).getDescription());
        assertEquals("original", shareService.getShareById(notShown.getId()).getDescription());
    }

    @Test
    void changingTheExpiryOfAShareKeepsItsDescription() throws Exception {
        Share share = createShare("expiring.mp3");

        restAsAdmin("updateShare", "id", String.valueOf(share.getId()), "expires", "4102444800000");
        Share updated = shareService.getShareById(share.getId());
        assertEquals("original", updated.getDescription());
        assertEquals(Instant.ofEpochMilli(4102444800000L), updated.getExpires());

        restAsAdmin("updateShare", "id", String.valueOf(share.getId()), "description", "changed");
        assertEquals("changed", shareService.getShareById(share.getId()).getDescription());
    }

    private Share createShare(String song) throws IOException {
        Share share = shareService.createShare(username, List.of(addSong(allowedPath, "shared/" + song)));
        share.setDescription("original");
        shareService.updateShare(share);
        return share;
    }

    @Test
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "COVERART"})
    void theTagEditorLeavesOutCueTracks() throws Exception {
        Files.copy(MEDIAS.resolve("flacWithCue").resolve("airsonic-test.flac"), allowedPath.resolve("whole.flac"));
        boolean cueIndexing = settingsService.getEnableCueIndexing();
        settingsService.setEnableCueIndexing(true);
        try {
            MediaFile dir = mediaFileService.getMediaFile(allowedPath);
            assertEquals(3, mediaFileService.getChildrenOf(dir, true, false, true, false).size());

            EditTagsCommand command = (EditTagsCommand) mvc
                    .perform(get("/editTags").param("id", String.valueOf(dir.getId())))
                    .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("command");
            assertEquals(1, command.getSongs().size());
            assertFalse(mediaFileService.getMediaFile(command.getSongs().get(0).getId()).isIndexedTrack());
        } finally {
            settingsService.setEnableCueIndexing(cueIndexing);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"zip", "7z", "rar"})
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "UPLOAD"})
    void unpackingDoesNotOverwriteFiles(String format) throws Exception {
        Path existing = Files.writeString(allowedPath.resolve("existing.txt"), "original");
        Map<String, String> entries = Map.of("existing.txt", "replaced", "new.txt", "added");
        byte[] archive = switch (format) {
            case "zip" -> zip(entries);
            case "7z" -> sevenZip(entries);
            default -> rar(entries);
        };

        Map<?, ?> model = (Map<?, ?>) mvc.perform(multipart("/upload").file(new MockMultipartFile("file", "a." + format, null, archive))
                .param("dir", allowedPath.toString()).param("unzip", "true").with(csrf()))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("model");

        assertEquals("original", Files.readString(existing));
        assertEquals("added", Files.readString(allowedPath.resolve("new.txt")));
        assertEquals(List.of(existing + ": File already exists"), model.get("exceptions"));
        assertEquals(List.of(allowedPath.resolve("new.txt")), model.get("unzippedFiles"));
    }

    private static byte[] zip(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue().getBytes(StandardCharsets.US_ASCII));
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] sevenZip(Map<String, String> entries) throws IOException {
        Path file = Files.createTempFile(home, "archive", ".7z");
        try (SevenZOutputFile out = new SevenZOutputFile(file.toFile())) {
            out.setContentCompression(SevenZMethod.COPY);
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                SevenZArchiveEntry archiveEntry = new SevenZArchiveEntry();
                archiveEntry.setName(entry.getKey());
                out.putArchiveEntry(archiveEntry);
                out.write(entry.getValue().getBytes(StandardCharsets.US_ASCII));
                out.closeArchiveEntry();
            }
        }
        return Files.readAllBytes(file);
    }

    /** Writes a RAR 4 archive with stored (uncompressed) files, as no library can create one. */
    private static byte[] rar(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00});
        out.write(rarBlock(ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 0).put((byte) 0x73).putShort((short) 0).putShort((short) 13)));
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            byte[] name = entry.getKey().getBytes(StandardCharsets.US_ASCII);
            byte[] data = entry.getValue().getBytes(StandardCharsets.US_ASCII);
            CRC32 crc = new CRC32();
            crc.update(data);
            int size = 32 + name.length;
            out.write(rarBlock(ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort((short) 0).put((byte) 0x74).putShort((short) 0x8000).putShort((short) size)
                    .putInt(data.length).putInt(data.length).put((byte) 2).putInt((int) crc.getValue()).putInt(0x58210000)
                    .put((byte) 20).put((byte) 0x30).putShort((short) name.length).putInt(0x20).put(name)));
            out.write(data);
        }
        out.write(rarBlock(ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 0).put((byte) 0x7B).putShort((short) 0x4000).putShort((short) 7)));
        return out.toByteArray();
    }

    private static byte[] rarBlock(ByteBuffer block) {
        CRC32 crc = new CRC32();
        crc.update(block.array(), 2, block.capacity() - 2);
        return block.putShort(0, (short) crc.getValue()).array();
    }
}
