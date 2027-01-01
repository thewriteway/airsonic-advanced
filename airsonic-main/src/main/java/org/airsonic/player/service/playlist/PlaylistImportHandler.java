package org.airsonic.player.service.playlist;

import chameleon.playlist.SpecificPlaylist;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MediaFile.MediaType;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.SettingsService;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.tuple.Pair;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;

import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

public abstract class PlaylistImportHandler implements Ordered {
    @Autowired
    MediaFileService mediaFileService;

    @Autowired
    SettingsService settingsService;

    abstract public boolean canHandle(Class<? extends SpecificPlaylist> playlistClass);

    abstract public Pair<List<MediaFile>, List<String>> handle(SpecificPlaylist inputSpecificPlaylist, Path location);

    /**
     * Finds the media files a playlist entry refers to.
     *
     * @param pathInPlaylist the entry: an absolute or relative path, or a file: URI
     * @param location       the playlist file, or null if it is not known (an uploaded playlist)
     */
    List<MediaFile> getMediaFiles(String pathInPlaylist, Path location) {
        if (StringUtils.isNotBlank(pathInPlaylist)) {
            Path path = toPath(pathInPlaylist);
            if (path.isAbsolute()) {
                // there's only one path to look up
                MediaFile m = mediaFileService.getMediaFile(path);
                if (m != null) {
                    return singletonList(m);
                }
            } else {
                // a relative path is meant to be relative to the playlist itself
                if (location != null) {
                    MediaFile m = mediaFileService.getMediaFile(location.toAbsolutePath().resolveSibling(path).normalize());
                    if (m != null && m.isPresent()) {
                        return singletonList(m);
                    }
                }

                // need to resolve the root; several of the places below may lead to the same file
                Set<MediaFile> possibles = new LinkedHashSet<>();

                // look relative to playlist folder first
                Path playlistFolder = Optional.ofNullable(settingsService.getPlaylistFolder()).map(Paths::get).orElse(null);
                if (playlistFolder != null) {
                    Path resolvedFile = playlistFolder.resolve(path).normalize();
                    MediaFile mediaFile = mediaFileService.getMediaFile(resolvedFile);
                    if (mediaFile != null) {
                        possibles.add(mediaFile);
                    }
                }

                // look relative to all music folders; the tracks of a cue sheet or audio book share the path of their file
                possibles.addAll(mediaFileService.getMediaFilesByRelativePath(path).stream()
                        .filter(m -> !m.isIndexedTrack())
                        .filter(m -> !EnumSet.of(MediaType.DIRECTORY, MediaType.ALBUM).contains(m.getMediaType()))
                        .toList());

                // look relative to home
                Path resolvedFile = Paths.get(".").toAbsolutePath().resolve(path).normalize();
                MediaFile mediaFile = mediaFileService.getMediaFile(resolvedFile);
                if (mediaFile != null) {
                    possibles.add(mediaFile);
                }

                return new ArrayList<>(possibles);
            }
        }

        return emptyList();
    }

    /**
     * Playlist entries may be plain paths or file: URIs (e.g. exported by other players).
     * Paths.get() cannot parse file: URIs — on Windows the "C:" colon is even an invalid
     * path character — so convert them explicitly.
     */
    private static Path toPath(String pathInPlaylist) {
        if (Strings.CI.startsWith(pathInPlaylist, "file:")) {
            try {
                return Paths.get(URI.create(pathInPlaylist.replace(" ", "%20")));
            } catch (Exception e) {
                // not a well-formed URI (e.g. "file://C:\dir\song.mp3"); strip the scheme instead
                return Paths.get(pathInPlaylist.replaceFirst("(?i)^file://", ""));
            }
        }
        return Paths.get(pathInPlaylist);
    }
}
