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

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.entity.Share;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.ShareService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ShareUploadTest {

    private static final String SHARER = "uploadsharer";
    private static final String UPLOADER = "onlyuploader";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private MediaFolderService mediaFolderService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private ShareService shareService;

    @TempDir
    private static Path tempDir;
    @TempDir
    private Path music;
    private MusicFolder folder;
    private final MockHttpSession session = new MockHttpSession();

    @BeforeAll
    static void setup() {
        System.setProperty("airsonic.home", tempDir.toString());
    }

    @BeforeEach
    void createUsersAndFolder() {
        createUser(SHARER, User.Role.UPLOAD, User.Role.SHARE);
        createUser(UPLOADER, User.Role.UPLOAD);
        folder = new MusicFolder(music, "uploads" + music.getFileName(), MusicFolder.Type.MEDIA, true, Instant.now());
        mediaFolderService.createMusicFolder(folder);
        for (String username : List.of(SHARER, UPLOADER)) {
            mediaFolderService.setMusicFoldersForUser(username, List.of(folder.getId()));
        }
    }

    private void createUser(String username, User.Role... roles) {
        if (securityService.getUserByName(username) == null) {
            User user = new User(username, null);
            user.setRoles(Set.of(roles));
            securityService.createUser(user, "secret", "test");
        }
    }

    /** Uploads files and returns the upload that the result page offers to share. */
    private RecentUpload upload(String... names) throws Exception {
        var request = multipart("/upload");
        for (String name : names) {
            request.file(new MockMultipartFile("file", name, null, "content".getBytes()));
        }
        Map<?, ?> model = (Map<?, ?>) mvc.perform(request.param("dir", music.resolve("Incoming").toString()).session(session).with(csrf()))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("model");
        assertEquals(List.of(), model.get("exceptions"));
        return (RecentUpload) model.get("shareableUpload");
    }

    private List<Share> shares() {
        return shareService.getAllShares().stream().filter(s -> s.getUsername().equals(SHARER)).toList();
    }

    @Test
    @WithMockUser(username = SHARER, roles = {"USER", "UPLOAD", "SHARE"})
    void musicOfAnUploadIsSharedOnce() throws Exception {
        int before = shares().size();
        RecentUpload upload = upload("two.mp3", "one.mp3", "notes.txt");
        assertEquals(before, shares().size(), "uploading alone must not share anything");

        mvc.perform(post("/createShare").session(session).with(csrf()).param("upload", upload.id())).andExpect(status().isOk());
        List<Share> shares = shares();
        assertEquals(before + 1, shares.size());
        assertEquals(List.of("one.mp3", "two.mp3"),
                shareService.getSharedFiles(shares.get(before).getId(), List.of(folder)).stream()
                        .map(MediaFile::getPath).map(p -> Path.of(p).getFileName().toString()).toList());

        mvc.perform(post("/createShare").session(session).with(csrf()).param("upload", upload.id())).andExpect(redirectedUrl("shares.view"));
        assertEquals(before + 1, shares().size());
    }

    @Test
    @WithMockUser(username = SHARER, roles = {"USER", "UPLOAD", "SHARE"})
    void onlyTheLastUploadOfTheSessionCanBeShared() throws Exception {
        int before = shares().size();
        RecentUpload first = upload("first.mp3");
        assertNotNull(upload("second.mp3"));

        mvc.perform(post("/createShare").session(session).with(csrf()).param("upload", first.id())).andExpect(redirectedUrl("shares.view"));
        mvc.perform(post("/createShare").with(csrf()).param("upload", first.id())).andExpect(redirectedUrl("shares.view"));
        assertEquals(before, shares().size());
    }

    @Test
    @WithMockUser(username = SHARER, roles = {"USER", "UPLOAD", "SHARE"})
    void musicOutsideTheFoldersOfTheUserIsNotShared() throws Exception {
        int before = shares().size();
        RecentUpload upload = upload("hidden.mp3");
        mediaFolderService.setMusicFoldersForUser(SHARER, List.of());

        mvc.perform(post("/createShare").session(session).with(csrf()).param("upload", upload.id())).andExpect(redirectedUrl("shares.view"));
        assertEquals(before, shares().size());
    }

    @Test
    @WithMockUser(username = SHARER, roles = {"USER", "UPLOAD", "SHARE"})
    void uploadsWithoutMusicAreNotOffered() throws Exception {
        assertNull(upload("notes.txt"));
    }

    @Test
    @WithMockUser(username = UPLOADER, roles = {"USER", "UPLOAD"})
    void sharingAnUploadNeedsTheShareRole() throws Exception {
        assertNull(upload("mine.mp3"));
        assertEquals(true, Files.exists(music.resolve("Incoming/mine.mp3")));
        mvc.perform(post("/createShare").session(session).with(csrf()).param("upload", "any")).andExpect(status().isForbidden());
    }
}
