package org.airsonic.player.ajax;

import org.airsonic.player.ajax.StarWSController.RatingRequest;
import org.airsonic.player.ajax.StarWSController.Ratings;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.RatingService;
import org.airsonic.player.service.SecurityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StarWSControllerTest {

    private static final Principal USER = () -> "listener";

    @Mock
    private MediaFileService mediaFileService;
    @Mock
    private RatingService ratingService;
    @Mock
    private SecurityService securityService;
    @InjectMocks
    private StarWSController controller;

    private final MediaFile album = new MediaFile();

    private void albumAccess(boolean allowed) {
        when(mediaFileService.getMediaFile(3)).thenReturn(album);
        when(securityService.isFolderAccessAllowed(album, "listener")).thenReturn(allowed);
    }

    @Test
    void savesTheRatingAndReturnsTheNewRatings() {
        albumAccess(true);
        when(ratingService.getAverageRating(album)).thenReturn(3.5);

        assertEquals(new Ratings(3, 40, 35.0), controller.setRating(USER, new RatingRequest(3, 4)));

        verify(ratingService).setRatingForUser("listener", album, 4);
    }

    @Test
    void ratingZeroRemovesTheRating() {
        albumAccess(true);
        when(ratingService.getAverageRating(album)).thenReturn(null);

        assertEquals(new Ratings(3, 0, 0.0), controller.setRating(USER, new RatingRequest(3, 0)));

        verify(ratingService).setRatingForUser("listener", album, null);
    }

    @Test
    void ratingRequiresFolderAccess() {
        albumAccess(false);

        assertNull(controller.setRating(USER, new RatingRequest(3, 4)));

        verifyNoInteractions(ratingService);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 6})
    void rejectsRatingsOutOfRange(int rating) {
        RatingRequest request = new RatingRequest(3, rating);

        assertThrows(IllegalArgumentException.class, () -> controller.setRating(USER, request));

        verifyNoInteractions(ratingService);
    }
}
