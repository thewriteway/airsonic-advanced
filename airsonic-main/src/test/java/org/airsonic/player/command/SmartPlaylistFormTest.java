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
import org.airsonic.player.domain.SmartPlaylistTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SmartPlaylistFormTest {

    private static Integer number(Map<String, String> values, String field) {
        return values.containsKey(field) ? Integer.valueOf(values.get(field)) : null;
    }

    private static SmartPlaylistForm form(Map<String, String> values) {
        return new SmartPlaylistForm(number(values, "size"), values.get("genre"), values.get("year"), values.get("songRating"),
                values.get("lastPlayedValue"), values.get("lastPlayedComp"), number(values, "albumRatingValue"),
                values.get("albumRatingComp"), number(values, "playCountValue"), values.get("playCountComp"),
                number(values, "musicFolderId"), values.get("format"), values.get("addedWithin"), values.get("artist"),
                number(values, "lengthValue"), values.get("lengthComp"), number(values, "bitRateValue"), values.get("bitRateComp"),
                values.get("order"));
    }

    static Stream<SmartPlaylistRule> rules() {
        return Stream.concat(
                Stream.of(SmartPlaylistTemplate.values()).map(template -> template.toRule(1990)),
                Stream.of(
                        SmartPlaylistRule.builder(20).build(),
                        SmartPlaylistRule.builder(100).genre("Rock").years(1990, 2000).musicFolderId(4).starred(true)
                                .albumRating(3, null).playedWithin(Period.WEEK).playCount(6, null).format("lossless")
                                .addedWithin(Period.MONTH).artist("Beatles").minutes(10, null).bitRate(320, null)
                                .order(Order.RECENTLY_PLAYED).build(),
                        SmartPlaylistRule.builder(10).starred(false).albumRating(null, 2).notPlayedWithin(Period.YEAR)
                                .playCount(null, 4).minutes(null, 4).bitRate(null, 191).build(),
                        SmartPlaylistRule.builder(10).albumRating(5, 5).build()));
    }

    @ParameterizedTest
    @MethodSource("rules")
    void fieldsShowTheRuleTheyWereSavedAs(SmartPlaylistRule rule) {
        assertEquals(rule, form(SmartPlaylistForm.valuesOf(rule)).toRule().build());
    }

    @Test
    void comparisonsAreShownAsTheFieldsOfferThem() {
        Map<String, String> values = SmartPlaylistForm.valuesOf(SmartPlaylistRule.builder(10).playCount(null, 4).bitRate(null, 191).build());

        assertEquals("lt 5", values.get("playCountComp") + " " + values.get("playCountValue"));
        assertEquals("lt 192", values.get("bitRateComp") + " " + values.get("bitRateValue"));
    }
}
