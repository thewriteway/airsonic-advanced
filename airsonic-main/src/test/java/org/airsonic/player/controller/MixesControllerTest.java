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

import org.airsonic.player.domain.Genre;
import org.airsonic.player.repository.GenreRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MixesControllerTest {

    private static final Pattern GENRE_OPTION = Pattern.compile("<option value=\"(Genre \\d+)\">");
    private static final Pattern TAB = Pattern.compile("<a (?=[^>]*class=\"header)[^>]*href=\"(/\\w+)\"[^>]*>");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private GenreRepository genreRepository;

    @TempDir
    private static Path tempDir;

    @BeforeAll
    static void setup() {
        System.setProperty("airsonic.home", tempDir.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/playlists", "/mixes"})
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "STREAM"})
    void thePlaylistsAndMixesPagesLinkToEachOther(String page) throws Exception {
        String html = mvc.perform(get(page)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        List<MatchResult> tabs = TAB.matcher(html).results().toList();
        assertEquals(List.of("/playlists", "/mixes"), tabs.stream().map(tab -> tab.group(1)).toList());
        assertEquals(List.of(page), tabs.stream().filter(tab -> tab.group().contains("aria-current=\"page\"")).map(tab -> tab.group(1)).toList());
    }

    private List<String> offeredGenres() throws Exception {
        String page = mvc.perform(get("/mixes.view")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return GENRE_OPTION.matcher(page).results().map(match -> match.group(1)).toList();
    }

    @Test
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "STREAM"})
    void onlyTheGenresWithTheMostSongsAreOffered() throws Exception {
        genreRepository.deleteAllInBatch();
        // genre 1 has 1 song, genre 150 has 150
        genreRepository.saveAllAndFlush(IntStream.rangeClosed(1, 150).mapToObj(i -> new Genre("Genre " + i, i, 1)).toList());

        assertEquals(IntStream.range(0, 100).mapToObj(i -> "Genre " + (150 - i)).toList(), offeredGenres());
    }

    @Test
    @WithMockUser(username = "admin", roles = {"USER", "ADMIN", "STREAM"})
    void aSmallLibraryOffersAllGenres() throws Exception {
        genreRepository.deleteAllInBatch();
        genreRepository.saveAllAndFlush(List.of(new Genre("Genre 2", 5, 1), new Genre("Genre 3", 9, 1), new Genre("Genre 1", 5, 1)));

        assertEquals(List.of("Genre 3", "Genre 1", "Genre 2"), offeredGenres());
    }
}
