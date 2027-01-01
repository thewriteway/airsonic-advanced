package org.airsonic.player.controller;

import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.Transcoding;
import org.airsonic.player.domain.User;
import org.airsonic.player.repository.TranscodingRepository;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Access rules of the settings pages.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SettingsAccessTest {

    private static final String OWNER = "playerowner";
    private static final String OTHER = "otheruser";
    /** The settings pages of the user, which need the settings role only. */
    private static final String PERSONAL_PAGES = "/(personal|column|service|picture|player|share|credentials)Settings.*";

    @Autowired
    private MockMvc mvc;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;
    @Autowired
    private PlayerService playerService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private TranscodingRepository transcodingRepository;

    @TempDir
    private static Path tempDir;

    @BeforeAll
    static void setup() {
        System.setProperty("airsonic.home", tempDir.toString());
    }

    @BeforeEach
    void createUsers() {
        for (String username : new String[] {OWNER, OTHER}) {
            if (securityService.getUserByName(username) == null) {
                securityService.createUser(new User(username, null), "secret", "test");
            }
        }
    }

    private Player createPlayer(String username) {
        Player player = new Player();
        player.setUsername(username);
        player.setName("original");
        return playerService.createPlayer(player);
    }

    /** Requests every address with "Settings" in it, sub-paths included, and returns those that are not refused. */
    private Set<String> settingsNotRefused(boolean personal) throws Exception {
        Set<String> open = new TreeSet<>();
        int count = 0;
        for (var info : mappings.getHandlerMethods().keySet()) {
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String path : info.getPatternValues()) {
                if (!path.contains("Settings") || path.matches(PERSONAL_PAGES) != personal) {
                    continue;
                }
                for (RequestMethod method : methods) {
                    count++;
                    int status = mvc.perform(request(HttpMethod.valueOf(method.name()), path).with(csrf()))
                            .andReturn().getResponse().getStatus();
                    if (status != 403) {
                        open.add(method + " " + path + " -> " + status);
                    }
                }
            }
        }
        assertTrue(count > 0, "no settings pages found");
        return open;
    }

    @Test
    @WithMockUser(username = OTHER, roles = {"USER", "SETTINGS"})
    void serverSettingsAreRefusedForRegularUsers() throws Exception {
        assertEquals(Set.of(), settingsNotRefused(false));
    }

    @Test
    @WithMockUser(username = OTHER)
    void personalSettingsNeedTheSettingsRole() throws Exception {
        assertEquals(Set.of(), settingsNotRefused(true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/personalSettings", "/columnSettings", "/serviceSettings", "/pictureSettings", "/playerSettings",
        "/credentialsSettings", "/shares"})
    @WithMockUser(username = OTHER, roles = {"USER", "SETTINGS"})
    void personalSettingsOpenWithTheSettingsRole(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/generalSettings", "/userSettings", "/musicFolderSettings", "/databaseSettings", "/transcodingSettings",
        "/networkSettings"})
    @WithMockUser(username = "admin", roles = {"USER", "SETTINGS", "ADMIN"})
    void serverSettingsOpenForAdministrators(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk());
        mvc.perform(get(path + ".view")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"/advancedSettings,/userSettings.view", "/dlnaSettings,/networkSettings.view", "/sonosSettings,/networkSettings.view",
        "/internetRadioSettings,/musicFolderSettings.view?radio=open", "/podcastSettings,/podcastChannels.view?rules=open",
        "/shareSettings,/shares.view", "/more,/mixes.view"})
    @WithMockUser(username = "admin", roles = {"USER", "SETTINGS", "ADMIN"})
    void addressesOfMergedPagesLeadToTheNewOnes(String path, String target) throws Exception {
        mvc.perform(get(path)).andExpect(redirectedUrl(target));
        mvc.perform(get(path + ".view")).andExpect(redirectedUrl(target));
        mvc.perform(get(target)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/personalSettings", "/credentialsSettings", "/playerSettings", "/musicFolderSettings", "/userSettings",
        "/transcodingSettings", "/networkSettings", "/generalSettings", "/databaseSettings"})
    @WithMockUser(username = "admin", roles = {"USER", "SETTINGS", "ADMIN"})
    void administratorsReachPersonalAndServerSettingsFromEveryPage(String path) throws Exception {
        mvc.perform(get(path)).andExpect(content().string(containsString("href=\"/credentialsSettings\"")))
                .andExpect(content().string(containsString("href=\"/databaseSettings\"")));
    }

    @Test
    @WithMockUser(username = OTHER, roles = {"USER", "SETTINGS"})
    void serverSettingsAreOnlyOfferedToAdministrators() throws Exception {
        mvc.perform(get("/personalSettings")).andExpect(content().string(containsString("href=\"/credentialsSettings\"")))
                .andExpect(content().string(not(containsString("href=\"/databaseSettings\""))));
    }

    @Test
    @WithMockUser(username = OTHER)
    void sharingPageShowsWhatTheUserMayDo() throws Exception {
        mvc.perform(get("/shares")).andExpect(status().isForbidden());
        assertSharingPage(true, false, "SHARE");
        assertSharingPage(true, false, "SETTINGS");
        assertSharingPage(false, true, "UPLOAD");
        assertSharingPage(true, true, "SHARE", "UPLOAD");
        mvc.perform(post("/shares").with(csrf()).with(user(OTHER).roles("USER", "UPLOAD"))).andExpect(status().isForbidden());
    }

    private void assertSharingPage(boolean shares, boolean upload, String... roles) throws Exception {
        String page = mvc.perform(get("/shares").with(user(OTHER).authorities(
                Stream.concat(Stream.of("USER"), Stream.of(roles)).map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(shares, page.contains("id=\"shareLinks\""));
        assertEquals(upload, page.contains("name=\"dir\""));
    }

    @Test
    @WithMockUser(username = OTHER, roles = {"USER", "SETTINGS"})
    void podcastRulesAreOnlyShownToAdministrators() throws Exception {
        mvc.perform(get("/podcastChannels")).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("downloadRules"))));
    }

    @Test
    @WithMockUser(username = OTHER, roles = {"USER", "SETTINGS"})
    void playersOfOtherUsersAreRefused() throws Exception {
        Player player = createPlayer(OWNER);
        String id = String.valueOf(player.getId());
        int count = playerService.getPlayersForUser(OWNER).size();

        mvc.perform(get("/playerSettings").param("id", id)).andExpect(status().isForbidden());
        mvc.perform(get("/playerSettings").param("clone", id)).andExpect(status().isForbidden());
        mvc.perform(post("/playerSettings").with(csrf()).param("playerId", id).param("name", "changed")
                .param("transcodeSchemeName", "OFF").param("technologyName", "WEB").param("activeTranscodingIds", ""))
                .andExpect(status().isForbidden());
        mvc.perform(get("/playerSettings").param("delete", id)).andExpect(status().isForbidden());

        assertEquals(count, playerService.getPlayersForUser(OWNER).size());
        assertEquals("original", playerService.getPlayerById(player.getId()).getName());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/playerSettings", "/podcastChannel?id=1", "/createShare"})
    @WithMockUser(username = "deleteduser", roles = {"USER", "SETTINGS", "SHARE"})
    void usersDeletedDuringTheirSessionAreRefused(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = OWNER, roles = {"USER", "SETTINGS"})
    void usersManageTheirOwnPlayers() throws Exception {
        assertPlayerCanBeManaged();
    }

    @Test
    @WithMockUser(username = "admin", roles = {"USER", "SETTINGS", "ADMIN"})
    void administratorsManageAllPlayers() throws Exception {
        assertPlayerCanBeManaged();
    }

    @Test
    void aClonedPlayerKeepsItsTranscodings() {
        Player player = createPlayer(OWNER);
        List<Transcoding> defaults = transcodingRepository.findByPlayersContaining(player);
        assertTrue(defaults.size() > 1);
        player.setTranscodings(List.of(defaults.get(0)));
        playerService.updatePlayer(player);

        Player clone = playerService.clonePlayer(player.getId());

        for (Player p : List.of(player, clone)) {
            assertEquals(List.of(defaults.get(0).getId()),
                    transcodingRepository.findByPlayersContaining(p).stream().map(Transcoding::getId).toList());
        }
    }

    private void assertPlayerCanBeManaged() throws Exception {
        Player player = createPlayer(OWNER);
        String id = String.valueOf(player.getId());
        int count = playerService.getPlayersForUser(OWNER).size();

        mvc.perform(get("/playerSettings").param("id", id)).andExpect(status().isOk());
        mvc.perform(post("/playerSettings").with(csrf()).param("playerId", id).param("name", "changed")
                .param("transcodeSchemeName", "OFF").param("technologyName", "WEB").param("activeTranscodingIds", ""))
                .andExpect(status().is3xxRedirection());
        assertNotNull(playerService.getPlayerById(player.getId()));
        assertEquals("changed", playerService.getPlayerById(player.getId()).getName());

        mvc.perform(get("/playerSettings").param("clone", id)).andExpect(status().isOk());
        assertEquals(count + 1, playerService.getPlayersForUser(OWNER).size());
        mvc.perform(get("/playerSettings").param("delete", id)).andExpect(status().isOk());
        assertNull(playerService.getPlayerById(player.getId()));
    }
}
