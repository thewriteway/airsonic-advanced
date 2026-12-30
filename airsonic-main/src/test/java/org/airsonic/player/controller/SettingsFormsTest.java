package org.airsonic.player.controller;

import org.airsonic.player.domain.CoverArtSource;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.UserCredential;
import org.airsonic.player.domain.UserCredential.App;
import org.airsonic.player.domain.UserSettings;
import org.airsonic.player.service.PersonalSettingsService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Settings are spread over several pages, and saving one page must not reset what another one shows. */
@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "admin", roles = {"USER", "SETTINGS", "ADMIN"})
class SettingsFormsTest {

    private static final String USERNAME = "formsuser";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private SettingsService settingsService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private PersonalSettingsService personalSettingsService;

    @TempDir
    private static Path tempDir;

    @BeforeAll
    static void setup() {
        System.setProperty("airsonic.home", tempDir.toString());
    }

    @BeforeEach
    void createUser() {
        if (securityService.getUserByName(USERNAME) == null) {
            securityService.createUser(new User(USERNAME, null), "secret", "test");
        }
    }

    private UserSettings userSettings() {
        return personalSettingsService.getUserSettings(USERNAME);
    }

    @Test
    @WithMockUser(username = USERNAME, roles = {"USER", "SETTINGS"})
    void accountPagesKeepTheSettingsOfEachOther() throws Exception {
        mvc.perform(post("/personalSettings").with(csrf()).param("searchCount", "7").param("themeIndex", "0")
                .param("_partyModeEnabled", "on").param("partyModeEnabled", "true")).andExpect(redirectedUrl("/personalSettings.view"));
        String theme = userSettings().getThemeId();
        assertEquals(settingsService.getAvailableThemes()[0].getId(), theme);

        mvc.perform(post("/columnSettings").with(csrf()).param("_mainVisibility.genreVisible", "on")
                .param("mainVisibility.genreVisible", "true")).andExpect(redirectedUrl("/columnSettings.view"));
        mvc.perform(post("/serviceSettings").with(csrf()).param("_lastFmEnabled", "on").param("lastFmEnabled", "true"))
                .andExpect(redirectedUrl("/serviceSettings.view"));
        mvc.perform(post("/pictureSettings").with(csrf()).param("avatarId", "-1")).andExpect(redirectedUrl("/pictureSettings.view"));

        UserSettings saved = userSettings();
        assertEquals(7, saved.getSearchCount());
        assertEquals(theme, saved.getThemeId());
        assertTrue(saved.getPartyModeEnabled());
        assertTrue(saved.getMainVisibility().isGenreVisible());
        assertTrue(saved.getLastFmEnabled());

        // an unchecked box is only reported by its marker field
        mvc.perform(post("/serviceSettings").with(csrf()).param("_lastFmEnabled", "on"));
        assertFalse(userSettings().getLastFmEnabled());
        assertTrue(userSettings().getPartyModeEnabled());
    }

    @ParameterizedTest
    @CsvSource({"musicFolderSettings,1", "userSettings,2", "transcodingSettings,1", "networkSettings,2", "generalSettings,1",
        "databaseSettings,1", "personalSettings,1", "columnSettings,1", "serviceSettings,1", "pictureSettings,1"})
    void everyFormHasOneSaveBar(String page, int forms) throws Exception {
        String content = mvc.perform(get("/" + page)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(forms, StringUtils.countMatches(content, "class=\"save-bar\""));
        assertTrue(content.contains("data-page=\"" + page + "\""), "only pages that are mounted get their save bar set up");
        assertFalse(content.contains("data-errors=\"true\""));
    }

    @Test
    void newUsersAreAllowedNothingByDefault() throws Exception {
        String page = mvc.perform(get("/userSettings").param("userIndex", "-1")).andReturn().getResponse().getContentAsString();
        String form = StringUtils.substringBetween(page, "<form id=\"userForm\"", "</form>");
        assertTrue(form.contains("name=\"streamRole\""));
        assertFalse(form.contains("checked"));
    }

    @Test
    void listsCanBeRestoredToTheirDefaults() throws Exception {
        String page = mvc.perform(get("/musicFolderSettings")).andReturn().getResponse().getContentAsString();
        for (String defaults : List.of(SettingsService.DEFAULT_MUSIC_FILE_TYPES, SettingsService.DEFAULT_VIDEO_FILE_TYPES,
                SettingsService.DEFAULT_COVER_ART_FILE_TYPES, SettingsService.DEFAULT_IGNORED_ARTICLES, SettingsService.DEFAULT_SHORTCUTS)) {
            assertTrue(page.contains("data-defaults=\"" + defaults + "\""), defaults);
        }
        for (String field : List.of("musicFileTypes", "videoFileTypes", "coverArtFileTypes", "ignoredArticles", "shortcuts")) {
            assertTrue(page.contains("name=\"" + field + "\""), field);
        }
    }

    @Test
    void transcodingsListTheirSourceFormats() throws Exception {
        String page = mvc.perform(get("/transcodingSettings")).andReturn().getResponse().getContentAsString();
        for (String field : List.of("transcodings[0].sourceFormats", "newTranscoding.sourceFormats")) {
            assertTrue(Pattern.compile("<input[^>]*class=\"chip-text\"[^>]*name=\"" + Pattern.quote(field) + "\"").matcher(page).find(), field);
        }
    }

    @Test
    void everyColumnCanBeChosenForEachList() throws Exception {
        String page = mvc.perform(get("/columnSettings")).andReturn().getResponse().getContentAsString();
        // the type of an entry is only known while browsing
        assertEquals(18, StringUtils.countMatches(page, " name=\"mainVisibility."));
        assertEquals(17, StringUtils.countMatches(page, " name=\"playlistVisibility."));
        assertEquals(17, StringUtils.countMatches(page, " name=\"playqueueVisibility."));
    }

    @Test
    void passwordStorageButtonsTellWhatToChange() throws Exception {
        String page = mvc.perform(get("/userSettings")).andReturn().getResponse().getContentAsString();
        for (String change : List.of("nonDecodableEncoderChanged", "decodableEncoderChanged", "nonDecodablePreferenceChanged",
                "jwtKeyChanged", "encryptionKeyChanged")) {
            assertTrue(page.contains("<button name=\"" + change + "\" value=\"true\""), change);
        }
        boolean preferred = settingsService.getPreferNonDecodablePasswords();
        String jwtKey = settingsService.getJWTKey();
        mvc.perform(post("/userSettings/passwords").with(csrf()).param("preferNonDecodable", String.valueOf(!preferred))
                .param("jwtKey", "other").param("nonDecodablePreferenceChanged", "true"))
                .andExpect(redirectedUrl("/userSettings.view")).andExpect(flash().attribute("settings_toast", true));
        assertEquals(!preferred, settingsService.getPreferNonDecodablePasswords());
        assertEquals(jwtKey, settingsService.getJWTKey(), "only what belongs to the button is saved");
        settingsService.setPreferNonDecodablePasswords(preferred);
    }

    @Test
    void appearanceAndLibraryKeepTheSettingsOfEachOther() throws Exception {
        String index = settingsService.getIndexString();
        mvc.perform(post("/musicFolderSettings").with(csrf()).param("musicFileTypes", "mp3 flac").param("fullScan", "false")
                .param("coverArtSource", CoverArtSource.TAGFILE.name())).andExpect(redirectedUrl("musicFolderSettings.view"));
        mvc.perform(post("/generalSettings").with(csrf()).param("welcomeTitle", "Hello")).andExpect(redirectedUrl("generalSettings.view"));

        assertEquals("Hello", settingsService.getWelcomeTitle());
        assertEquals("mp3 flac", settingsService.getMusicFileTypes());
        assertEquals(index, settingsService.getIndexString());
        assertEquals(CoverArtSource.TAGFILE, settingsService.getCoverArtSource());
        assertTrue(settingsService.getFullScan(), "a new cover art source needs a full scan");
        assertTrue(settingsService.getClearFullScanSettingAfterScan());
    }

    @Test
    void signInSettingsKeepUnseenPasswords() throws Exception {
        settingsService.setSmtpPassword("mailsecret");
        settingsService.setLdapManagerPassword("ldapsecret");
        mvc.perform(post("/userSettings/signIn").with(csrf()).param("sessionDuration", "3h").param("smtpServer", "mail.example")
                .param("smtpPassword", "").param("ldapManagerPassword", "").param("_captchaEnabled", "on"))
                .andExpect(redirectedUrl("/userSettings.view"));

        assertEquals("3h", settingsService.getSessionDuration());
        assertEquals("mail.example", settingsService.getSmtpServer());
        assertEquals("mailsecret", settingsService.getSmtpPassword());
        assertEquals("ldapsecret", settingsService.getLdapManagerPassword());
        assertFalse(settingsService.isCaptchaEnabled());
    }

    @Test
    void passwordStorageIsSavedFromTheUsersPage() throws Exception {
        String key = settingsService.getJWTKey();
        mvc.perform(post("/userSettings/passwords").with(csrf()).param("jwtKey", "ignored without its button")
                .param("encryptionKey", settingsService.getEncryptionPassword()))
                .andExpect(redirectedUrl("/userSettings.view"));
        assertEquals(key, settingsService.getJWTKey());
    }

    @Test
    void streamingPageSavesTheLimits() throws Exception {
        mvc.perform(post("/transcodingSettings").with(csrf()).param("downloadLimit", "250").param("uploadLimit", "nonsense")
                .param("restArtistLimit", "12").param("restAlbumLimit", "34"));
        assertEquals(250, settingsService.getDownloadBitrateLimit());
        assertEquals(0, settingsService.getUploadBitrateLimit());
        assertEquals(12, settingsService.getRestArtistLimit());
        assertEquals(34, settingsService.getRestAlbumLimit());
    }

    @Test
    @WithMockUser(username = USERNAME, roles = {"USER", "SETTINGS"})
    void serviceLoginsAreCheckedAndTheNewestIsUsed() throws Exception {
        assertLoginRefused("usersettings.nousername", App.LASTFM, "", "a", "a");
        assertLoginRefused("usersettings.nopassword", App.LASTFM, "me", "", "");
        assertLoginRefused("usersettings.wrongpassword", App.LASTFM, "me", "a", "b");
        assertLoginRefused("servicesettings.unknownservice", App.AIRSONIC, "me", "a", "a");
        assertNull(login(App.LASTFM));

        saveLogin(App.LASTFM, "first", "one");
        saveLogin(App.LASTFM, "second", "two");
        assertEquals("second", login(App.LASTFM).getAppUsername());

        saveLogin(App.LISTENBRAINZ, "", "token");
        assertEquals(App.LISTENBRAINZ, login(App.LISTENBRAINZ).getApp());
    }

    private UserCredential login(App app) {
        return securityService.getDecodableCredsForApps(USERNAME, app).get(app);
    }

    private void saveLogin(App app, String username, String credential) throws Exception {
        mvc.perform(post("/serviceSettings/login").with(csrf()).param("app", app.name()).param("username", username)
                .param("credential", credential).param("confirmCredential", credential))
                .andExpect(redirectedUrl("/serviceSettings.view")).andExpect(flash().attribute("settings_toast", true));
    }

    private void assertLoginRefused(String error, App app, String username, String credential, String confirm) throws Exception {
        mvc.perform(post("/serviceSettings/login").with(csrf()).param("app", app.name()).param("username", username)
                .param("credential", credential).param("confirmCredential", confirm))
                .andExpect(flash().attribute("loginError", error));
    }
}
