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
 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.service.scrobbler;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.util.Util;
import org.apache.hc.client5.http.ClientProtocolException;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.classic.methods.HttpUriRequest;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Provides services for "audioscrobbling" at listenbrainz.org.
 * <br/>
 * See https://listenbrainz.readthedocs.io/
 */
@Component
public class ListenBrainzScrobbler {

    private static final Logger LOG = LoggerFactory.getLogger(ListenBrainzScrobbler.class);
    private static final int MAX_PENDING_REGISTRATION = 2000;

    private RegistrationThread thread;
    private final LinkedBlockingQueue<RegistrationData> queue = new LinkedBlockingQueue<>();
    private final CloseableHttpClient httpClient;

    public ListenBrainzScrobbler(CloseableHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * Registers the given media file at listenbrainz.org. This method returns
     * immediately, the actual registration is done by a separate thread.
     *
     * @param mediaFile  The media file to register.
     * @param url        The ListenBrainz URL (null for default)
     * @param token      The token to authentication user on ListenBrainz.
     * @param submission Whether this is a submission or a now playing notification.
     * @param time       Event time, or {@code null} to use current time.
     */
    public synchronized void register(MediaFile mediaFile, String url, String token, boolean submission, Instant time) {
        if (thread == null) {
            thread = new RegistrationThread();
            thread.start();
        }

        if (queue.size() >= MAX_PENDING_REGISTRATION) {
            LOG.warn("ListenBrainz scrobbler queue is full. Ignoring '{}'", mediaFile.getTitle());
            return;
        }

        RegistrationData registrationData = createRegistrationData(mediaFile, url, token, submission, time);
        if (registrationData == null) {
            return;
        }

        try {
            queue.put(registrationData);
        } catch (InterruptedException x) {
            LOG.warn("Interrupted while queuing ListenBrainz scrobble", x);
        }
    }

    private RegistrationData createRegistrationData(MediaFile mediaFile, String url, String token, boolean submission, Instant time) {
        RegistrationData reg = new RegistrationData();
        reg.url = url == null ? "https://api.listenbrainz.org/1/submit-listens" : url;
        reg.token = token;
        reg.artist = mediaFile.getArtist();
        reg.album = mediaFile.getAlbumName();
        reg.title = mediaFile.getTitle();
        reg.musicBrainzReleaseId = mediaFile.getMusicBrainzReleaseId();
        reg.musicBrainzRecordingId = mediaFile.getMusicBrainzRecordingId();
        reg.trackNumber = mediaFile.getTrackNumber();
        reg.duration = mediaFile.getDuration() == null ? 0 : (int) Math.round(mediaFile.getDuration());
        reg.time = time == null ? Instant.now() : time;
        reg.submission = submission;

        return reg;
    }

    /**
     * Scrobbles the given song data at listenbrainz.org, using the protocol defined at https://listenbrainz.readthedocs.io/en/latest/dev/api.html.
     *
     * @param registrationData Registration data for the song.
     */
    private void scrobble(RegistrationData registrationData) throws ClientProtocolException, IOException {
        if (registrationData == null || registrationData.token == null) {
            return;
        }

        if (!submit(registrationData)) {
            LOG.warn("Failed to scrobble song '{}' at ListenBrainz ({}).", registrationData.title, registrationData.url);
        } else {
            LOG.info("Successfully registered {} for song '{}' at ListenBrainz ({}): {}",
                    (registrationData.submission ? "submission" : "now playing"), registrationData.title,
                    registrationData.url, registrationData.time);
        }
    }
    /**
     * Returns if submission succeeds.
     */
    private boolean submit(RegistrationData registrationData) throws ClientProtocolException, IOException {
        Map<String, Object> additionalInfo = new HashMap<>();
        additionalInfo.computeIfAbsent("release_mbid", k -> registrationData.musicBrainzReleaseId);
        additionalInfo.computeIfAbsent("recording_mbid", k -> registrationData.musicBrainzRecordingId);
        additionalInfo.computeIfAbsent("tracknumber", k -> registrationData.trackNumber);

        Map<String, Object> trackMetadata = new HashMap<>();
        if (additionalInfo.size() > 0) {
            trackMetadata.put("additional_info", additionalInfo);
        }
        trackMetadata.computeIfAbsent("artist_name", k -> registrationData.artist);
        trackMetadata.computeIfAbsent("track_name", k -> registrationData.title);
        trackMetadata.computeIfAbsent("release_name", k -> registrationData.album);

        Map<String, Object> payload = new HashMap<>();
        if (trackMetadata.size() > 0) {
            payload.put("track_metadata", trackMetadata);
        }

        Map<String, Object> content = new HashMap<>();

        if (registrationData.submission) {
            payload.put("listened_at", Long.valueOf(registrationData.time.getEpochSecond()));
            content.put("listen_type", "single");
        } else {
            content.put("listen_type", "playing_now");
        }

        List<Map<String, Object>> payloads = new ArrayList<>();
        payloads.add(payload);
        content.put("payload", payloads);

        String json = Util.toJson(content);

        return executeJsonPostRequest(registrationData.url, registrationData.token, json);
    }

    private boolean executeJsonPostRequest(String url, String token, String json) throws ClientProtocolException, IOException {
        HttpPost request = new HttpPost(url);
        request.setEntity(new StringEntity(json, ContentType.APPLICATION_JSON.withCharset(StandardCharsets.UTF_8)));
        request.setHeader("Authorization", "token " + token);

        return executeRequest(request);
    }

    private boolean executeRequest(HttpUriRequest request) throws ClientProtocolException, IOException {
        return httpClient.execute(request, resp -> {
            boolean ok = resp.getCode() == HttpStatus.SC_OK;
            if (!ok) {
                LOG.warn("Failed to execute ListenBrainz request: {} {}", resp.getCode(), resp.getReasonPhrase());
            }
            return ok;
        });
    }

    private class RegistrationThread extends Thread {
        private RegistrationThread() {
            super("ListenBrainzScrobbler Registration");
        }

        @Override
        public void run() {
            while (!isInterrupted()) {
                RegistrationData registrationData = null;
                try {
                    registrationData = queue.take();
                    scrobble(registrationData);
                } catch (InterruptedException x) {
                    interrupt();
                } catch (ClientProtocolException x) {
                    LOG.warn("Failed to scrobble '{}' to ListenBrainz.", registrationData == null ? null : registrationData.title, x);
                } catch (IOException x) {
                    handleNetworkError(registrationData, x);
                } catch (Exception x) {
                    LOG.warn("Error in ListenBrainz registration: {}", x.toString());
                }
            }
            LOG.debug("ListenBrainz registration thread stopped");
        }

        private void handleNetworkError(RegistrationData registrationData, Exception error) {
            try {
                queue.put(registrationData);
                LOG.info("ListenBrainz registration for '{}' encountered network error. Will try again later. In queue: {}", registrationData.title, queue.size(), error);
                sleep(60L * 1000L);  // Wait 60 seconds.
            } catch (InterruptedException x) {
                LOG.debug("Interrupted while rescheduling ListenBrainz registration for '{}'", registrationData.title);
                interrupt();
            }
        }
    }

    @SuppressWarnings("unused")
    private static class RegistrationData {
        private String url;
        private String token;
        private String artist;
        private String album;
        private String title;
        private String musicBrainzReleaseId;
        private String musicBrainzRecordingId;
        private Integer trackNumber;
        private int duration;
        private Instant time;
        public boolean submission;
    }

}
