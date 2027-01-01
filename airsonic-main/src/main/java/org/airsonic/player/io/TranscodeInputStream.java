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

 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.io;

import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;


/**
 * Subclass of {@link InputStream} which provides on-the-fly transcoding.
 * Instances of <code>TranscodeInputStream</code> can be chained together, for instance to convert
 * from OGG to WAV to MP3.
 *
 * @author Sindre Mehus
 */
public class TranscodeInputStream extends InputStream {

    private static final Logger LOG = LoggerFactory.getLogger(TranscodeInputStream.class);

    private InputStream processInputStream;
    private OutputStream processOutputStream;
    private Process process;
    private final Path tmpFile;
    private final Path tmpDir;

    /**
     * Creates a transcoded input stream by executing an external process. If <code>in</code> is not null,
     * data from it is copied to the command.
     *
     * @param processBuilder Used to create the external process.
     * @param in Data to feed to the process.  May be {@code null}.
     * @param tmpFile Temporary file to delete when this stream is closed.  May be {@code null}.
     * @param tmpDir Directory the temporary file was created in.  Nothing outside of it is deleted.
     * @throws IOException If an I/O error occurs.
     */
    public TranscodeInputStream(ProcessBuilder processBuilder, final InputStream in, Path tmpFile, Path tmpDir) throws IOException {
        this.tmpFile = tmpFile;
        this.tmpDir = tmpDir;
        String exe = processBuilder.command().isEmpty() ? "<unknown>" : processBuilder.command().get(0);
        int argCount = Math.max(0, processBuilder.command().size() - 1);
        LOG.info("Starting transcoder executable: {} (args={})", exe, argCount);

        process = processBuilder.start();
        processOutputStream = process.getOutputStream();
        processInputStream = process.getInputStream();

        // Must read stderr from the process, otherwise it may block.
        final String name = processBuilder.command().get(0);
        new InputStreamReaderThread(process.getErrorStream(), name, true).start();

        // Copy data in a separate thread
        if (in != null) {
            new Thread(() -> {
                try (InputStream source = in; OutputStream sink = processOutputStream) {
                    IOUtils.copy(source, sink);
                } catch (IOException x) {
                    // Intentionally ignored. Will happen if the remote player closes the stream.
                }
            }, name + " TranscodedInputStream copy thread").start();
        }
    }

    public Process getProcess() {
        return process;
    }

    /**
     * @see InputStream#read()
     */
    @Override
    public int read() throws IOException {
        return processInputStream.read();
    }

    /**
     * @see InputStream#read(byte[])
     */
    @Override
    public int read(byte[] b) throws IOException {
        return processInputStream.read(b);
    }

    /**
     * @see InputStream#read(byte[], int, int)
     */
    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        return processInputStream.read(b, off, len);
    }

    /**
     * @see InputStream#close()
     */
    @Override
    public void close() {
        IOUtils.closeQuietly(processInputStream);
        IOUtils.closeQuietly(processOutputStream);

        if (process != null) {
            process.destroy();
        }

        if (tmpFile != null) {
            // refuse to delete anything outside of the directory for temp copies, in case the path was
            // tampered with (javasecurity:S2083)
            Path target = tmpFile.toAbsolutePath().normalize();
            if (tmpDir == null || !target.startsWith(tmpDir.toAbsolutePath().normalize())) {
                LOG.warn("Refusing to delete tmp file outside the temp directory: {}", target);
                return;
            }
            waitForProcess();
            try {
                Files.deleteIfExists(target);
            } catch (IOException e) {
                LOG.warn("Failed to delete tmp file: {}", target);
            }
        }
    }

    /** Windows can't delete a file that a transcoder still has open, and it takes a moment to end. */
    private void waitForProcess() {
        try {
            if (process != null && !process.waitFor(2, TimeUnit.SECONDS)) {
                LOG.debug("Transcoder is still running");
            }
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }
}
