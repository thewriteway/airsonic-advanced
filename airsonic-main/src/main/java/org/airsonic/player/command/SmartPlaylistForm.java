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
package org.airsonic.player.command;

import org.airsonic.player.domain.SmartPlaylistRule;
import org.airsonic.player.domain.SmartPlaylistRule.Order;
import org.airsonic.player.domain.SmartPlaylistRule.Period;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

import java.util.HashMap;
import java.util.Map;

/**
 * The fields of the shuffle play filters (shuffleFilters.html), which are also the rule of a smart playlist.
 */
public record SmartPlaylistForm(
        Integer size,
        String genre,
        String year,
        String songRating,
        String lastPlayedValue,
        String lastPlayedComp,
        Integer albumRatingValue,
        String albumRatingComp,
        Integer playCountValue,
        String playCountComp,
        Integer musicFolderId,
        String format,
        String addedWithin,
        String artist,
        Integer lengthValue,
        String lengthComp,
        Integer bitRateValue,
        String bitRateComp,
        String order
) {

    private static final String ANY = "any";

    public SmartPlaylistRule.Builder toRule() {
        Integer fromYear = null;
        Integer toYear = null;
        if (StringUtils.isNotBlank(year) && !Strings.CI.equals(ANY, year)) {
            String[] tmp = StringUtils.split(year);
            fromYear = Integer.valueOf(tmp[0]);
            toYear = Integer.valueOf(tmp[1]);
        }

        Boolean starred = null;
        if (Strings.CI.equals("starred", songRating)) {
            starred = true;
        } else if (Strings.CI.equals("unstarred", songRating)) {
            starred = false;
        }

        SmartPlaylistRule.Builder rule = SmartPlaylistRule.builder(size == null ? 24 : size)
                .genre(anyToNull(genre))
                .years(fromYear, toYear)
                .musicFolderId(musicFolderId == null || musicFolderId < 0 ? null : musicFolderId)
                .starred(starred)
                .albumRating(minimum(albumRatingComp, albumRatingValue), maximum(albumRatingComp, albumRatingValue))
                .playCount(minimum(playCountComp, playCountValue), maximum(playCountComp, playCountValue))
                .format(anyToNull(format))
                .addedWithin(Period.of(addedWithin))
                .artist(StringUtils.trimToNull(artist))
                .minutes("gt".equals(lengthComp) ? lengthValue : null, "lt".equals(lengthComp) ? lengthValue : null)
                .bitRate(minimum(bitRateComp, bitRateValue), maximum(bitRateComp, bitRateValue))
                .order(Order.of(order));
        // "<" 1 week ago: not played since then, ">": played since then
        if ("gt".equals(lastPlayedComp)) {
            rule.playedWithin(Period.of(lastPlayedValue));
        } else if ("lt".equals(lastPlayedComp)) {
            rule.notPlayedWithin(Period.of(lastPlayedValue));
        }
        return rule;
    }

    /**
     * The values that make the fields show the given rule, by field name. Fields without a value keep their default.
     */
    public static Map<String, String> valuesOf(SmartPlaylistRule rule) {
        Map<String, String> values = new HashMap<>();
        put(values, "size", rule.size());
        put(values, "genre", rule.genre());
        if (rule.fromYear() != null || rule.toYear() != null) {
            values.put("year", (rule.fromYear() == null ? 0 : rule.fromYear()) + " " + (rule.toYear() == null ? 9999 : rule.toYear()));
        }
        if (rule.starred() != null) {
            values.put("songRating", rule.starred() ? "starred" : "unstarred");
        }
        if (rule.lastPlayed() != null) {
            values.put("lastPlayedComp", rule.lastPlayedWithin() ? "gt" : "lt");
            values.put("lastPlayedValue", rule.lastPlayed().getCode());
        }
        if (rule.minAlbumRating() != null) {
            values.put("albumRatingComp", rule.minAlbumRating().equals(rule.maxAlbumRating()) ? "eq" : "ge");
            put(values, "albumRatingValue", rule.minAlbumRating());
        } else if (rule.maxAlbumRating() != null) {
            values.put("albumRatingComp", "le");
            put(values, "albumRatingValue", rule.maxAlbumRating());
        }
        // these fields offer "<" and ">" only, but the rule has the smallest or largest value itself
        if (rule.minPlayCount() != null) {
            values.put("playCountComp", "gt");
            put(values, "playCountValue", rule.minPlayCount() - 1);
        } else if (rule.maxPlayCount() != null) {
            values.put("playCountComp", "lt");
            put(values, "playCountValue", rule.maxPlayCount() + 1);
        }
        put(values, "musicFolderId", rule.musicFolderId());
        put(values, "format", rule.format());
        if (rule.addedWithin() != null) {
            values.put("addedWithin", rule.addedWithin().getCode());
        }
        put(values, "artist", rule.artist());
        if (rule.longerThanMinutes() != null) {
            values.put("lengthComp", "gt");
            put(values, "lengthValue", rule.longerThanMinutes());
        } else if (rule.shorterThanMinutes() != null) {
            values.put("lengthComp", "lt");
            put(values, "lengthValue", rule.shorterThanMinutes());
        }
        if (rule.minBitRate() != null) {
            values.put("bitRateComp", "ge");
            put(values, "bitRateValue", rule.minBitRate());
        } else if (rule.maxBitRate() != null) {
            values.put("bitRateComp", "lt");
            put(values, "bitRateValue", rule.maxBitRate() + 1);
        }
        if (rule.order() != null) {
            values.put("order", rule.order().getCode());
        }
        return values;
    }

    private static void put(Map<String, String> values, String field, Object value) {
        if (value != null) {
            values.put(field, value.toString());
        }
    }

    private static String anyToNull(String value) {
        return Strings.CI.equals(ANY, value) ? null : value;
    }

    /** The smallest value that satisfies the comparison, or null if there is no lower limit. */
    private static Integer minimum(String comparison, Integer value) {
        if (value == null || comparison == null) {
            return null;
        }
        return switch (comparison) {
            case "gt" -> value + 1;
            case "ge", "eq" -> value;
            default -> null;
        };
    }

    /** The largest value that satisfies the comparison, or null if there is no upper limit. */
    private static Integer maximum(String comparison, Integer value) {
        if (value == null || comparison == null) {
            return null;
        }
        return switch (comparison) {
            case "lt" -> value - 1;
            case "le", "eq" -> value;
            default -> null;
        };
    }
}
