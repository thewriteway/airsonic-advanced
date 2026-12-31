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

 Copyright 2024 (C) Y.Tory
 Copyright 2016 (C) Airsonic Authors
 Based upon Subsonic, Copyright 2009 (C) Sindre Mehus
 */
package org.airsonic.player.controller;

import org.airsonic.player.domain.*;
import org.airsonic.player.io.PipeStreams;
import org.airsonic.player.io.PipeStreams.MonitoredResource;
import org.airsonic.player.io.PipeStreams.PipedInputStream;
import org.airsonic.player.io.PipeStreams.PipedOutputStream;
import org.airsonic.player.service.*;
import org.airsonic.player.spring.KnownLengthInputStreamResource;
import org.airsonic.player.util.FileUtil;
import org.airsonic.player.util.LambdaUtils;
import org.airsonic.player.util.StringUtil;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.context.request.ServletWebRequest;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A controller used for downloading files to a remote client. If the requested
 * path refers to a file, the given file is downloaded. If the requested path
 * refers to a directory, the entire directory (including sub-directories) are
 * downloaded as an uncompressed zip-file.
 *
 * @author Sindre Mehus
 * @author Randomnic
 */

@Controller
@RequestMapping({"/download", "/download.view"})
public class DownloadController {

    private static final Logger LOG = LoggerFactory.getLogger(DownloadController.class);

    @Autowired
    private PlayerService playerService;
    @Autowired
    private StatusService statusService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private PlaylistService playlistService;
    @Autowired
    private SettingsService settingsService;
    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private CoverArtService coverArtService;

    @GetMapping
    public ResponseEntity<Resource> handleRequest(Principal p,
            @RequestParam("id") Optional<Integer> id,
            @RequestParam(required = false, name = "playlist") Integer playlist,
            @RequestParam(required = false, name = "player") Integer player,
            @RequestParam(required = false, name = "i") List<Integer> indices,
            ServletWebRequest swr) throws Exception {
        User user = securityService.getUserByName(p.getName());
        Player transferPlayer = playerService.getPlayer(swr.getRequest(), swr.getResponse(), user.getUsername(), false, false);
        String defaultDownloadName = null;
        ResponseDTO response = null;

        Supplier<TransferStatus> statusSupplier = () -> statusService.createDownloadStatus(transferPlayer);

        Consumer<TransferStatus> statusCloser = status -> {
            statusService.removeDownloadStatus(status);
            securityService.incrementBytesDownloaded(user.getUsername(), status.getBytesTransferred());
            LOG.info("Transferred {} bytes to user: {}, player: {}", status.getBytesTransferred(), user.getUsername(), transferPlayer);
        };

        MediaFile mediaFile = id.map(mediaFileService::getMediaFile).orElse(null);
        Collection<Pair<Path, MusicFolder>> additionalFiles = Collections.emptyList();
        // playlists and play queues can hold files from folders the user may not access
        Predicate<MediaFile> accessible = f -> securityService.isFolderAccessAllowed(f, user.getUsername());

        if (mediaFile != null) {
            securityService.checkFolderAccess(mediaFile, user.getUsername());
            if (mediaFile.isFile()) {
                response = prepareResponse(Collections.singletonList(mediaFile), null, accessible, statusSupplier, statusCloser, additionalFiles);
                defaultDownloadName = FilenameUtils.getName(mediaFile.getPath());
            } else {
                if (indices == null) {
                    CoverArt art = coverArtService.getMediaFileArt(mediaFile.getId());
                    if (!CoverArt.NULL_ART.equals(art)) {
                        additionalFiles = Collections.singletonList(Pair.of(art.getRelativePath(), art.getFolder()));
                    }
                }
                response = prepareResponse(mediaFileService.getChildrenOf(mediaFile, true, false, true), indices, accessible, statusSupplier, statusCloser, additionalFiles);
                defaultDownloadName = FilenameUtils.getBaseName(mediaFile.getPath()) + ".zip";
            }
        } else if (playlist != null) {
            Playlist readablePlaylist = playlistService.getReadablePlaylist(playlist, user.getUsername());
            response = prepareResponse(playlistService.getFilesInPlaylist(playlist), indices, accessible, statusSupplier, statusCloser, additionalFiles);
            defaultDownloadName = readablePlaylist.getName() + ".zip";
        } else if (player != null) {
            response = prepareResponse(transferPlayer.getPlayQueue().getFiles(), indices, accessible, statusSupplier, statusCloser, additionalFiles);
            defaultDownloadName = "player-" + transferPlayer.getId() + "-" + transferPlayer.getName() + "-" + "playqueue.zip";
        }

        if (response == null || swr.checkNotModified(String.valueOf(response.getSize()), response.getChanged())) {
            return null;
        }

        String filename = StringUtil.fileSystemSafe(Optional.ofNullable(response.getProposedName()).orElse(defaultDownloadName));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.builder("attachment").filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType(MediaType.parseMediaType(StringUtil.getMimeType(FilenameUtils.getExtension(filename))));
        LOG.info("Downloading '{}' to {}", filename, player);
        return ResponseEntity.ok().headers(headers).body(response.getResource());
    }

    /**
     * Computes the CRC checksum for the given file.
     *
     * @param file The file to compute checksum for.
     * @return A CRC32 checksum.
     * @throws IOException If an I/O error occurs.
     */
    private static long computeCrc(Path file) throws IOException {
        try (InputStream is = Files.newInputStream(file);
                BufferedInputStream bis = new BufferedInputStream(is);
                CheckedInputStream cis = new CheckedInputStream(bis, new CRC32())) {
            byte[] buf = new byte[8192];
            while ((cis.read(buf)) != -1) {
                continue;
            }

            return cis.getChecksum().getValue();
        }
    }

    /**
     * Size of an uncompressed zip holding the given entries (name, data size), as written by {@link ZipOutputStream}
     * without zip64 records: a local header and a central directory header per entry, plus the end record. Names
     * are stored as UTF-8.
     */
    static long zipSize(Stream<Entry<String, Long>> paths) {
        return paths.mapToLong(e -> 30 + 46 + (2L * e.getKey().getBytes(StandardCharsets.UTF_8).length) + e.getValue()).sum() + 22;
    }

    /**
     * The name in the zip for each of the given files or folders: the file name, with a number added where another one
     * already has it (e.g. "01 - Intro (2).mp3"), as a zip can't hold two entries of the same name. Case is ignored,
     * since the files are often unpacked where it makes no difference.
     */
    static Map<Path, String> uniqueNames(Collection<Path> paths) {
        Map<Path, String> result = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        for (Path path : paths) {
            if (result.containsKey(path)) {
                continue;
            }
            String name = path.getFileName().toString();
            String extension = FilenameUtils.getExtension(name);
            String suffix = extension.isEmpty() ? "" : "." + extension;
            String candidate = name;
            for (int i = 2; !used.add(candidate.toLowerCase(Locale.ROOT)); i++) {
                candidate = Strings.CS.removeEnd(name, suffix) + " (" + i + ")" + suffix;
            }
            result.put(path, candidate);
        }
        return result;
    }

    /**
     * Whether {@link #zipSize(Stream)} is exact: ZipOutputStream adds zip64 records once the archive reaches 4 GiB
     * or 65535 entries.
     */
    static boolean isZipSizeExact(long zipSize, int entryCount) {
        return zipSize < 0xFFFFFFFFL && entryCount < 0xFFFF;
    }

    private ResponseDTO prepareResponse(List<MediaFile> files, List<Integer> indices, Predicate<MediaFile> accessible,
            Supplier<TransferStatus> statusSupplier, Consumer<TransferStatus> statusCloser, Collection<Pair<Path, MusicFolder>> additionalFiles)
            throws IOException {
        if (indices == null) {
            indices = IntStream.range(0, files.size()).boxed().toList();
        } else if (indices.stream().anyMatch(i -> i != null && (i < 0 || i >= files.size()))) {
            throw new IllegalArgumentException("Index out of range for " + files.size() + " files");
        }
        List<MediaFile> selected = indices.stream()
                .filter(Objects::nonNull)
                .map(files::get)
                .filter(accessible)
                .toList();

        if (selected.isEmpty()) {
            // nothing, just return empty
            return new ResponseDTO(null, "emptyfile.download", 0, -1);
        }

        if (selected.size() == 1 && (additionalFiles == null || additionalFiles.isEmpty())) {
            // single file
            MediaFile file = selected.get(0);
            Path path = file.getFullPath();
            long changed = file.getChanged() == null ? -1 : file.getChanged().toEpochMilli();
            return new ResponseDTO(
                    new MonitoredResource(
                            new FileSystemResource(path),
                            settingsService.getDownloadBitrateLimiter(),
                            statusSupplier,
                            statusCloser,
                        (input, status) -> {}),
                    path.getFileName().toString(),
                    file.getFileSize(),
                    changed);
        } else {
            // get a list of all paths under the tree, plus their zip names and sizes
            Map<Path, String> rootNames = uniqueNames(Stream
                    .concat(
                            selected.stream()
                                .map(x -> Pair.of(x.getRelativePath(), x.getFolder())),
                            additionalFiles.stream().filter(Objects::nonNull))
                    .map(pf -> pf.getRight().getPath().resolve(pf.getLeft()))
                    .toList());
            Collection<Pair<Path, Pair<String, Long>>> pathsToZip = rootNames.entrySet().stream()
                    .flatMap(root -> {
                        Path p = root.getKey();
                        try (Stream<Path> paths = Files.walk(p)) {
                            return paths
                                    .filter(f -> !f.getFileName().toString().startsWith("."))
                                    .map(f -> {
                                        String zipName = f.equals(p) ? root.getValue()
                                                : root.getValue() + '/' + p.relativize(f).toString().replace('\\', '/');
                                        long size = 0L;
                                        if (Files.isRegularFile(f)) {
                                            size = FileUtil.size(f);
                                        } else {
                                            zipName = zipName + '/';
                                        }
                                        return Pair.of(f, Pair.of(zipName, size));
                                    })
                                    // need to create a new stream, because try-with-resources will close the paths stream before it exits
                                    .toList().stream();
                        } catch (Exception e) {
                            LOG.warn("Error retrieving file to zip", e);
                            return Stream.empty();
                        }
                    }).filter(Objects::nonNull)
                    // need to preserve order because zip file creation needs to create folders first then files
                    .collect(Collectors.toCollection(LinkedHashSet::new));

            // zip to out
            BiConsumer<InputStream, TransferStatus> poutInit = (input, status) -> {
                PipedInputStream pin = (PipedInputStream) input;
                // connect before the feeder thread starts, so the reader never sees an unconnected pipe
                PipedOutputStream pipeOut = PipeStreams.connectedOutput(pin);

                // start a new thread to feed data in
                new Thread(() -> {
                    try (PipedOutputStream pout = pipeOut;
                            ZipOutputStream zout = new ZipOutputStream(pout)) {
                        zout.setMethod(ZipOutputStream.STORED); // No compression.
                        pathsToZip.stream().forEach(LambdaUtils.uncheckConsumer(f -> {
                            status.setExternalFile(f.getLeft());
                            ZipEntry zipEntry = new ZipEntry(f.getRight().getKey());
                            zipEntry.setSize(f.getRight().getValue());
                            zipEntry.setCompressedSize(f.getRight().getValue());

                            if (f.getRight().getKey().endsWith("/") && f.getRight().getValue() == 0L) {
                                // directory
                                zipEntry.setCrc(0);
                                zout.putNextEntry(zipEntry);
                            } else {
                                zipEntry.setCrc(computeCrc(f.getLeft()));
                                zout.putNextEntry(zipEntry);
                                Files.copy(f.getLeft(), zout);
                            }

                            zout.closeEntry();
                        }));
                    } catch (Exception e1) {
                        // mostly a client that cancelled the download
                        LOG.debug("Error with output to zip", e1);
                    }
                }, "DownloadControllerDatafeed").start();
            };

            long size = zipSize(pathsToZip.stream().map(e -> e.getRight()));
            // a wrong Content-Length truncates the zip, so send it chunked when the size can't be predicted
            long contentLength = isZipSizeExact(size, pathsToZip.size()) ? size : -1;

            PipedInputStream pin = new PipedInputStream(null, 16 * 1024); // 16 Kb buffer

            return new ResponseDTO(
                    new MonitoredResource(
                            new KnownLengthInputStreamResource(pin, contentLength),
                            settingsService.getDownloadBitrateLimiter(),
                            statusSupplier,
                            statusCloser,
                            poutInit),
                    null, size, -1);
        }
    }

    public static class ResponseDTO {
        private final Resource resource;
        private final String proposedName;
        // used as an ETag to see if a resource has changed
        private final long size;
        // used for Last-Modified
        private final long changed;

        public ResponseDTO(Resource resource, String proposedName, long size, long changed) {
            this.resource = resource;
            this.proposedName = proposedName;
            this.size = size;
            this.changed = changed;
        }

        public Resource getResource() {
            return resource;
        }

        public String getProposedName() {
            return proposedName;
        }

        public long getSize() {
            return size;
        }

        public long getChanged() {
            return changed;
        }

    }

}
