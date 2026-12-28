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

import org.airsonic.player.domain.SmartPlaylistRule.Order;
import org.airsonic.player.domain.SmartPlaylistRule.Period;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmartPlaylistRuleTest {

    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private static SmartPlaylistRule rule(Boolean starred, Period lastPlayed, boolean within) {
        SmartPlaylistRule.Builder rule = SmartPlaylistRule.builder(20).genre("Rock").years(1990, 2000).musicFolderId(3)
                .starred(starred).albumRating(2, 5).playCount(1, null).format("flac")
                .addedWithin(Period.WEEK).artist("Beatles").minutes(3, 6).bitRate(192, 320).order(Order.MOST_PLAYED);
        return (within ? rule.playedWithin(lastPlayed) : rule.notPlayedWithin(lastPlayed)).build();
    }

    @Test
    void criteriaHaveAllFilters() {
        RandomSearchCriteria criteria = rule(null, null, false).toCriteria(List.of(), NOW);

        assertEquals(20, criteria.getCount());
        assertEquals("Rock", criteria.getGenre());
        assertEquals(1990, criteria.getFromYear());
        assertEquals(2000, criteria.getToYear());
        assertEquals(2, criteria.getMinAlbumRating());
        assertEquals(5, criteria.getMaxAlbumRating());
        assertEquals(1, criteria.getMinPlayCount());
        assertNull(criteria.getMaxPlayCount());
        assertEquals("flac", criteria.getFormat());
        assertNull(criteria.getMinLastPlayedDate());
        assertNull(criteria.getMaxLastPlayedDate());
        assertTrue(criteria.isShowStarredSongs());
        assertTrue(criteria.isShowUnstarredSongs());
        assertEquals(NOW.minus(Duration.ofDays(7)), criteria.getMinCreatedDate());
        assertEquals("Beatles", criteria.getArtist());
        assertEquals(3, criteria.getLongerThanMinutes());
        assertEquals(6, criteria.getShorterThanMinutes());
        assertEquals(192, criteria.getMinBitRate());
        assertEquals(320, criteria.getMaxBitRate());
        assertEquals(Order.MOST_PLAYED, criteria.getOrder());
    }

    @Test
    void limitingTheSizeKeepsTheRest() {
        SmartPlaylistRule rule = rule(true, Period.WEEK, true);

        assertEquals(rule, rule.limitedTo(20));
        assertEquals(5, rule.limitedTo(5).size());
        assertEquals(rule.toString().replace("size=20", "size=5"), rule.limitedTo(5).toString());
    }

    @Test
    void templatesHaveTheirRules() {
        assertEquals(SmartPlaylistRule.builder(50).order(Order.NEWEST).build(), SmartPlaylistTemplate.RECENTLY_ADDED.toRule(null));
        assertEquals(SmartPlaylistRule.builder(50).playCount(null, 0).build(), SmartPlaylistTemplate.NEVER_PLAYED.toRule(null));
        assertEquals(SmartPlaylistRule.builder(50).starred(true).notPlayedWithin(Period.SIX_MONTHS).build(),
                SmartPlaylistTemplate.FORGOTTEN_FAVOURITES.toRule(null));
        assertEquals(SmartPlaylistRule.builder(50).order(Order.MOST_PLAYED).build(), SmartPlaylistTemplate.MOST_PLAYED.toRule(null));
        assertEquals(SmartPlaylistRule.builder(50).years(1990, 1999).build(), SmartPlaylistTemplate.DECADE.toRule(1990));
        assertThrows(IllegalArgumentException.class, () -> SmartPlaylistTemplate.DECADE.toRule(null));
        assertThrows(IllegalArgumentException.class, () -> SmartPlaylistTemplate.DECADE.toRule(1995));
    }

    @Test
    void starredFilterSelectsOneKindOfSongs() {
        RandomSearchCriteria starred = rule(true, null, false).toCriteria(List.of(), NOW);
        assertTrue(starred.isShowStarredSongs());
        assertFalse(starred.isShowUnstarredSongs());

        RandomSearchCriteria unstarred = rule(false, null, false).toCriteria(List.of(), NOW);
        assertFalse(unstarred.isShowStarredSongs());
        assertTrue(unstarred.isShowUnstarredSongs());
    }

    @Test
    void lastPlayedIsRelativeToTheTimeOfTheSearch() {
        Instant weekAgo = NOW.minus(Duration.ofDays(7));

        RandomSearchCriteria notSince = rule(null, Period.WEEK, false).toCriteria(List.of(), NOW);
        assertNull(notSince.getMinLastPlayedDate());
        assertEquals(weekAgo, notSince.getMaxLastPlayedDate());

        RandomSearchCriteria since = rule(null, Period.WEEK, true).toCriteria(List.of(), NOW);
        assertEquals(weekAgo, since.getMinLastPlayedDate());
        assertNull(since.getMaxLastPlayedDate());
    }

    @Test
    void rangesAreDescribed() {
        SmartPlaylistRule rule = rule(null, null, false);
        assertEquals("1990 \u2013 2000", rule.describeYears());
        assertEquals("2 \u2013 5", rule.describeAlbumRating());
        assertEquals("\u2265 1", rule.describePlayCount());

        assertEquals("> 3, < 6", rule.describeLength());
        assertEquals("192 \u2013 320", rule.describeBitRate());

        SmartPlaylistRule other = SmartPlaylistRule.builder(20).years(2020, 2020).playCount(null, 4).minutes(null, 4).build();
        assertEquals("< 4", other.describeLength());
        assertNull(other.describeBitRate());
        assertNull(SmartPlaylistRule.builder(20).build().describeLength());
        assertEquals("2020", other.describeYears());
        assertNull(other.describeAlbumRating());
        assertEquals("\u2264 4", other.describePlayCount());
    }

    @Test
    void periodsAreFoundByTheirFormValue() {
        assertEquals(Period.SIX_MONTHS, Period.of("6months"));
        assertNull(Period.of("any"));
        assertNull(Period.of(null));
    }
}
