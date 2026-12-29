package org.airsonic.player.controller;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.security.JWTAuthenticationToken;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.acls.model.NotFoundException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CaptionsControllerAccessTest {

    private static final JWTAuthenticationToken SHARED_LINK = new JWTAuthenticationToken("nobody", "token", "/ext/captions");

    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private SecurityService securityService;
    @Spy
    @InjectMocks
    private CaptionsController controller;

    @Test
    void sharedLinksWorkForNamesWithoutAnAccount() {
        MediaFile video = new MediaFile();
        when(mediaFileService.getMediaFile(1)).thenReturn(video);
        doReturn(List.of()).when(controller).listCaptions(same(video), anyString());

        // gets as far as looking for the captions, of which there are none
        MockHttpServletRequest request = new MockHttpServletRequest();
        NotFoundException e = assertThrows(NotFoundException.class,
                () -> controller.handleRequest(SHARED_LINK, 1, null, null, request));

        assertEquals("No captions found for file id: 1", e.getMessage());
        verify(securityService).checkFolderAccess(video, "nobody", SHARED_LINK);
    }

    @Test
    void unknownVideosAreNotFound() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        NotFoundException e = assertThrows(NotFoundException.class,
                () -> controller.handleRequest(SHARED_LINK, 2, null, null, request));

        assertEquals("No media file found for id: 2", e.getMessage());
    }
}
