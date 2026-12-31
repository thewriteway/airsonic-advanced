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

import org.airsonic.player.command.PodcastSettingsCommand.PodcastRule;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.PodcastChannel;
import org.airsonic.player.domain.PodcastChannelRule;
import org.airsonic.player.domain.PodcastEpisode;
import org.airsonic.player.service.podcast.PodcastRefresher;
import org.airsonic.player.service.websocket.AsyncWebSocketClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class PodcastManagementServiceTestCase {

    @Mock
    private SettingsService settingsService;
    @Mock
    private TaskSchedulingService taskService;
    @Mock
    private AsyncWebSocketClient asyncWebSocketClient;
    @Mock
    private PodcastPersistenceService podcastPersistenceService;
    @Mock
    private PodcastRefresher podcastRefresher;

    @InjectMocks
    @Spy
    private PodcastManagementService podcastManagementService;

    @Mock
    private PodcastEpisode mockedEpisode;
    @Mock
    private MediaFile mockedMediaFile;
    @Mock
    private MusicFolder mockedMusicFolder;
    @Mock
    private PodcastChannel mockedChannel;

    @TempDir
    private Path tempFolder;

    // test data
    private PodcastChannelRule RULE_SCHEDULE = new PodcastChannelRule(1, 1, 1, 1);
    private PodcastRule RULE_SCHEDULE_COMMAND = new PodcastRule(RULE_SCHEDULE, "test");
    private PodcastChannelRule RULE_UNSCHEDULE = new PodcastChannelRule(2, -1, null, null);

    @Test
    void testCreateOrUpdateChannelRule() {
        // given
        // prepare instant
        when(podcastPersistenceService.createOrUpdateChannelRuleByCommand(RULE_SCHEDULE_COMMAND)).thenReturn(RULE_SCHEDULE);
        Instant now = Instant.parse("2020-01-01T00:00:00Z");
        Instant expectedFirstTime = Instant.parse("2020-01-01T00:05:00Z");

        try (MockedStatic<Instant> mockedInstant = Mockito.mockStatic(Instant.class, Mockito.CALLS_REAL_METHODS)) {
            mockedInstant.when(Instant::now).thenReturn(now);
            // when
            podcastManagementService.createOrUpdateChannelRuleByCommand(RULE_SCHEDULE_COMMAND);

            // then
            verify(taskService).scheduleAtFixedRate(eq("podcast-channel-refresh-1"), any(), eq(expectedFirstTime), eq(Duration.ofHours(1)), eq(true));
        }
    }

    @Test
    void testDeleteChannel() throws Exception {

        // given
        int channelId = 1;
        when(podcastPersistenceService.deleteChannel(channelId)).thenReturn(true);

        // when
        podcastManagementService.deleteChannel(channelId);

        // then
        verify(asyncWebSocketClient).send("/topic/podcasts/deleted", channelId);
    }

    @Test
    void testDeleteChannelRule() {
        // given
        when(podcastPersistenceService.deleteChannelRule(10)).thenReturn(true);

        // when
        podcastManagementService.deleteChannelRule(10);

        // then
        assertUnschedule(10); // assert call unschedule
    }

    @Test
    void testSchedule() {
        // given
        when(podcastPersistenceService.getAllChannelRules()).thenReturn(Arrays.asList(RULE_SCHEDULE, RULE_UNSCHEDULE));

        // config scheduleDefault to schedule
        when(settingsService.getPodcastUpdateInterval()).thenReturn(1);

        // prepare instant
        Instant now = Instant.parse("2020-01-01T00:00:00Z");
        Instant expectedFirstTime = Instant.parse("2020-01-01T00:05:00Z");


        try (MockedStatic<Instant> mockedInstant = Mockito.mockStatic(Instant.class, Mockito.CALLS_REAL_METHODS)) {
            mockedInstant.when(Instant::now).thenReturn(now);

            // when
            podcastManagementService.schedule();

            // then
            verify(taskService).scheduleAtFixedRate(eq("podcast-channel-refresh--1"), any(), eq(expectedFirstTime), eq(Duration.ofHours(1)), eq(true)); // assert scheduleDefault is called
            assertUnschedule(2); // schedule rule 2
            verify(taskService).scheduleAtFixedRate(eq("podcast-channel-refresh-1"), any(), eq(expectedFirstTime), eq(Duration.ofHours(1)), eq(true));
        }
    }

    @Test
    void testScheduleDefaultWithoutIntervalConfigShouldUnshcedule() {
        // given
        when(settingsService.getPodcastUpdateInterval()).thenReturn(-1);

        // when
        podcastManagementService.scheduleDefault();

        // then
        // unschedule should be called
        assertUnschedule(-1);
    }

    private void assertUnschedule(Integer id) {
        verify(taskService).unscheduleTask(eq("podcast-channel-refresh-" + id));
    }


    @Test
    void testScheduleDefaultWithIntervalConfigShouldSchedule() {
        // given
        when(settingsService.getPodcastUpdateInterval()).thenReturn(1);
        Instant now = Instant.parse("2020-01-01T00:00:00Z");
        Instant expectedFirstTime = Instant.parse("2020-01-01T00:05:00Z");

        // when
        try (MockedStatic<Instant> mockedInstant = Mockito.mockStatic(Instant.class, Mockito.CALLS_REAL_METHODS)) {
            mockedInstant.when(Instant::now).thenReturn(now);
            podcastManagementService.scheduleDefault();

            // then
            verify(taskService).scheduleAtFixedRate(eq("podcast-channel-refresh--1"), any(), eq(expectedFirstTime), eq(Duration.ofHours(1)), eq(true));
            verify(taskService, never()).unscheduleTask(anyString());
        }
    }

    @Test
    void testCreateChannelDeletesChannelWhenFeedCannotBeLoaded() {
        when(mockedChannel.getId()).thenReturn(5);
        when(podcastPersistenceService.createChannel("http://example.com/feed")).thenReturn(mockedChannel);
        when(podcastRefresher.refresh(5, true)).thenReturn(CompletableFuture.completedFuture(false));
        when(podcastPersistenceService.deleteChannel(5)).thenReturn(true);

        podcastManagementService.createChannel("http://example.com/feed");

        verify(podcastPersistenceService).deleteChannel(5);
        verify(asyncWebSocketClient).send("/topic/podcasts/deleted", 5);
        verify(podcastPersistenceService, never()).setChannelCompleted(any());
    }

    @Test
    void testCreateChannelTellsUserWhyFeedCannotBeLoaded() {
        PodcastChannel failed = new PodcastChannel("http://example.com/feed");
        failed.setErrorMessage("The server was not found");
        when(mockedChannel.getId()).thenReturn(5);
        when(podcastPersistenceService.createChannel("http://example.com/feed")).thenReturn(mockedChannel);
        when(podcastRefresher.refresh(5, true)).thenReturn(CompletableFuture.completedFuture(false));
        when(podcastPersistenceService.getChannel(5)).thenReturn(failed);

        podcastManagementService.createChannel("http://example.com/feed", "listener");

        verify(podcastPersistenceService).deleteChannel(5);
        verify(asyncWebSocketClient).sendToUser("listener", "/queue/podcasts/failed",
                new PodcastManagementService.CreationFailure("http://example.com/feed", "The server was not found"));
    }

    @Test
    void testCreateChannelTellsUserAboutInvalidAddress() {
        when(podcastPersistenceService.createChannel("no address")).thenReturn(null);

        podcastManagementService.createChannel("no address", "listener");

        verify(asyncWebSocketClient).sendToUser("listener", "/queue/podcasts/failed",
                new PodcastManagementService.CreationFailure("no address", "This is not a valid address"));
    }

    @Test
    void testCreateChannelKeepsChannelWhenFeedLoads() {
        when(mockedChannel.getId()).thenReturn(5);
        when(podcastPersistenceService.createChannel("http://example.com/feed")).thenReturn(mockedChannel);
        when(podcastRefresher.refresh(5, true)).thenReturn(CompletableFuture.completedFuture(true));
        when(podcastPersistenceService.getEpisodes(5)).thenReturn(List.of());

        podcastManagementService.createChannel("http://example.com/feed");

        verify(podcastPersistenceService, never()).deleteChannel(anyInt());
        verify(podcastPersistenceService).setChannelCompleted(mockedChannel);
    }

    @Test
    void testFailedRefreshDoesNotMarkChannelCompleted() {
        when(mockedChannel.getId()).thenReturn(5);
        when(podcastRefresher.refresh(5, true)).thenReturn(CompletableFuture.completedFuture(false));

        podcastManagementService.refreshChannels(List.of(mockedChannel), true);

        verify(podcastPersistenceService, never()).setChannelCompleted(any());
        verify(podcastPersistenceService, never()).deleteChannel(anyInt());
    }

    @Test
    void testRefreshExceptionMarksChannelAsError() {
        when(mockedChannel.getId()).thenReturn(5);
        when(podcastRefresher.refresh(5, false)).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("boom")));

        podcastManagementService.refreshChannels(List.of(mockedChannel), false);

        verify(podcastPersistenceService).setChannelError(mockedChannel, "boom");
        verify(podcastPersistenceService, never()).setChannelCompleted(any());
    }

}
