/* This file is part of Airsonic.  Airsonic is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

 Airsonic is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.

 You should have received a copy of the GNU General Public License
 along with Airsonic.  If not, see <http://www.gnu.org/licenses/>.

 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.controller;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MediaFile.MediaType;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.PlayQueue;
import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.PlayerTechnology;
import org.airsonic.player.domain.RandomSearchCriteria;
import org.airsonic.player.domain.Transcoding;
import org.airsonic.player.domain.TransferStatus;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.VideoTranscodingSettings;
import org.airsonic.player.security.JWTAuthenticationToken;
import org.airsonic.player.service.AudioScrobblerService;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.airsonic.player.service.StatusService;
import org.airsonic.player.service.TranscodingService;
import org.airsonic.player.spring.KnownLengthInputStreamResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.ServletWebRequest;

import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Sindre Mehus
 * @version $Id$
 */
@ExtendWith(MockitoExtension.class)
public class StreamControllerTestCase {

    @Mock
    private StatusService statusService;
    @Mock
    private PlayerService playerService;
    @Mock
    private SecurityService securityService;
    @Mock
    private SettingsService settingsService;
    @Mock
    private TranscodingService transcodingService;
    @Mock
    private MediaFileService mediaFileService;

    @Mock
    private AudioScrobblerService audioScrobblerService;

    @TempDir
    private Path musicDir;

    @InjectMocks
    private StreamController streamController;

    /**
     * DLNA/UPnP res URLs carry a JWT for the "anonymous" subject, which has no user row.
     * Closing such a stream must still release its stream status.
     */
    @Test
    public void testCloseAnonymousJwtStreamRemovesStatus() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ext/stream");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MediaFile file = new MediaFile();
        file.setId(1);
        file.setMediaType(MediaType.MUSIC);
        file.setChanged(Instant.now());

        Player player = new Player();
        player.setUsername(User.USERNAME_ANONYMOUS);
        player.setPlayQueue(new PlayQueue());
        TransferStatus status = new TransferStatus(player);

        when(securityService.getCurrentUsername(request)).thenReturn(User.USERNAME_ANONYMOUS);
        when(securityService.getUserByName(User.USERNAME_ANONYMOUS)).thenReturn(null);
        when(playerService.getPlayer(request, response, User.USERNAME_ANONYMOUS, false, true)).thenReturn(player);
        when(mediaFileService.getMediaFile(1)).thenReturn(file);
        when(transcodingService.getParameters(file, player, null, null, null))
                .thenReturn(new TranscodingService.Parameters(file, null));
        when(transcodingService.getSuffix(player, file, null)).thenReturn("mp3");
        when(statusService.createStreamStatus(player)).thenReturn(status);

        JWTAuthenticationToken authentication = new JWTAuthenticationToken(User.USERNAME_ANONYMOUS, "jwt", "ext/stream?id=1");
        ResponseEntity<Resource> result = streamController.handleRequest(authentication, null, null, null,
                Optional.empty(), Optional.of(1), Optional.empty(), null, new ServletWebRequest(request, response));

        InputStream stream = result.getBody().getInputStream();
        stream.close();

        verify(statusService).removeStreamStatus(status);
        verify(securityService, never()).incrementBytesStreamed(anyString(), anyLong());
    }

    /**
     * iOS players send "Icy-MetaData: 1" with every request. A single file must still be served with its length,
     * or byte range requests (seeking) get the whole file from the start again.
     */
    @Test
    public void testSingleFileIgnoresShoutcastRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/rest/stream");
        request.addHeader("icy-metadata", "1");
        request.addParameter("c", "playSub_iPhone");
        MockHttpServletResponse response = new MockHttpServletResponse();

        MediaFile file = new MediaFile();
        file.setId(1);
        file.setMediaType(MediaType.MUSIC);
        file.setChanged(Instant.now());
        Player player = new Player();
        player.setUsername(User.USERNAME_ANONYMOUS);
        player.setPlayQueue(new PlayQueue());
        TranscodingService.Parameters parameters = new TranscodingService.Parameters(file, null);
        parameters.setExpectedLength(1234L);
        parameters.setRangeAllowed(true);

        when(securityService.getCurrentUsername(request)).thenReturn(User.USERNAME_ANONYMOUS);
        when(playerService.getPlayer(request, response, User.USERNAME_ANONYMOUS, false, true)).thenReturn(player);
        when(mediaFileService.getMediaFile(1)).thenReturn(file);
        when(transcodingService.getParameters(file, player, null, "raw", null)).thenReturn(parameters);
        when(transcodingService.getSuffix(player, file, "raw")).thenReturn("flac");
        when(statusService.createStreamStatus(player)).thenReturn(new TransferStatus(player));

        ResponseEntity<Resource> result = streamController.handleRequest(jwt(), null, "raw", null,
                Optional.empty(), Optional.of(1), Optional.empty(), null, new ServletWebRequest(request, response));

        assertNull(result.getHeaders().getFirst("icy-metaint"));
        assertInstanceOf(KnownLengthInputStreamResource.class, result.getBody());
        assertEquals(1234L, result.getBody().contentLength());
    }

    /** The continuous play queue stream (internet radio style players) still gets SHOUTcast titles. */
    @Test
    public void testPlayQueueStreamHonoursShoutcastRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/stream");
        request.addHeader("icy-metadata", "1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        Player player = new Player();
        player.setUsername(User.USERNAME_ANONYMOUS);
        player.setPlayQueue(new PlayQueue());

        when(securityService.getCurrentUsername(request)).thenReturn(User.USERNAME_ANONYMOUS);
        when(playerService.getPlayer(request, response, User.USERNAME_ANONYMOUS, false, true)).thenReturn(player);
        when(statusService.createStreamStatus(player)).thenReturn(new TransferStatus(player));

        ResponseEntity<Resource> result = streamController.handleRequest(jwt(), null, null, "mp3",
                Optional.empty(), Optional.empty(), Optional.empty(), null, new ServletWebRequest(request, response));

        assertNotNull(result.getHeaders().getFirst("icy-metaint"));
    }

    /** When a shuffle radio queue has ended, the next songs must match all its filters, those of the player's user included. */
    @Test
    public void testEndedShuffleRadioIsRefilledWithTheSameFilters() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/stream");
        MockHttpServletResponse response = new MockHttpServletResponse();

        RandomSearchCriteria criteria = new RandomSearchCriteria(10, null, null, null, List.of(),
                null, null, null, null, null, null, true, false, "flac");
        PlayQueue playQueue = new PlayQueue();
        playQueue.addFiles(false, new MediaFile());
        playQueue.setRandomSearchCriteria(criteria);
        // what the previous stream does when its last song ends
        playQueue.next();
        assertNull(playQueue.getCurrentFile());
        Player player = new Player();
        player.setUsername("owner");
        player.setPlayQueue(playQueue);
        MediaFile next = new MediaFile();
        next.setId(2);

        when(securityService.getCurrentUsername(request)).thenReturn(User.USERNAME_ANONYMOUS);
        when(playerService.getPlayer(request, response, User.USERNAME_ANONYMOUS, false, true)).thenReturn(player);
        when(statusService.createStreamStatus(player)).thenReturn(new TransferStatus(player));
        when(mediaFileService.getRandomSongs(criteria, "owner")).thenReturn(List.of(), List.of(next));

        // no song matches yet: the queue is kept and stays at its end, so the next request tries again
        streamController.handleRequest(jwt(), null, null, "mp3",
                Optional.empty(), Optional.empty(), Optional.empty(), null, new ServletWebRequest(request, response));

        assertEquals(1, playQueue.size());
        assertEquals(-1, playQueue.getIndex());

        streamController.handleRequest(jwt(), null, null, "mp3",
                Optional.empty(), Optional.empty(), Optional.empty(), null, new ServletWebRequest(request, response));

        assertEquals(List.of(next), playQueue.getFiles());
        assertEquals(0, playQueue.getIndex());
        assertSame(criteria, playQueue.getRandomSearchCriteria());
    }

    private static JWTAuthenticationToken jwt() {
        return new JWTAuthenticationToken(User.USERNAME_ANONYMOUS, "jwt", "rest/stream?id=1");
    }

    @Test
    public void testGetRequestedVideoSize() {
        StreamController controller = new StreamController();

        // Valid spec.
        assertEquals(new Dimension(123, 456), controller.getRequestedVideoSize("123x456"), "Wrong size.");
        assertEquals(new Dimension(456, 123), controller.getRequestedVideoSize("456x123"), "Wrong size.");
        assertEquals(new Dimension(1, 1), controller.getRequestedVideoSize("1x1"), "Wrong size.");
        // Missing spec.
        assertNull(controller.getRequestedVideoSize(null), "Wrong size.");

        // Invalid spec.
        assertNull(controller.getRequestedVideoSize("123"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("123x"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("x123"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("x"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("foo123x456bar"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("foo123x456"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("123x456bar"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("fooxbar"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("-1x1"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("1x-1"), "Wrong size.");

        // Too large.
        assertNull(controller.getRequestedVideoSize("3000x100"), "Wrong size.");
        assertNull(controller.getRequestedVideoSize("100x3000"), "Wrong size.");
    }

    @Test
    public void testGetSuitableVideoSize() {

        // 4:3 aspect rate
        doTestGetSuitableVideoSize(1280, 960, 200, 416, 312);
        doTestGetSuitableVideoSize(1280, 960, 300, 416, 312);
        doTestGetSuitableVideoSize(1280, 960, 400, 480, 360);
        doTestGetSuitableVideoSize(1280, 960, 500, 480, 360);
        doTestGetSuitableVideoSize(1280, 960, 600, 480, 360);
        doTestGetSuitableVideoSize(1280, 960, 700, 480, 360);
        doTestGetSuitableVideoSize(1280, 960, 800, 640, 480);
        doTestGetSuitableVideoSize(1280, 960, 900, 640, 480);
        doTestGetSuitableVideoSize(1280, 960, 1000, 640, 480);
        doTestGetSuitableVideoSize(1280, 960, 1100, 640, 480);
        doTestGetSuitableVideoSize(1280, 960, 1200, 768, 576);
        doTestGetSuitableVideoSize(1280, 960, 1500, 768, 576);
        doTestGetSuitableVideoSize(1280, 960, 1800, 768, 576);
        doTestGetSuitableVideoSize(1280, 960, 2000, 768, 576);

        // 16:9 aspect rate
        doTestGetSuitableVideoSize(1280, 720, 200, 416, 234);
        doTestGetSuitableVideoSize(1280, 720, 300, 416, 234);
        doTestGetSuitableVideoSize(1280, 720, 400, 480, 270);
        doTestGetSuitableVideoSize(1280, 720, 500, 480, 270);
        doTestGetSuitableVideoSize(1280, 720, 600, 480, 270);
        doTestGetSuitableVideoSize(1280, 720, 700, 480, 270);
        doTestGetSuitableVideoSize(1280, 720, 800, 640, 360);
        doTestGetSuitableVideoSize(1280, 720, 900, 640, 360);
        doTestGetSuitableVideoSize(1280, 720, 1000, 640, 360);
        doTestGetSuitableVideoSize(1280, 720, 1100, 640, 360);
        doTestGetSuitableVideoSize(1280, 720, 1200, 768, 432);
        doTestGetSuitableVideoSize(1280, 720, 1500, 768, 432);
        doTestGetSuitableVideoSize(1280, 720, 1800, 768, 432);
        doTestGetSuitableVideoSize(1280, 720, 2000, 768, 432);

        // Small original size.
        doTestGetSuitableVideoSize(100, 100, 1000, 100, 100);
        doTestGetSuitableVideoSize(100, 1000, 1000, 100, 1000);
        doTestGetSuitableVideoSize(1000, 100, 100, 1000, 100);

        // Unknown original size.
        doTestGetSuitableVideoSize(720, null, 200, 416, 234);
        doTestGetSuitableVideoSize(null, 540, 300, 416, 234);
        doTestGetSuitableVideoSize(null, null, 400, 480, 270);
        doTestGetSuitableVideoSize(720, null, 500, 480, 270);
        doTestGetSuitableVideoSize(null, 540, 600, 480, 270);
        doTestGetSuitableVideoSize(null, null, 700, 480, 270);
        doTestGetSuitableVideoSize(720, null, 1200, 768, 432);
        doTestGetSuitableVideoSize(null, 540, 1500, 768, 432);
        doTestGetSuitableVideoSize(null, null, 2000, 768, 432);

        // Odd original size.
        doTestGetSuitableVideoSize(203, 101, 1500, 204, 102);
        doTestGetSuitableVideoSize(464, 853, 1500, 464, 854);
    }

    private void doTestGetSuitableVideoSize(Integer existingWidth, Integer existingHeight, Integer maxBitRate,
            int expectedWidth, int expectedHeight) {
        Dimension dimension = TranscodingService.getSuitableVideoSize(existingWidth, existingHeight, maxBitRate);
        assertEquals(expectedWidth, dimension.width, "Wrong Width");
        assertEquals(expectedHeight, dimension.height, "Wrong Height");
    }

    @Test
    public void testIsPlayed() {
        // a tenth of the expected stream length counts as a play
        assertTrue(StreamController.isPlayed(400_000, 4_000_000L));
        assertFalse(StreamController.isPlayed(399_999, 4_000_000L));
        // a metadata probe of a file with unknown length does not
        assertFalse(StreamController.isPlayed(64 * 1024, null));
        assertTrue(StreamController.isPlayed(256 * 1024, null));
        assertFalse(StreamController.isPlayed(0, 0L));
    }

    /** Apps and playlist links need not limit the size or bit rate of a video. */
    @Test
    public void testVideoWithoutSizeOrBitRate() throws Exception {
        VideoTranscodingSettings settings = streamVideo(null, null, 100.0).getVideoTranscodingSettings();

        assertEquals(768, settings.getWidth());
        assertEquals(432, settings.getHeight());
    }

    /** ffmpeg starts at the offset itself, so nothing of its output may be skipped. */
    @Test
    public void testVideoOffsetIsAppliedOnce() throws Exception {
        assertTrue(StreamController.isOffsetAppliedByTranscoder(streamVideo("ffmpeg -ss %o -i %s -b %bk -", 30, 100.0)));
        assertFalse(StreamController.isOffsetAppliedByTranscoder(streamVideo("ffmpeg -i %s -b %bk -", 30, 100.0)));
        assertFalse(StreamController.isOffsetAppliedByTranscoder(streamVideo("ffmpeg -ss %o -i %s -b %bk -", null, 100.0)));
        assertFalse(StreamController.isOffsetAppliedByTranscoder(streamVideo(null, 30, 100.0)));
    }

    /** Streams a video and returns the parameters it was transcoded with; the content must be delivered from its start. */
    private TranscodingService.Parameters streamVideo(String command, Integer timeOffset, double duration) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/rest/stream");
        if (timeOffset != null) {
            request.setParameter("timeOffset", timeOffset.toString());
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MediaFile file = existingFile("video.avi");
        file.setMediaType(MediaType.VIDEO);
        file.setChanged(Instant.now());
        file.setDuration(duration);
        file.setWidth(1280);
        file.setHeight(720);
        Player player = new Player();
        player.setUsername(User.USERNAME_ANONYMOUS);
        player.setPlayQueue(new PlayQueue());
        AtomicReference<TranscodingService.Parameters> used = new AtomicReference<>();

        when(securityService.getCurrentUsername(request)).thenReturn(User.USERNAME_ANONYMOUS);
        when(playerService.getPlayer(request, response, User.USERNAME_ANONYMOUS, false, true)).thenReturn(player);
        when(mediaFileService.getMediaFile(1)).thenReturn(file);
        when(transcodingService.getParameters(eq(file), eq(player), isNull(), isNull(), any())).thenAnswer(i -> {
            TranscodingService.Parameters parameters = new TranscodingService.Parameters(file, i.getArgument(4));
            if (command != null) {
                parameters.setTranscoding(new Transcoding(null, "test", "avi", "mp4", command, null, null, true));
            }
            parameters.setExpectedLength(1000L);
            parameters.setRangeAllowed(true);
            used.set(parameters);
            return parameters;
        });
        when(transcodingService.getSuffix(player, file, null)).thenReturn("mp4");
        when(statusService.createStreamStatus(player)).thenReturn(new TransferStatus(player));

        ResponseEntity<Resource> result = streamController.handleRequest(jwt(), null, null, null,
                Optional.empty(), Optional.of(1), Optional.empty(), timeOffset == null ? null : timeOffset.doubleValue(),
                new ServletWebRequest(request, response));

        assertEquals(timeOffset == null ? 1000L : 700L, result.getBody().contentLength());
        return used.get();
    }

    /** Songs that were only started, or probed for their metadata, are not scrobbled; web players scrobble themselves. */
    @Test
    public void testOnlyPlayedSongsAreScrobbled() throws Exception {
        assertEquals(0, submissions(PlayerTechnology.EXTERNAL, 50));
        assertEquals(1, submissions(PlayerTechnology.EXTERNAL, 1000));
        assertEquals(0, submissions(PlayerTechnology.WEB, 1000));
    }

    /** The play queue leaves out files that do not exist. */
    private MediaFile existingFile(String name) throws IOException {
        if (Files.notExists(musicDir.resolve(name))) {
            Files.createFile(musicDir.resolve(name));
        }
        MusicFolder folder = new MusicFolder(musicDir, "music", MusicFolder.Type.MEDIA, true, Instant.now());
        folder.setId(1);
        MediaFile file = new MediaFile();
        file.setId(1);
        file.setFolder(folder);
        file.setPath(name);
        return file;
    }

    private int submissions(PlayerTechnology technology, int bytesRead) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ext/stream");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MediaFile file = existingFile("song.mp3");
        file.setMediaType(MediaType.MUSIC);
        file.setChanged(Instant.now());
        Player player = new Player();
        player.setUsername("user");
        player.setTechnology(technology);
        player.setPlayQueue(new PlayQueue());
        TranscodingService.Parameters parameters = new TranscodingService.Parameters(file, null);
        parameters.setExpectedLength(1000L);

        when(securityService.getCurrentUsername(request)).thenReturn("user");
        when(playerService.getPlayer(request, response, "user", false, true)).thenReturn(player);
        when(mediaFileService.getMediaFile(1)).thenReturn(file);
        when(transcodingService.getParameters(file, player, null, null, null)).thenReturn(parameters);
        when(transcodingService.getTranscodedInputStream(parameters)).thenReturn(new ByteArrayInputStream(new byte[1000]));
        when(transcodingService.getSuffix(player, file, null)).thenReturn("mp3");
        when(statusService.createStreamStatus(player)).thenReturn(new TransferStatus(player));
        clearInvocations(audioScrobblerService);

        ResponseEntity<Resource> result = streamController.handleRequest(jwt(), null, null, null,
                Optional.empty(), Optional.of(1), Optional.empty(), null, new ServletWebRequest(request, response));
        try (InputStream in = result.getBody().getInputStream()) {
            assertEquals(bytesRead, in.readNBytes(bytesRead).length);
        }

        return (int) mockingDetails(audioScrobblerService).getInvocations().stream()
                .filter(i -> Boolean.TRUE.equals(i.getArgument(2))).count();
    }
}
