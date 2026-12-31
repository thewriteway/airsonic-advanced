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
 */
package org.airsonic.player.service;

import com.google.common.collect.ImmutableMap;
import org.airsonic.player.ajax.PlayQueueInfo;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.PlayQueue;
import org.airsonic.player.domain.PlayQueue.RepeatStatus;
import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.SavedPlayQueue;
import org.airsonic.player.domain.UserSettings;
import org.airsonic.player.repository.SavedPlayQueueRepository;
import org.airsonic.player.service.websocket.AsyncWebSocketClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlayQueueServiceTest {

    @Mock
    private JukeboxService jukeboxService;
    @Mock
    private AsyncWebSocketClient webSocketClient;
    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private SavedPlayQueueRepository savedPlayQueueRepository;

    @Mock
    private SecurityService securityService;
    @Mock
    private PersonalSettingsService personalSettingsService;

    @InjectMocks
    private PlayQueueService playQueueService;

    @Mock
    private Player mockedPlayer;
    @Mock
    private PlayQueue mockedPlayQueue;

    private ScheduledThreadPoolExecutor executor;

    @BeforeEach
    void setup() {
        executor = new ScheduledThreadPoolExecutor(1);
    }

    @AfterEach
    void teardown() {
        executor.shutdown();
    }



    @Nested
    class NonJukeboxTests {

        @BeforeEach
        void setup() {
            when(mockedPlayer.isJukebox()).thenReturn(false);
        }

        @Test
        void testStart() throws Exception {
            // given
            when(mockedPlayer.getPlayQueue()).thenReturn(mockedPlayQueue);
            when(mockedPlayer.getUsername()).thenReturn("testuser");
            when(mockedPlayer.getId()).thenReturn(1);

            // Verify websocketClient is called to send message
            when(webSocketClient.sendToUser(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

            // Test
            playQueueService.start(mockedPlayer);

            // then
            verify(mockedPlayQueue).setStatus(PlayQueue.Status.PLAYING);
            verify(webSocketClient).sendToUser("testuser", "/queue/playqueues/1/playstatus", PlayQueue.Status.PLAYING);
        }

        @Test
        void testStop() throws Exception {
            // given
            when(mockedPlayer.getPlayQueue()).thenReturn(mockedPlayQueue);
            when(mockedPlayer.getUsername()).thenReturn("testuser");
            when(mockedPlayer.getId()).thenReturn(1);

            // Verify websocketClient is called to send message
            when(webSocketClient.sendToUser(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

            // Test
            playQueueService.stop(mockedPlayer);

            // then
            verify(mockedPlayQueue).setStatus(PlayQueue.Status.STOPPED);
            verify(webSocketClient).sendToUser("testuser", "/queue/playqueues/1/playstatus", PlayQueue.Status.STOPPED);
        }

        @ParameterizedTest
        @CsvSource({
            "PLAYING, STOPPED",
            "STOPPED, PLAYING"
        })
        void testToggleStartStop(PlayQueue.Status initialStatus, PlayQueue.Status expectedStatus) throws Exception {
            // given
            when(mockedPlayer.getPlayQueue()).thenReturn(mockedPlayQueue);
            when(mockedPlayer.getUsername()).thenReturn("testuser");
            when(mockedPlayer.getId()).thenReturn(1);
            when(mockedPlayQueue.getStatus()).thenReturn(initialStatus);

            // Verify websocketClient is called to send message
            when(webSocketClient.sendToUser(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

            // Test
            playQueueService.toggleStartStop(mockedPlayer);

            // then
            verify(mockedPlayQueue).setStatus(expectedStatus);
            verify(webSocketClient).sendToUser("testuser", "/queue/playqueues/1/playstatus", expectedStatus);
        }

        @Test
        void testSkip() throws Exception {
            // given
            when(mockedPlayer.getPlayQueue()).thenReturn(mockedPlayQueue);
            when(mockedPlayer.getUsername()).thenReturn("testuser");
            when(mockedPlayer.getId()).thenReturn(1);
            when(mockedPlayQueue.getStatus()).thenReturn(PlayQueue.Status.PLAYING);
            when(webSocketClient.sendToUser(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));

            // when
            playQueueService.skip(mockedPlayer, 2, 3L);

            // then
            verify(webSocketClient).sendToUser("testuser", "/queue/playqueues/1/skip", ImmutableMap.of("index", 2, "offset", 3L));
            verify(webSocketClient).sendToUser("testuser", "/queue/playqueues/1/playstatus", PlayQueue.Status.PLAYING);
            verify(mockedPlayQueue).setIndex(2);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5})
    void testSavePlayQueueWithIndex(int index) throws Exception {
        // given
        when(mockedPlayer.getPlayQueue()).thenReturn(mockedPlayQueue);
        List<MediaFile> files = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            MediaFile mediaFile = new MediaFile();
            mediaFile.setId(i);
            files.add(mediaFile);
        }
        when(mockedPlayer.getUsername()).thenReturn("testuser");
        when(mockedPlayQueue.getFiles()).thenReturn(files);
        when(mockedPlayQueue.getFile(index)).thenReturn(files.get(index));
        when(savedPlayQueueRepository.findByUsername("testuser")).thenReturn(Optional.ofNullable(null));
        doAnswer(invocation -> {
            SavedPlayQueue savedPlayQueue = invocation.getArgument(0, SavedPlayQueue.class);
            savedPlayQueue.setId(1);
            return savedPlayQueue;
        }).when(savedPlayQueueRepository).save(any());

        // when
        playQueueService.savePlayQueue(mockedPlayer, index, 10L);

        // then
        ArgumentCaptor<SavedPlayQueue> captor = ArgumentCaptor.forClass(SavedPlayQueue.class);
        verify(savedPlayQueueRepository).save(captor.capture());
        SavedPlayQueue savedPlayQueue = captor.getValue();
        assertEquals("testuser", savedPlayQueue.getUsername());
        assertEquals(10L, savedPlayQueue.getPositionMillis());
        assertEquals(10, savedPlayQueue.getMediaFiles().size());
        assertEquals(index, savedPlayQueue.getCurrentMediaFile().getId());
        assertNotNull(savedPlayQueue.getChanged());
        assertEquals("testuser", savedPlayQueue.getChangedBy());
    }

    @Test
    void testSavePlayQueueWithMinusOneIndex() throws Exception {
        // given
        when(mockedPlayer.getPlayQueue()).thenReturn(mockedPlayQueue);
        List<MediaFile> files = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            MediaFile mediaFile = new MediaFile();
            mediaFile.setId(i);
            files.add(mediaFile);
        }
        when(mockedPlayer.getUsername()).thenReturn("testuser");
        when(mockedPlayQueue.getFiles()).thenReturn(files);
        doAnswer(invocation -> {
            SavedPlayQueue savedPlayQueue = invocation.getArgument(0, SavedPlayQueue.class);
            savedPlayQueue.setId(1);
            return savedPlayQueue;
        }).when(savedPlayQueueRepository).save(any());

        // when
        playQueueService.savePlayQueue(mockedPlayer, -1, 10L);

        // then
        ArgumentCaptor<SavedPlayQueue> captor = ArgumentCaptor.forClass(SavedPlayQueue.class);
        verify(savedPlayQueueRepository).save(captor.capture());
        verify(mockedPlayQueue, never()).getFile(anyInt());
        SavedPlayQueue savedPlayQueue = captor.getValue();
        assertEquals("testuser", savedPlayQueue.getUsername());
        assertEquals(10L, savedPlayQueue.getPositionMillis());
        assertEquals(10, savedPlayQueue.getMediaFiles().size());
        assertNull(savedPlayQueue.getCurrentMediaFile());
        assertNotNull(savedPlayQueue.getChanged());
        assertEquals("testuser", savedPlayQueue.getChangedBy());
    }

    @Nested
    class BroadcastTests {

        private final PlayQueue playQueue = new PlayQueue();

        @BeforeEach
        void setup() {
            when(mockedPlayer.getPlayQueue()).thenReturn(playQueue);
            when(mockedPlayer.getUsername()).thenReturn("testuser");
            when(mockedPlayer.getId()).thenReturn(1);
            when(webSocketClient.sendToUser(anyString(), anyString(), any())).thenReturn(CompletableFuture.completedFuture(null));
        }

        @Test
        void testClearBroadcastsUpdatedPlayQueue() {
            // given
            playQueue.addFiles(false, new MediaFile());

            // when
            playQueueService.clear(mockedPlayer);

            // then
            assertEquals(0, playQueue.size());
            ArgumentCaptor<PlayQueueInfo> infoCaptor = ArgumentCaptor.forClass(PlayQueueInfo.class);
            verify(webSocketClient).sendToUser(eq("testuser"), eq("/queue/playqueues/1/updated"), infoCaptor.capture());
            PlayQueueInfo info = infoCaptor.getValue();
            assertTrue(info.getEntries().isEmpty());
            assertEquals(playQueue.getStatus(), info.getPlayStatus());
            // nothing to start, so no skip message is sent to the player
            assertEquals(-1, info.getStartPlayerAt());
            verify(webSocketClient, never()).sendToUser(anyString(), eq("/queue/playqueues/1/skip"), any(), any());
        }

        @Test
        void testFilesFromForbiddenFoldersAreNotQueued() {
            MediaFile allowed = song(1);
            MediaFile forbidden = song(2);
            when(securityService.isFolderAccessAllowed(allowed, "testuser")).thenReturn(true);
            when(securityService.isFolderAccessAllowed(forbidden, "testuser")).thenReturn(false);
            when(mediaFileService.getMediaFile(1)).thenReturn(allowed);
            when(mediaFileService.getMediaFile(2)).thenReturn(forbidden);
            when(mediaFileService.getDescendantsOf(allowed, true)).thenReturn(List.of(allowed));
            when(mediaFileService.getDescendantsOf(forbidden, true)).thenReturn(List.of(forbidden));

            playQueueService.add(mockedPlayer, List.of(1, 2), null, false, true);
            assertEquals(List.of(allowed), playQueue.getFiles());

            when(mediaFileService.getRandomSongsForParent(forbidden, 5)).thenReturn(List.of(forbidden, allowed));
            playQueueService.playRandom(mockedPlayer, 2, 5, null);
            assertEquals(List.of(allowed), playQueue.getFiles());

            when(personalSettingsService.getUserSettings("testuser")).thenReturn(new UserSettings("testuser"));
            playQueueService.playMediaFile(mockedPlayer, 2, null);
            assertTrue(playQueue.getFiles().isEmpty());
        }

        @Test
        void testSavedQueueIsLoadedWithoutForbiddenFiles() {
            MediaFile allowed = song(1);
            MediaFile forbidden = song(2);
            when(securityService.isFolderAccessAllowed(allowed, "testuser")).thenReturn(true);
            when(securityService.isFolderAccessAllowed(forbidden, "testuser")).thenReturn(false);
            when(mediaFileService.checkLastModified(any())).thenAnswer(i -> i.getArgument(0));
            SavedPlayQueue saved = new SavedPlayQueue("testuser");
            saved.setMediaFiles(List.of(forbidden, allowed));
            when(savedPlayQueueRepository.findByUsername("testuser")).thenReturn(Optional.of(saved));

            playQueueService.loadSavedPlayQueue(mockedPlayer, null);

            assertEquals(List.of(allowed), playQueue.getFiles());
        }

        private static MediaFile song(int id) {
            MediaFile file = new MediaFile();
            file.setId(id);
            file.setPath(id + ".mp3");
            file.setMediaType(MediaFile.MediaType.MUSIC);
            return file;
        }

        @Test
        void testToggleRepeatSendsNextRepeatStatus() {
            // given
            playQueue.setRepeatStatus(RepeatStatus.OFF);

            // when
            playQueueService.toggleRepeat(mockedPlayer);

            // then
            RepeatStatus expected = RepeatStatus.getNext(RepeatStatus.OFF);
            assertEquals(expected, playQueue.getRepeatStatus());
            verify(webSocketClient).sendToUser("testuser", "/queue/playqueues/1/repeat", expected);
        }
    }
}
