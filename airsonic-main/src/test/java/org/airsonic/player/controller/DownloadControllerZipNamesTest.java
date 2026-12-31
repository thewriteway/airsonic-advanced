package org.airsonic.player.controller;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DownloadControllerZipNamesTest {

    @Test
    void filesOfTheSameNameGetANumber() {
        Path root = Path.of("music");
        List<Path> paths = List.of(
                root.resolve("A/01 - Intro.mp3"),
                root.resolve("B/01 - Intro.mp3"),
                root.resolve("C/01 - intro.MP3"),
                root.resolve("C/01 - Intro (2).mp3"),
                root.resolve("A/01 - Intro.mp3"),
                root.resolve("A/cover"),
                root.resolve("B/cover"));

        assertThat(DownloadController.uniqueNames(paths).values()).containsExactly(
                "01 - Intro.mp3", "01 - Intro (2).mp3", "01 - intro (3).MP3", "01 - Intro (2) (2).mp3", "cover", "cover (2)");
    }
}
