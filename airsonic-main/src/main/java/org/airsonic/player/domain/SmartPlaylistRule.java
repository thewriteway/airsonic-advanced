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
package org.airsonic.player.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

/**
 * The filters of the shuffle play form. Unlike {@link RandomSearchCriteria}, which is made from it for each search,
 * it can be stored: "6 months ago" stays relative to the time of the search, and the music folder is only named.
 *
 * Smart playlists store it as JSON, so renaming a component or a {@link Period} needs a database migration.
 *
 * @param size             the maximum number of songs
 * @param genre            null for any genre
 * @param musicFolderId    null for all the music folders of the user
 * @param starred          whether the song must be starred or must not be, null for both
 * @param lastPlayed       null for any time
 * @param lastPlayedWithin true for songs played since {@code lastPlayed}, false for songs that were not (or never were)
 * @param format           null for any format
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SmartPlaylistRule(
        int size,
        String genre,
        Integer fromYear,
        Integer toYear,
        Integer musicFolderId,
        Boolean starred,
        Integer minAlbumRating,
        Integer maxAlbumRating,
        Period lastPlayed,
        boolean lastPlayedWithin,
        Integer minPlayCount,
        Integer maxPlayCount,
        String format,
        Period addedWithin,
        String artist,
        Integer longerThanMinutes,
        Integer shorterThanMinutes,
        Integer minBitRate,
        Integer maxBitRate,
        Order order
) {

    /** The same rule for at least one and at most the given number of songs. */
    public SmartPlaylistRule limitedTo(int maxSize) {
        return new SmartPlaylistRule(Math.clamp(size, 1, maxSize), genre, fromYear, toYear, musicFolderId, starred, minAlbumRating,
                maxAlbumRating, lastPlayed, lastPlayedWithin, minPlayCount, maxPlayCount, format, addedWithin, artist,
                longerThanMinutes, shorterThanMinutes, minBitRate, maxBitRate, order);
    }

    /** Starts a rule for the given number of songs, any songs unless filters are added. */
    public static Builder builder(int size) {
        return new Builder(size);
    }

    /** The songs to prefer when more match than fit, which is also their order. Without one they are picked at random. */
    public enum Order {
        NEWEST("newest"),
        MOST_PLAYED("mostplayed"),
        RECENTLY_PLAYED("recentlyplayed");

        private final String code;

        Order(String code) {
            this.code = code;
        }

        /** The value in the form, which also ends the key of the label (more.random.order.*). */
        public String getCode() {
            return code;
        }

        /** The order with the given code, or null if there is none. */
        public static Order of(String code) {
            return Stream.of(values()).filter(o -> o.code.equals(code)).findAny().orElse(null);
        }
    }

    public enum Period {
        DAY("1day", ChronoUnit.DAYS.getDuration()),
        WEEK("1week", ChronoUnit.WEEKS.getDuration()),
        MONTH("1month", ChronoUnit.MONTHS.getDuration()),
        THREE_MONTHS("3months", ChronoUnit.MONTHS.getDuration().multipliedBy(3)),
        SIX_MONTHS("6months", ChronoUnit.MONTHS.getDuration().multipliedBy(6)),
        YEAR("1year", ChronoUnit.YEARS.getDuration());

        private final String code;
        private final Duration duration;

        Period(String code, Duration duration) {
            this.code = code;
            this.duration = duration;
        }

        /** The value in the form, which also ends the key of the label (more.random.*). */
        public String getCode() {
            return code;
        }

        /** The period with the given code, or null if there is none. */
        public static Period of(String code) {
            return Stream.of(values()).filter(p -> p.code.equals(code)).findAny().orElse(null);
        }
    }

    /**
     * @param musicFolders the folders to search, already limited to {@link #musicFolderId}
     * @param now          the time the last played filter is relative to
     */
    public RandomSearchCriteria toCriteria(List<MusicFolder> musicFolders, Instant now) {
        Instant playedLimit = lastPlayed == null ? null : now.minus(lastPlayed.duration);
        return new RandomSearchCriteria(
                size,
                genre,
                fromYear,
                toYear,
                musicFolders,
                lastPlayedWithin ? playedLimit : null,
                lastPlayedWithin ? null : playedLimit,
                minAlbumRating,
                maxAlbumRating,
                minPlayCount,
                maxPlayCount,
                !Boolean.FALSE.equals(starred),
                !Boolean.TRUE.equals(starred),
                format,
                addedWithin == null ? null : now.minus(addedWithin.duration),
                artist,
                longerThanMinutes,
                shorterThanMinutes,
                minBitRate,
                maxBitRate,
                order);
    }

    /** The years for display, or null if any year will do. */
    public String describeYears() {
        return describe(fromYear, toYear);
    }

    /** The album rating for display, or null if any rating will do. */
    public String describeAlbumRating() {
        return describe(minAlbumRating, maxAlbumRating);
    }

    /** The play count for display, or null if any count will do. */
    public String describePlayCount() {
        return describe(minPlayCount, maxPlayCount);
    }

    /** The length in minutes for display, or null if any length will do. */
    public String describeLength() {
        if (longerThanMinutes == null) {
            return shorterThanMinutes == null ? null : "< " + shorterThanMinutes;
        }
        return "> " + longerThanMinutes + (shorterThanMinutes == null ? "" : ", < " + shorterThanMinutes);
    }

    /** The bitrate for display, or null if any bitrate will do. */
    public String describeBitRate() {
        return describe(minBitRate, maxBitRate);
    }

    private static String describe(Integer min, Integer max) {
        if (min == null) {
            return max == null ? null : "\u2264 " + max;
        }
        if (max == null) {
            return "\u2265 " + min;
        }
        return min.equals(max) ? String.valueOf(min) : min + " \u2013 " + max;
    }

    public static final class Builder {

        private final int size;
        private String genre;
        private Integer fromYear;
        private Integer toYear;
        private Integer musicFolderId;
        private Boolean starred;
        private Integer minAlbumRating;
        private Integer maxAlbumRating;
        private Period lastPlayed;
        private boolean lastPlayedWithin;
        private Integer minPlayCount;
        private Integer maxPlayCount;
        private String format;
        private Period addedWithin;
        private String artist;
        private Integer longerThanMinutes;
        private Integer shorterThanMinutes;
        private Integer minBitRate;
        private Integer maxBitRate;
        private Order order;

        private Builder(int size) {
            this.size = size;
        }

        public Builder genre(String genre) {
            this.genre = genre;
            return this;
        }

        public Builder years(Integer from, Integer to) {
            this.fromYear = from;
            this.toYear = to;
            return this;
        }

        public Builder musicFolderId(Integer musicFolderId) {
            this.musicFolderId = musicFolderId;
            return this;
        }

        public Builder starred(Boolean starred) {
            this.starred = starred;
            return this;
        }

        public Builder albumRating(Integer min, Integer max) {
            this.minAlbumRating = min;
            this.maxAlbumRating = max;
            return this;
        }

        public Builder playedWithin(Period period) {
            this.lastPlayed = period;
            this.lastPlayedWithin = true;
            return this;
        }

        public Builder notPlayedWithin(Period period) {
            this.lastPlayed = period;
            this.lastPlayedWithin = false;
            return this;
        }

        public Builder playCount(Integer min, Integer max) {
            this.minPlayCount = min;
            this.maxPlayCount = max;
            return this;
        }

        /** A file format, or {@link RandomSearchCriteria#LOSSLESS} for all lossless ones. */
        public Builder format(String format) {
            this.format = format;
            return this;
        }

        public Builder addedWithin(Period period) {
            this.addedWithin = period;
            return this;
        }

        /** A part of the name of the artist or album artist. */
        public Builder artist(String artist) {
            this.artist = artist;
            return this;
        }

        public Builder minutes(Integer longerThan, Integer shorterThan) {
            this.longerThanMinutes = longerThan;
            this.shorterThanMinutes = shorterThan;
            return this;
        }

        public Builder bitRate(Integer min, Integer max) {
            this.minBitRate = min;
            this.maxBitRate = max;
            return this;
        }

        public Builder order(Order order) {
            this.order = order;
            return this;
        }

        public SmartPlaylistRule build() {
            return new SmartPlaylistRule(size, genre, fromYear, toYear, musicFolderId, starred, minAlbumRating, maxAlbumRating,
                    lastPlayed, lastPlayedWithin, minPlayCount, maxPlayCount, format, addedWithin, artist, longerThanMinutes,
                    shorterThanMinutes, minBitRate, maxBitRate, order);
        }
    }
}
