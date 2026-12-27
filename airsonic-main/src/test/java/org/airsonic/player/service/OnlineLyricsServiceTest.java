package org.airsonic.player.service;

import com.sun.net.httpserver.HttpServer;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OnlineLyricsServiceTest {

    private final List<String> requestedPaths = new CopyOnWriteArrayList<>();

    private HttpServer server;
    private CloseableHttpClient httpClient;
    private OnlineLyricsService service;
    private volatile int status = 200;
    private volatile String body = "";

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requestedPaths.add(exchange.getRequestURI().getRawPath());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        // no automatic retries, which wait a second after a 503
        httpClient = HttpClients.custom().disableAutomaticRetries().build();
        service = new OnlineLyricsService(httpClient, URI.create("http://"
                + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort() + "/v1"));
    }

    @AfterEach
    void tearDown() throws IOException {
        httpClient.close();
        server.stop(0);
    }

    @Test
    void returnsLyrics() throws Exception {
        body = "{\"lyrics\":\"Première ligne\\nla la\\n\"}";

        assertEquals("Première ligne\nla la", service.getLyrics("Artist", "Song"));
        assertEquals(List.of("/v1/Artist/Song"), requestedPaths);
    }

    @Test
    void encodesNamesAsPathSegments() throws Exception {
        body = "{\"lyrics\":\"la la\"}";

        service.getLyrics(" AC/DC ", "What? 100% Björk");

        assertEquals(List.of("/v1/AC%2FDC/What%3F%20100%25%20Bj%C3%B6rk"), requestedPaths);
    }

    @Test
    void returnsNullWhenThereAreNoLyrics() throws Exception {
        status = 404;
        body = "{\"error\":\"No lyrics found\"}";
        assertNull(service.getLyrics("Artist", "Song"));

        status = 200;
        body = "{\"lyrics\":\"\"}";
        assertNull(service.getLyrics("Artist", "Song"));
    }

    @Test
    void failsWhenTheServiceGivesNoUsableAnswer() {
        status = 503;
        assertThrows(IOException.class, () -> service.getLyrics("Artist", "Song"));

        status = 200;
        body = "<html>maintenance</html>";
        assertThrows(IOException.class, () -> service.getLyrics("Artist", "Song"));
    }

    @Test
    void doesNotSearchWithoutArtistOrTitle() throws Exception {
        assertNull(service.getLyrics(null, "Song"));
        assertNull(service.getLyrics("Artist", " "));
        assertTrue(requestedPaths.isEmpty());
    }
}
