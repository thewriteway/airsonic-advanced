package org.airsonic.player.repository;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MediaFile.MediaType;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.RandomSearchCriteria;
import org.airsonic.player.domain.entity.StarredMediaFile;
import org.airsonic.player.domain.entity.UserRating;
import org.springframework.data.jpa.domain.Specification;

import jakarta.persistence.criteria.*;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MediaFileSpecifications {

    private static final String MEDIA_TYPE = "mediaType";

    // escape character for LIKE patterns; deliberately not backslash so it can never
    // collide with the path separator that is appended unescaped to the prefix
    private static final char LIKE_ESCAPE_CHAR = '!';

    // formats that are always lossless; m4a is not one of them, as it is AAC more often than ALAC
    private static final List<String> LOSSLESS_FORMATS = List.of("flac", "wav", "aif", "aiff", "ape", "shn", "wv", "tta", "tak", "dsf", "dff");

    public static Specification<MediaFile> matchCriteria(RandomSearchCriteria criteria, String username, String databaseType, String genreSeparators) {
        return (Root<MediaFile> root, CriteriaQuery<?> query, CriteriaBuilder cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // base conditions
            predicates.add(cb.isTrue(root.get("present")));
            predicates.add(cb.equal(root.get(MEDIA_TYPE), MediaType.MUSIC));
            predicates.add(cb.isNull(root.get("indexPath"))); // exclude indexed files

            // starred conditions
            boolean joinStarred = criteria.isShowStarredSongs() ^ criteria.isShowUnstarredSongs();
            if (joinStarred) {
                Subquery<StarredMediaFile> subquery = query.subquery(StarredMediaFile.class);
                Root<StarredMediaFile> starredRoot = subquery.from(StarredMediaFile.class);
                subquery.select(starredRoot);

                Predicate userPredicate = cb.equal(starredRoot.get("username"), username);
                Predicate mediaFilePredicate = cb.equal(starredRoot.get("mediaFile"), root);

                if (criteria.isShowStarredSongs()) {
                    subquery.where(cb.and(userPredicate, mediaFilePredicate));
                    predicates.add(cb.exists(subquery));
                } else if (criteria.isShowUnstarredSongs()) {
                    subquery.where(cb.and(userPredicate, mediaFilePredicate));
                    predicates.add(cb.not(cb.exists(subquery)));
                }
            }
            // album rating conditions
            boolean joinAlbumRating = criteria.getMinAlbumRating() != null || criteria.getMaxAlbumRating() != null;
            if (joinAlbumRating) {
                Subquery<String> albumSubquery = query.subquery(String.class);
                Root<UserRating> ratingRoot = albumSubquery.from(UserRating.class);
                Root<MediaFile> albumRoot = albumSubquery.from(MediaFile.class);
                albumSubquery.select(albumRoot.get("path"));

                List<Predicate> ratingPredicates = new ArrayList<>();
                ratingPredicates.add(cb.equal(ratingRoot.get("username"), username));
                ratingPredicates.add(cb.equal(albumRoot.get(MEDIA_TYPE), MediaType.ALBUM));
                ratingPredicates.add(cb.equal(ratingRoot.get("mediaFileId"), albumRoot.get("id")));

                if (criteria.getMinAlbumRating() != null) {
                    ratingPredicates.add(cb.greaterThanOrEqualTo(ratingRoot.<Integer>get("rating"), criteria.getMinAlbumRating()));
                }
                if (criteria.getMaxAlbumRating() != null) {
                    ratingPredicates.add(cb.lessThanOrEqualTo(ratingRoot.<Integer>get("rating"), criteria.getMaxAlbumRating()));
                }

                albumSubquery.where(cb.and(ratingPredicates.toArray(new Predicate[0])));

                predicates.add(cb.in(root.get("parentPath")).value(albumSubquery));
            }

            // folder conditions
            if (!criteria.getMusicFolders().isEmpty()) {
                predicates.add(root.get("folder").in(criteria.getMusicFolders()));
            }

            // genre conditions
            if (criteria.getGenre() != null) {
                predicates.add(GenreSpecifications.matches(cb, root.get("genre"), criteria.getGenre(), genreSeparators));
            }
            // year conditions
            if (criteria.getFromYear() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("year"), criteria.getFromYear()));
            }
            if (criteria.getToYear() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("year"), criteria.getToYear()));
            }
            // format conditions
            if (RandomSearchCriteria.LOSSLESS.equals(criteria.getFormat())) {
                predicates.add(root.get("format").in(LOSSLESS_FORMATS));
            } else if (criteria.getFormat() != null) {
                predicates.add(cb.equal(root.get("format"), criteria.getFormat()));
            }
            // last played conditions
            if (criteria.getMinLastPlayedDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("lastPlayed"), criteria.getMinLastPlayedDate()));
            }
            if (criteria.getMaxLastPlayedDate() != null) {
                if (criteria.getMinLastPlayedDate() == null) {
                    predicates.add(cb.or(cb.isNull(root.get("lastPlayed")),
                            cb.lessThanOrEqualTo(root.get("lastPlayed"), criteria.getMaxLastPlayedDate())));
                } else {
                    predicates.add(cb.lessThanOrEqualTo(root.get("lastPlayed"), criteria.getMaxLastPlayedDate()));
                }
            }

            // play count conditions
            if (criteria.getMinPlayCount() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("playCount"), criteria.getMinPlayCount()));
            }

            if (criteria.getMaxPlayCount() != null) {
                if (criteria.getMinPlayCount() == null) {
                    predicates.add(cb.or(cb.isNull(root.get("playCount")),
                            cb.lessThanOrEqualTo(root.get("playCount"), criteria.getMaxPlayCount())));
                } else {
                    predicates.add(cb.lessThanOrEqualTo(root.get("playCount"), criteria.getMaxPlayCount()));
                }
            }
            // date added conditions
            if (criteria.getMinCreatedDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("created"), criteria.getMinCreatedDate()));
            }
            // artist conditions
            if (criteria.getArtist() != null) {
                String pattern = "%" + escapeLike(criteria.getArtist().toLowerCase(Locale.ROOT)) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("artist")), pattern, LIKE_ESCAPE_CHAR),
                        cb.like(cb.lower(root.get("albumArtist")), pattern, LIKE_ESCAPE_CHAR)));
            }
            // length conditions
            if (criteria.getLongerThanMinutes() != null) {
                predicates.add(cb.greaterThan(root.get("duration"), criteria.getLongerThanMinutes() * 60.0));
            }
            if (criteria.getShorterThanMinutes() != null) {
                predicates.add(cb.lessThan(root.get("duration"), criteria.getShorterThanMinutes() * 60.0));
            }
            // bitrate conditions
            if (criteria.getMinBitRate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("bitRate"), criteria.getMinBitRate()));
            }
            if (criteria.getMaxBitRate() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("bitRate"), criteria.getMaxBitRate()));
            }

            // the id makes the pick among equal songs the same every time
            switch (criteria.getOrder()) {
                case NEWEST -> query.orderBy(cb.desc(root.get("created")), cb.desc(root.get("id")));
                case MOST_PLAYED -> {
                    predicates.add(cb.greaterThan(root.get("playCount"), 0));
                    query.orderBy(cb.desc(root.get("playCount")), cb.desc(root.get("id")));
                }
                case RECENTLY_PLAYED -> {
                    predicates.add(cb.isNotNull(root.get("lastPlayed")));
                    query.orderBy(cb.desc(root.get("lastPlayed")), cb.desc(root.get("id")));
                }
                case null -> query.orderBy(cb.asc(randomFunction(cb, databaseType)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * Matches the audio files a walk of the parent's subtree would collect: present rows of the
     * given folder whose path lies strictly below the parent path, excluding videos and
     * directories, with virtual-track visibility applied, ordered by the database's random
     * function so a {@code Pageable} bounds the pick to N rows.
     *
     * @param folder            the music folder the parent belongs to
     * @param parentPath        the parent's folder-relative path; empty means the folder root
     * @param hideVirtualTracks whether virtual (cue-indexed) tracks are hidden in favour of their
     *                          physical file
     * @param databaseType      selects the dialect's random function
     */
    public static Specification<MediaFile> randomSongsUnderParent(MusicFolder folder, String parentPath, boolean hideVirtualTracks, String databaseType) {
        return (Root<MediaFile> root, CriteriaQuery<?> query, CriteriaBuilder cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            predicates.add(cb.isTrue(root.get("present")));
            predicates.add(cb.equal(root.get("folder"), folder));
            predicates.add(root.get(MEDIA_TYPE).in(MediaType.audioTypes()));
            if (hideVirtualTracks) {
                // show the physical file, hide the tracks carved out of it
                predicates.add(cb.lessThan(root.get("startPosition"), 0.0));
            } else {
                // show the carved-out tracks, hide the physical file they index
                predicates.add(cb.or(cb.isNull(root.get("indexPath")),
                        cb.greaterThanOrEqualTo(root.get("startPosition"), 0.0)));
            }
            if (!parentPath.isEmpty()) {
                // the trailing separator keeps a sibling sharing the name prefix out of the match
                predicates.add(cb.like(root.get("path"), escapeLike(parentPath) + File.separator + "%", LIKE_ESCAPE_CHAR));
            }

            query.orderBy(cb.asc(randomFunction(cb, databaseType)));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private static String escapeLike(String value) {
        return value.replace(String.valueOf(LIKE_ESCAPE_CHAR), LIKE_ESCAPE_CHAR + String.valueOf(LIKE_ESCAPE_CHAR))
                .replace("%", LIKE_ESCAPE_CHAR + "%")
                .replace("_", LIKE_ESCAPE_CHAR + "_");
    }

    private static Expression<Double> randomFunction(CriteriaBuilder cb, String databaseType) {
        String randomFunctionName = switch (databaseType.toLowerCase()) {
            case "postgresql" -> "RANDOM";
            default -> "RAND";
        };
        return cb.function(randomFunctionName, Double.class);
    }
}
