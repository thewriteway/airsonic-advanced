package org.airsonic.player.service;

import org.airsonic.player.command.PodcastSettingsCommand.PodcastRule;
import org.airsonic.player.domain.PodcastChannel;
import org.airsonic.player.domain.PodcastChannelRule;
import org.airsonic.player.domain.PodcastStatus;
import org.airsonic.player.service.podcast.PodcastDownloadClient;
import org.airsonic.player.service.podcast.PodcastRefresher;
import org.airsonic.player.service.websocket.AsyncWebSocketClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
public class PodcastManagementService {

    private static final Logger LOG = LoggerFactory.getLogger(PodcastManagementService.class);
    private static final String UPDATED_TOPIC = "/topic/podcasts/updated";

    @Autowired
    private SettingsService settingsService;

    @Autowired
    private PodcastPersistenceService podcastPersistenceService;

    @Autowired
    private TaskSchedulingService taskService;

    @Autowired
    private PodcastRefresher podcastRefresher;

    @Autowired
    private PodcastDownloadClient podcastDownloadClient;

    @Autowired
    private AsyncWebSocketClient asyncWebSocketClient;

    private Runnable defaultTask;

    @EventListener
    public void onApplicationEvent(ApplicationReadyEvent event) {
        defaultTask = () -> {
            LOG.info("Starting scheduled default Podcast refresh.");

            List<PodcastChannel> channelsWithoutRules = podcastPersistenceService.getChannelsWithoutRule();
            refreshChannels(channelsWithoutRules, true);
            LOG.info("Completed scheduled default Podcast refresh.");
        };
        init();
    }

    private void init() {
        try {
            // Clean up partial downloads and reset status
            podcastPersistenceService.cleanDownloadingEpisodes();
            List<Integer> resetedChannelIds = podcastPersistenceService.resetChannelStatus(PodcastStatus.DOWNLOADING);
            for (Integer channelId: resetedChannelIds) {
                asyncWebSocketClient.send(UPDATED_TOPIC, channelId);
            }
            schedule();
        } catch (Exception x) {
            LOG.error("Failed to initialize PodcastService", x);
        }
    }

    public synchronized void schedule() {
        // schedule for podcasts with rules
        podcastPersistenceService.getAllChannelRules().forEach(this::schedule);

        // default refresh for rest of the podcasts
        scheduleDefault();
    }

    private synchronized void schedule(PodcastChannelRule r) {
        int hoursBetween = r.getCheckInterval();

        if (hoursBetween == -1) {
            LOG.info("Automatic Podcast update disabled for podcast id {}", r.getId());
            unschedule(r.getId());
            return;
        }

        long initialDelayMillis = 5L * 60L * 1000L;
        Instant firstTime = Instant.now().plusMillis(initialDelayMillis);

        Runnable task = () -> {
            LOG.info("Starting scheduled Podcast refresh for podcast id {}.", r.getId());
            refreshChannel(r.getId(), true);
            LOG.info("Completed scheduled Podcast refresh for podcast id {}.", r.getId());
        };

        taskService.scheduleAtFixedRate("podcast-channel-refresh-" + r.getId(), task, firstTime, Duration.ofHours(hoursBetween), true);

        LOG.info("Automatic Podcast update for podcast id {} scheduled to run every {} hour(s), starting at {}", r.getId(), hoursBetween, firstTime);
    }

    public synchronized void scheduleDefault() {
        int hoursBetween = settingsService.getPodcastUpdateInterval();

        if (hoursBetween == -1) {
            LOG.info("Automatic default Podcast update disabled for podcasts");
            unschedule(-1);
            return;
        }

        long initialDelayMillis = 5L * 60L * 1000L;
        Instant firstTime = Instant.now().plusMillis(initialDelayMillis);

        taskService.scheduleAtFixedRate("podcast-channel-refresh--1", defaultTask, firstTime, Duration.ofHours(hoursBetween), true);

        LOG.info("Automatic default Podcast update scheduled to run every {} hour(s), starting at {}", hoursBetween, firstTime);
    }

    private void unschedule(Integer id) {
        taskService.unscheduleTask("podcast-channel-refresh-" + id);
    }


    public void refreshChannel(int channelId, boolean downloadEpisodes) {
        refreshChannels(Arrays.asList(podcastPersistenceService.getChannel(channelId)), downloadEpisodes);
    }

    public void refreshAllChannels(boolean downloadEpisodes) {
        refreshChannels(podcastPersistenceService.getAllChannels(), downloadEpisodes);
    }

    public void refreshChannelIds(final List<Integer> channelIds, final boolean downloadEpisodes) {
        List<PodcastChannel> channels = channelIds.stream().map(channelId -> podcastPersistenceService.getChannel(channelId))
            .filter(channel -> channel != null)
            .toList();
        refreshChannels(channels, downloadEpisodes);
    }

    /**
     * Create a channel from the given url
     *
     * @param url the url to create the channel from
     * @return the created channel
     */
    public PodcastChannel createChannel(String url) {
        return createChannel(url, null);
    }

    /**
     * Create a channel from the given url
     *
     * @param url      the url to create the channel from
     * @param username the user whose podcast page tells why if the podcast can't be added, or null for none
     * @return the created channel, or null if the url is not valid
     */
    public PodcastChannel createChannel(String url, String username) {
        PodcastChannel channel = podcastPersistenceService.createChannel(url);
        if (channel == null) {
            sendCreationFailure(username, url, "This is not a valid address");
            return null;
        }
        refreshAndFinish(channel, true, () -> {
            // a feed that cannot be fetched or parsed would otherwise stay behind as an untitled, broken channel
            LOG.warn("Removing podcast channel {} ({}) because its feed could not be loaded", channel.getId(), channel.getUrl());
            PodcastChannel failed = podcastPersistenceService.getChannel(channel.getId());
            deleteChannel(channel.getId());
            sendCreationFailure(username, url, failed == null ? null : failed.getErrorMessage());
        });
        return channel;
    }

    private void sendCreationFailure(String username, String url, String reason) {
        if (username != null) {
            asyncWebSocketClient.sendToUser(username, "/queue/podcasts/failed", new CreationFailure(url, reason));
        }
    }

    /**
     * Tells the podcast page that a podcast was not added.
     *
     * @param url    the address the user entered
     * @param reason why, or null if it is not known
     */
    public record CreationFailure(String url, String reason) {
    }

    /**
     * delete a channel.
     *
     * @param channelId the channel id
     */
    public void deleteChannel(int channelId) {
        if (podcastPersistenceService.deleteChannel(channelId)) {
            asyncWebSocketClient.send("/topic/podcasts/deleted", channelId);
        }
    }

    /**
     * Refresh the given channels
     *
     * @param channels the channels to refresh (must be persisted)
     * @param downloadEpisodes if true, download episodes
     */
    public void refreshChannels(final List<PodcastChannel> channels, final boolean downloadEpisodes) {
        channels.forEach(channel -> refreshAndFinish(channel, downloadEpisodes, null));
    }

    /**
     * @param onFailure what to do if the feed can't be loaded, or null to keep the channel and mark it as failed
     */
    private void refreshAndFinish(PodcastChannel channel, boolean downloadEpisodes, Runnable onFailure) {
        podcastRefresher.refresh(channel.getId(), downloadEpisodes).whenComplete((result, x) -> {
            if (x != null || !Boolean.TRUE.equals(result)) {
                if (onFailure != null) {
                    onFailure.run();
                } else if (x != null) {
                    LOG.error("Failed to refresh channel {}", channel.getId(), x);
                    podcastPersistenceService.setChannelError(channel, x.getMessage());
                    asyncWebSocketClient.send(UPDATED_TOPIC, channel.getId());
                }
                // otherwise the refresher has already marked the channel as failed
                return;
            }
            if (downloadEpisodes) {
                List<CompletableFuture<Void>> episodeFutures = podcastPersistenceService.getEpisodes(channel.getId())
                    .stream()
                    .filter(episode -> episode.getStatus() == PodcastStatus.NEW && episode.getUrl() != null)
                    .map(ep -> podcastDownloadClient.downloadEpisode(ep.getId()))
                    .toList();
                CompletableFuture.allOf(episodeFutures.toArray(new CompletableFuture[0])).join();
            }
            podcastPersistenceService.setChannelCompleted(channel);
            asyncWebSocketClient.send(UPDATED_TOPIC, channel.getId());
        });
    }

    /**
     * Create or update a channel rule
     * @param comamnd the command
     * @return the created or updated rule
     */
    public PodcastChannelRule createOrUpdateChannelRuleByCommand(PodcastRule comamnd) {
        PodcastChannelRule rule = podcastPersistenceService.createOrUpdateChannelRuleByCommand(comamnd);
        if (rule != null) {
            schedule(rule);
        }
        return rule;
    }

    /**
     * Delete a channel rule
     * @param Id the rule id
     */
    public void deleteChannelRule(Integer id) {
        if (podcastPersistenceService.deleteChannelRule(id))
            unschedule(id);
    }

}
