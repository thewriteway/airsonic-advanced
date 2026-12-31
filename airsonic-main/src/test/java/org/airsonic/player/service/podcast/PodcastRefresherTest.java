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
 */
package org.airsonic.player.service.podcast;

import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PodcastRefresherTest {

    private static BasicClassicHttpResponse response(int code, String body) {
        BasicClassicHttpResponse response = new BasicClassicHttpResponse(code);
        if (body != null) {
            response.setEntity(new StringEntity(body, ContentType.APPLICATION_XML));
        }
        return response;
    }

    @Test
    void readsFeed() throws Exception {
        String feed = "<rss><channel><title>Music &amp; more</title></channel></rss>";

        assertEquals("Music & more", PodcastRefresher.readFeed(response(200, feed)).getChildText("title"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "<!DOCTYPE html><html><body>Hello</body></html>", "<rss><channel>", "<feed/>", "" })
    void tellsThatTheAddressIsNoFeed(String body) {
        IOException e = assertThrows(IOException.class, () -> PodcastRefresher.readFeed(response(200, body)));

        assertThat(PodcastRefresher.describeFailure(e)).startsWith("The address does not lead to a podcast feed");
    }

    @Test
    void tellsWhenTheServerRefuses() {
        IOException e = assertThrows(IOException.class, () -> PodcastRefresher.readFeed(response(404, "<html/>")));
        assertEquals("The server answered with error 404", PodcastRefresher.describeFailure(e));

        e = assertThrows(IOException.class, () -> PodcastRefresher.readFeed(response(204, null)));
        assertEquals("The address does not lead to a podcast feed", PodcastRefresher.describeFailure(e));
    }

    @Test
    void tellsWhenTheServerIsNotReached() {
        assertEquals("The server was not found", PodcastRefresher.describeFailure(new UnknownHostException("nowhere.example")));
        assertEquals("The server could not be reached", PodcastRefresher.describeFailure(new ConnectException("refused")));
        assertEquals("The server did not answer in time", PodcastRefresher.describeFailure(new SocketTimeoutException()));
    }
}
