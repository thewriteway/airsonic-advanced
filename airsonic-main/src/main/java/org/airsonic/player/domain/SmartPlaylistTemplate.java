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

/**
 * The ready-made smart playlists. Their names are the texts playlist2.smart.template.*.
 */
public enum SmartPlaylistTemplate {
    RECENTLY_ADDED("recentlyadded"),
    NEVER_PLAYED("neverplayed"),
    FORGOTTEN_FAVOURITES("forgotten"),
    MOST_PLAYED("mostplayed"),
    DECADE("decade");

    private static final int SIZE = 50;

    private final String code;

    SmartPlaylistTemplate(String code) {
        this.code = code;
    }

    /** The end of the key of its name. */
    public String getCode() {
        return code;
    }

    /**
     * @param decade the first year of the decade, used by {@link #DECADE} only
     */
    public SmartPlaylistRule toRule(Integer decade) {
        SmartPlaylistRule.Builder rule = SmartPlaylistRule.builder(SIZE);
        return switch (this) {
            case RECENTLY_ADDED -> rule.order(Order.NEWEST).build();
            case NEVER_PLAYED -> rule.playCount(null, 0).build();
            case FORGOTTEN_FAVOURITES -> rule.starred(true).notPlayedWithin(Period.SIX_MONTHS).build();
            case MOST_PLAYED -> rule.order(Order.MOST_PLAYED).build();
            case DECADE -> {
                if (decade == null || decade % 10 != 0) {
                    throw new IllegalArgumentException("Not a decade: " + decade);
                }
                yield rule.years(decade, decade + 9).build();
            }
        };
    }
}
