package org.airsonic.player.service.upnp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.jupnp.support.model.BrowseResult;
import org.jupnp.support.model.SortCriterion;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DispatchingContentDirectoryTest {

    private static final SortCriterion[] UNSORTED = {};

    @Mock
    private UpnpProcessorRouter router;
    @Mock
    private ArtistUpnpProcessor artistProcessor;
    @InjectMocks
    private DispatchingContentDirectory contentDirectory;

    static Stream<Arguments> artistCriteria() {
        String artists = "upnp:class derivedfrom \"object.container.person.musicArtist\"";
        return Stream.of(
                arguments(artists + " and dc:title contains \"Abba\"", "Abba"),
                arguments(artists + " and dc:title contains \"Abba\"\n", "Abba"),
                arguments(artists + " and dc:title contains \"Pink Floyd\"", "Pink Floyd"),
                arguments("(dc:title contains \"Pink Floyd\") and (" + artists + ")", "Pink Floyd"),
                arguments("dc:title = \"Pink Floyd\" and " + artists + " and @refID exists false", "Pink Floyd"),
                arguments(artists + " and dc:title contains \"\\\"Weird Al\\\" Yankovic\"", "\"Weird Al\" Yankovic"),
                arguments(artists + " and dc:title contains \"AC\\\\DC live\"", "AC\\DC live"));
    }

    @ParameterizedTest
    @MethodSource("artistCriteria")
    void searchesArtistsByTheTitleInTheCriteria(String criteria, String title) throws Exception {
        BrowseResult expected = new BrowseResult("", 0, 0);
        when(router.getArtistProcessor()).thenReturn(artistProcessor);
        when(artistProcessor.searchByName(title, 0, 10, UNSORTED)).thenReturn(expected);

        assertSame(expected, contentDirectory.search("0", criteria, "*", 0, 10, UNSORTED));
    }

    @Test
    void longCriteriaDoNotSlowTheSearchDown() {
        String criteria = "upnp:class = " + "\"".repeat(500_000) + "\ndc:title = " + "\"".repeat(500_000) + "\n";

        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> contentDirectory.search("0", criteria, "*", 0, 10, UNSORTED));

        verifyNoInteractions(router);
    }
}
