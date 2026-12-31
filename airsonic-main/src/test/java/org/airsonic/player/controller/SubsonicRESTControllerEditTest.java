package org.airsonic.player.controller;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.User;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.PlaylistService;
import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Edits by apps must not touch what the app was not shown or did not mean. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SubsonicRESTControllerEditTest {

    private static final String USER = "user";

    @Mock
    private SecurityService securityService;
    @Mock
    private PlayerService playerService;
    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private MediaFolderService mediaFolderService;
    @Mock
    private PlaylistService playlistService;
    @Mock
    private UserSettingsController userSettingsController;
    @Spy
    private JAXBWriter jaxbWriter = new JAXBWriter();
    @InjectMocks
    private SubsonicRESTController controller;

    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final MediaFile offline = song(1, false);
    private final MediaFile first = song(2, true);
    private final MediaFile forbidden = song(3, true);
    private final MediaFile second = song(4, true);

    private static MediaFile song(int id, boolean present) {
        MediaFile song = new MediaFile();
        song.setId(id);
        song.setPath(id + ".mp3");
        song.setPresent(present);
        return song;
    }

    @BeforeEach
    void setUp() {
        Playlist playlist = new Playlist();
        playlist.setId(7);
        playlist.setUsername(USER);
        when(securityService.getCurrentUsername(any())).thenReturn(USER);
        when(securityService.isFolderAccessAllowed(any(), any())).thenAnswer(i -> i.getArgument(0) != forbidden);
        when(playlistService.getPlaylist(7)).thenReturn(playlist);
        when(playlistService.isWriteAllowed(playlist, USER)).thenReturn(true);
        when(playlistService.getFilesInPlaylist(7, true)).thenReturn(List.of(offline, first, forbidden, second));
        request.setParameter("playlistId", "7");
    }

    @Test
    void addingASongKeepsTheOnesThatAreMissing() throws Exception {
        MediaFile added = song(5, true);
        when(mediaFileService.getMediaFile(5)).thenReturn(added);
        request.setParameter("songIdToAdd", "5");

        controller.updatePlaylist(request, response);

        verify(playlistService).setFilesInPlaylist(7, List.of(offline, first, forbidden, second, added));
    }

    @Test
    void removesTheSongTheAppWasShownAtTheIndex() throws Exception {
        request.setParameter("songIndexToRemove", "1");

        controller.updatePlaylist(request, response);

        verify(playlistService).setFilesInPlaylist(7, List.of(offline, first, forbidden));
    }

    @Test
    void refusesAnIndexTheAppWasNotShown() throws Exception {
        request.setParameter("songIndexToRemove", "2");

        controller.updatePlaylist(request, response);

        assertTrue(response.getContentAsString().contains("out of range"), response.getContentAsString());
        verify(playlistService, never()).setFilesInPlaylist(anyInt(), any());
    }

    @Test
    void creatingAnExistingUserIsRefused() throws Exception {
        User admin = new User("admin", null);
        admin.setRoles(Set.of(User.Role.ADMIN));
        when(securityService.getCurrentUser(any())).thenReturn(admin);
        when(securityService.getUserByName("existing")).thenReturn(new User("existing", "me@example.org"));
        request.setParameter("username", "existing");
        request.setParameter("password", "secret");
        request.setParameter("email", "other@example.org");

        controller.createUser(request, response);

        assertTrue(response.getContentAsString().contains("already exists"), response.getContentAsString());
        verify(userSettingsController, never()).createUser(any());
    }
}
