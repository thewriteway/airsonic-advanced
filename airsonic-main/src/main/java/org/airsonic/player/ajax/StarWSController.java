package org.airsonic.player.ajax;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.RatingService;
import org.airsonic.player.service.SecurityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

@Controller
@MessageMapping("/rate/mediafile")
public class StarWSController {

    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private RatingService ratingService;
    @Autowired
    private SecurityService securityService;

    @MessageMapping("/star")
    public void star(Principal user, List<Integer> ids) {
        mediaFileService.starMediaFiles(ids, user.getName());
    }

    @MessageMapping("/unstar")
    public void unstar(Principal user, List<Integer> ids) {
        mediaFileService.unstarMediaFiles(ids, user.getName());
    }

    /**
     * Sets the user's rating.
     *
     * @return the ratings as they are now, or null (nothing is sent) if the user may not see the media file
     */
    @MessageMapping("/rating")
    @SendToUser
    public Ratings setRating(Principal user, RatingRequest request) {
        if (request.rating() < 0 || request.rating() > 5) {
            throw new IllegalArgumentException("Rating must be between 0 and 5: " + request.rating());
        }
        MediaFile mediaFile = mediaFileService.getMediaFile(request.id());
        if (mediaFile == null || !securityService.isFolderAccessAllowed(mediaFile, user.getName())) {
            return null;
        }
        ratingService.setRatingForUser(user.getName(), mediaFile, request.rating() == 0 ? null : request.rating());
        double average = Optional.ofNullable(ratingService.getAverageRating(mediaFile)).orElse(0.0D);
        return new Ratings(request.id(), 10 * request.rating(), 10.0D * average);
    }

    /**
     * @param id     the media file
     * @param rating 1 to 5, or 0 to remove the rating
     */
    public record RatingRequest(int id, int rating) {
    }

    /** Ratings from 0 (none) through 10 to 50, as in {@link MediaFileWSController.MediaFileDirectoryEntry}. */
    public record Ratings(int id, int userRating, double averageRating) {
    }

}
