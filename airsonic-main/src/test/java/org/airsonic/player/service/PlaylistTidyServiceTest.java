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
import org.airsonic.player.domain.MediaFile.MediaType;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.repository.MediaFileRepository;
import org.airsonic.player.service.PlaylistTidyService.Fix;
import org.airsonic.player.service.PlaylistTidyService.Issue;
import org.airsonic.player.service.PlaylistTidyService.Problem;
import org.airsonic.player.service.PlaylistTidyService.Report;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlaylistTidyServiceTest {

    private static final String USER = "user";
    private static final int ID = 7;

    @Mock
    private PlaylistService playlistService;
    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private MediaFolderService mediaFolderService;
    @Mock
    private SecurityService securityService;
    @Mock
    private MediaFileRepository mediaFileRepository;
    @Mock
    private MusicFolder folder;
    @InjectMocks
    private PlaylistTidyService service;

    @BeforeEach
    void setUp() {
        lenient().when(folder.getId()).thenReturn(1);
        lenient().when(mediaFolderService.getMusicFoldersForUser(USER)).thenReturn(List.of(folder));
        lenient().when(securityService.isFolderAccessAllowed(any(), eq(USER))).thenReturn(true);
    }

    private static MediaFile song(int id, String title, Double duration) {
        MediaFile file = new MediaFile();
        file.setId(id);
        file.setPath(title + id + ".mp3");
        file.setMediaType(MediaType.MUSIC);
        file.setArtist("Artist");
        file.setTitle(title);
        file.setAlbumName("Album");
        file.setDuration(duration);
        file.setBitRate(192);
        file.setPresent(true);
        return file;
    }

    private static MediaFile missing(int id, String title, Double duration) {
        MediaFile file = song(id, title, duration);
        file.setPresent(false);
        return file;
    }

    private void playlist(MediaFile... files) {
        when(playlistService.getFilesInPlaylist(ID, true)).thenReturn(List.of(files));
    }

    private void library(MediaFile... files) {
        when(mediaFileRepository.findByArtistInAndTitleIn(any(), any())).thenReturn(List.of(files));
        for (MediaFile file : files) {
            if (file.getFolder() == null) {
                file.setFolder(folder);
            }
        }
    }

    private static void assertIssue(int index, Problem problem, Integer sameAs, Integer replacement, Issue issue) {
        assertEquals(index, issue.index());
        assertEquals(problem, issue.problem());
        assertEquals(sameAs, issue.sameAs());
        assertEquals(replacement, issue.replacement() == null ? null : issue.replacement().id());
    }

    @Test
    void repeatedSongsAndCopiesAreFound() {
        MediaFile song = song(1, "Song", 200.0);
        MediaFile unknown = song(5, "Song", 200.0);
        unknown.setArtist(null);
        playlist(song, song(2, "Other", 200.0), song, song(3, " SONG", 204.0), song(4, "Song", 300.0), unknown);

        Report report = service.check(ID, USER);

        assertEquals(2, report.total());
        assertIssue(2, Problem.REPEATED, 0, null, report.issues().get(0));
        assertIssue(3, Problem.DUPLICATE, 0, null, report.issues().get(1));
        verifyNoInteractions(mediaFileRepository);
    }

    @Test
    void theBestCopyReplacesAMissingSong() {
        playlist(missing(1, "Song", 200.0));
        MediaFile otherAlbum = song(2, "Song", 200.0);
        otherAlbum.setAlbumName("Best of");
        otherAlbum.setBitRate(900);
        MediaFile live = song(3, "Song", 260.0);
        MediaFile podcast = song(4, "Song", 200.0);
        podcast.setMediaType(MediaType.PODCAST);
        MediaFile better = song(6, "Song", 201.0);
        better.setBitRate(320);
        library(otherAlbum, live, podcast, song(5, "Song", 201.0), better);

        Report report = service.check(ID, USER);

        assertEquals(1, report.total());
        assertIssue(0, Problem.MISSING, null, 6, report.issues().get(0));
    }

    @Test
    void onlyAvailableSongsAreOfferedAsReplacement() {
        playlist(missing(1, "Song", 200.0));
        MediaFile track = song(3, "Song", 200.0);
        track.setIndexPath("album.cue");
        MediaFile video = song(4, "Song", 200.0);
        video.setMediaType(MediaType.VIDEO);
        MediaFile hidden = song(5, "Song", 200.0);
        MusicFolder otherFolder = mock(MusicFolder.class);
        when(otherFolder.getId()).thenReturn(99);
        hidden.setFolder(otherFolder);
        library(missing(1, "Song", 200.0), missing(2, "Song", 200.0), track, video, hidden);

        assertIssue(0, Problem.MISSING, null, null, service.check(ID, USER).issues().get(0));
    }

    @Test
    void missingSongsThePlaylistHasAlreadyAreNotReplaced() {
        // the copy of the first is further down; the third needs the copy that already replaces the second
        playlist(missing(1, "Song", 200.0), missing(2, "Gone", 100.0), missing(3, "Gone", 101.0), song(4, "Song", 200.0));
        library(song(5, "Gone", 100.0));

        List<Issue> issues = service.check(ID, USER).issues();

        assertEquals(3, issues.size());
        assertIssue(0, Problem.MISSING, 3, null, issues.get(0));
        assertIssue(1, Problem.MISSING, null, 5, issues.get(1));
        assertIssue(2, Problem.MISSING, 1, null, issues.get(2));
    }

    @Test
    void missingSongsWithoutACopyAreReported() {
        playlist(missing(1, "Song", 200.0));
        library();

        assertIssue(0, Problem.MISSING, null, null, service.check(ID, USER).issues().get(0));
    }

    @Test
    void longReportsAreCut() {
        MediaFile song = song(1, "Song", 200.0);
        playlist(IntStream.range(0, 500).mapToObj(i -> song).toArray(MediaFile[]::new));

        Report report = service.check(ID, USER);

        assertEquals(499, report.total());
        assertEquals(PlaylistTidyService.MAX_ISSUES, report.issues().size());
    }

    @Test
    void fixesAreAppliedToTheChosenSongs() {
        MediaFile first = song(1, "First", 1.0);
        MediaFile last = song(3, "Last", 1.0);
        MediaFile copy = song(4, "Copy", 1.0);
        playlist(first, missing(2, "Gone", 1.0), first, last);
        when(mediaFileService.getMediaFile(4)).thenReturn(copy);

        assertTrue(service.apply(ID, List.of(new Fix(2, 1, null), new Fix(1, 2, 4)), USER));

        verify(playlistService).setFilesInPlaylist(ID, List.of(first, copy, last));
    }

    @Test
    void nothingIsAppliedToAnotherPlaylistThanWasChecked() {
        playlist(song(1, "First", 1.0), song(2, "Second", 1.0));

        assertFalse(service.apply(ID, List.of(new Fix(0, 1, null), new Fix(1, 9, null)), USER));
        assertFalse(service.apply(ID, List.of(new Fix(2, 1, null)), USER));
        assertFalse(service.apply(ID, List.of(new Fix(-1, 1, null)), USER));
        assertFalse(service.apply(ID, List.of(new Fix(0, 1, null), new Fix(0, 1, null)), USER));

        verify(playlistService, never()).setFilesInPlaylist(anyInt(), any());
    }

    @Test
    void replacementsMustBeAvailableToTheUser() {
        playlist(song(1, "First", 1.0));
        MediaFile forbidden = song(2, "Copy", 1.0);
        when(mediaFileService.getMediaFile(2)).thenReturn(forbidden);
        when(securityService.isFolderAccessAllowed(forbidden, USER)).thenReturn(false);
        when(mediaFileService.getMediaFile(3)).thenReturn(missing(3, "Copy", 1.0));
        assertNull(mediaFileService.getMediaFile(4));

        for (int id = 2; id <= 4; id++) {
            assertFalse(service.apply(ID, List.of(new Fix(0, 1, id)), USER));
        }

        verify(playlistService, never()).setFilesInPlaylist(anyInt(), any());
    }
}
