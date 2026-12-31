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
package org.airsonic.player.api;

import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Apps may call the API with POST, as the formPost extension promises. They have no CSRF token.
 */
@SpringBootTest
@AutoConfigureMockMvc
class FormPostApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private SecurityService securityService;

    @TempDir
    private static Path tempAirsonicHome;

    @BeforeAll
    static void beforeAll() {
        System.setProperty("airsonic.home", tempAirsonicHome.toString());
    }

    @BeforeEach
    void setup() {
        if (!securityService.checkDefaultAdminCredsPresent()) {
            securityService.recoverCredential("admin", "admin", "Test admin credential");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "/rest/ping", "/rest/ping.view", "/rest/getPodcasts", "/rest/getPodcasts.view" })
    void acceptsPostWithCredentials(String endpoint) throws Exception {
        mvc.perform(post(endpoint).param("u", "admin").param("p", "admin").param("v", "1.15.0").param("c", "test").param("f", "json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subsonic-response.status").value("ok"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/rest/ping", "/rest/ping.view" })
    void refusesPostWithWrongPassword(String endpoint) throws Exception {
        mvc.perform(post(endpoint).param("u", "admin").param("p", "wrong").param("v", "1.15.0").param("c", "test").param("f", "json"))
                .andExpect(jsonPath("$.subsonic-response.status").value("failed"))
                .andExpect(jsonPath("$.subsonic-response.error.code").value(40));
    }

    @Test
    @WithMockUser(username = "admin", roles = { "USER", "ADMIN", "SETTINGS" })
    void pagesStillRequireCsrfToken() throws Exception {
        mvc.perform(post("/personalSettings.view")).andExpect(status().isForbidden());
        mvc.perform(post("/generalSettings.view")).andExpect(status().isForbidden());
    }
}
