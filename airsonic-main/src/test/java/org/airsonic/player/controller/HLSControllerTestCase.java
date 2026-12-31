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

 Copyright 2023 (C) Y.Tory
 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.controller;

import org.airsonic.player.config.AirsonicHomeConfig;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.Player;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.awt.Dimension;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author Sindre Mehus
 * @version $Id: StreamControllerTestCase.java 3307 2013-01-04 13:48:49Z sindre_mehus $
 */

@ExtendWith(MockitoExtension.class)
public class HLSControllerTestCase {

    @Mock
    private AirsonicHomeConfig homeConfig;

    @Test
    public void testParseBitRate() throws Exception {
        when(homeConfig.getAirsonicHome()).thenReturn(Files.createTempDirectory("airsonicTest").toAbsolutePath());
        HLSController controller = new HLSController(null, null, null, null, null, null, null, homeConfig);

        Pair<Integer, Dimension> pair = controller.parseBitRate("1000", null);
        assertEquals(1000, pair.getLeft().intValue());
        assertNull(pair.getRight());

        pair = controller.parseBitRate("1000@400x300", null);
        assertEquals(1000, pair.getLeft().intValue());
        assertEquals(400, pair.getRight().width);
        assertEquals(300, pair.getRight().height);

        pair = controller.parseBitRate("1000@400x300", "300x400");
        assertEquals(1000, pair.getLeft().intValue());
        assertEquals(400, pair.getRight().width);
        assertEquals(300, pair.getRight().height);

        pair = controller.parseBitRate("1000", "300x400");
        assertEquals(1000, pair.getLeft().intValue());
        assertEquals(300, pair.getRight().width);
        assertEquals(400, pair.getRight().height);

        try {
            controller.parseBitRate("asdfl", null);
            fail();
        } catch (IllegalArgumentException e) {
        }
        try {
            controller.parseBitRate("1000@300", null);
            fail();
        } catch (IllegalArgumentException e) {
        }
        try {
            controller.parseBitRate("1000@300x400ZZ", null);
            fail();
        } catch (IllegalArgumentException e) {
        }
    }

    /** Every segment names the full segment length, since it tells the transcoder where the segment starts. */
    @Test
    public void testLastSegmentUsesTheSameSession() throws Exception {
        when(homeConfig.getAirsonicHome()).thenReturn(Files.createTempDirectory("airsonicTest").toAbsolutePath());
        MediaFileService mediaFileService = mock(MediaFileService.class);
        PlayerService playerService = mock(PlayerService.class);
        MediaFile video = new MediaFile();
        video.setId(1);
        video.setMediaType(MediaFile.MediaType.VIDEO);
        video.setDuration(25.0);
        Player player = new Player();
        player.setId(3);
        when(mediaFileService.getMediaFile(1)).thenReturn(video);
        when(playerService.getPlayer(any(), any(), any())).thenReturn(player);
        HLSController controller = new HLSController(playerService, mediaFileService, mock(SecurityService.class), null, null, null, null, homeConfig);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/hls/hls.m3u8");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.handleHlsRequest(null, 1, request, response);

        String playlist = response.getContentAsString();
        assertEquals(3, StringUtils.countMatches(playlist, "duration=10"), playlist);
        assertTrue(playlist.contains("#EXTINF:5,"), playlist);
        assertTrue(playlist.contains("segmentIndex=2"), playlist);
    }
}
