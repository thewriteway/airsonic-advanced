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

import org.airsonic.player.config.HttpClientConfig;
import org.airsonic.player.util.Util;
import org.apache.commons.lang3.StringUtils;
import org.apache.hc.client5.http.HttpResponseException;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.net.URIBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;

import jakarta.annotation.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;

/**
 * Looks up song lyrics online.
 */
@Service
public class OnlineLyricsService {

    /** Stored as the source of the lyrics found here, and shown below them. */
    public static final String SOURCE = "online";

    private static final URI DEFAULT_URL = URI.create("https://api.lyrics.ovh/v1");

    private final CloseableHttpClient httpClient;
    private final URI baseUrl;

    @Autowired
    public OnlineLyricsService(CloseableHttpClient httpClient) {
        this(httpClient, DEFAULT_URL);
    }

    OnlineLyricsService(CloseableHttpClient httpClient, URI baseUrl) {
        this.httpClient = httpClient;
        this.baseUrl = baseUrl;
    }

    /**
     * Returns the lyrics of the given song.
     *
     * @param artist The artist name.
     * @param title  The title of the song.
     * @return The lyrics, or null if there are none for this song or the artist or title is blank.
     * @throws IOException If the service can't be reached or doesn't give a usable answer.
     */
    @Nullable
    public String getLyrics(@Nullable String artist, @Nullable String title) throws IOException {
        String artistName = StringUtils.stripToNull(artist);
        String songTitle = StringUtils.stripToNull(title);
        if (artistName == null || songTitle == null) {
            return null;
        }
        HttpGet request = new HttpGet(createUrl(artistName, songTitle));
        request.setConfig(HttpClientConfig.responseTimeout(Timeout.ofSeconds(15)));
        return httpClient.execute(request, response -> {
            if (response.getCode() == HttpStatus.SC_NOT_FOUND) {
                return null;
            }
            if (response.getCode() != HttpStatus.SC_OK) {
                throw new HttpResponseException(response.getCode(), response.getReasonPhrase());
            }
            return parse(EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8));
        });
    }

    private URI createUrl(String artist, String title) throws IOException {
        try {
            // path segments, so that a slash in a name (AC/DC) is encoded as well
            return new URIBuilder(baseUrl).appendPathSegments(artist, title).build();
        } catch (URISyntaxException e) {
            throw new IOException("Invalid lyrics URL", e);
        }
    }

    @Nullable
    private static String parse(String json) throws IOException {
        try {
            LyricsResponse response = Util.getObjectMapper().readValue(json, LyricsResponse.class);
            return response == null ? null : StringUtils.trimToNull(response.lyrics());
        } catch (JacksonException e) {
            throw new IOException("Unexpected response from the online lyrics search", e);
        }
    }

    private record LyricsResponse(String lyrics) {
    }
}
