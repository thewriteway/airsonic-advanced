package org.airsonic.player.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranscodeInputStreamTest {

    @TempDir
    private Path home;

    @Test
    void deletesTheTempCopyWhenClosed() throws IOException {
        Path tmpDir = Files.createDirectories(home.resolve("tmp").resolve("transcode"));
        Path copy = Files.createFile(tmpDir.resolve("airsonic-transcode-1.mp3"));

        new TranscodeInputStream(command(), null, copy, tmpDir).close();

        assertFalse(Files.exists(copy));
    }

    @Test
    void deletesNothingOutsideTheTempDirectory() throws IOException {
        Path tmpDir = Files.createDirectories(home.resolve("tmp").resolve("transcode"));
        Path song = Files.createFile(home.resolve("song.mp3"));

        new TranscodeInputStream(command(), null, tmpDir.resolve("../../song.mp3"), tmpDir).close();

        assertTrue(Files.exists(song));
    }

    private static ProcessBuilder command() {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-version");
    }
}
