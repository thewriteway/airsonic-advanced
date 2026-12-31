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
 */
package org.airsonic.player.ajax;

import org.airsonic.player.domain.PodcastChannel;
import org.airsonic.player.service.PodcastPersistenceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PodcastWSControllerTest {

    @Mock
    private PodcastPersistenceService podcastPersistenceService;
    @InjectMocks
    private PodcastWSController controller;

    @Test
    void returnsChannel() {
        PodcastChannel channel = new PodcastChannel("http://example.com/feed");
        when(podcastPersistenceService.getChannel(2)).thenReturn(channel);
        when(podcastPersistenceService.getEpisodes(channel.getId())).thenReturn(List.of());

        assertEquals("http://example.com/feed", controller.getPodcastChannel(2).getUrl());
    }

    /** The page asks for a channel after each update, but a new one is removed again if its feed can't be loaded. */
    @Test
    void returnsNothingForRemovedChannel() {
        when(podcastPersistenceService.getChannel(2)).thenReturn(null);

        assertNull(controller.getPodcastChannel(2));
    }
}
