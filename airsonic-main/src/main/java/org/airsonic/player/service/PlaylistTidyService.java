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
package org.airsonic.player.service;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.repository.MediaFileRepository;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Finds songs that are in a playlist more than once and songs whose file is missing, and fixes those the user chooses:
 * they are removed, or replaced with another copy of the same song in the library.
 */
@Service
public class PlaylistTidyService {

    /** The most problems reported at once. The others show up after these are fixed. */
    static final int MAX_ISSUES = 200;

    /** Copies of a song may differ this much in length; a live version or remix usually differs more. */
    private static final double MAX_DURATION_DIFFERENCE = 5;

    private static final int QUERY_CHUNK_SIZE = 200;

    private final PlaylistService playlistService;
    private final MediaFileService mediaFileService;
    private final MediaFolderService mediaFolderService;
    private final SecurityService securityService;
    private final MediaFileRepository mediaFileRepository;

    public PlaylistTidyService(PlaylistService playlistService, MediaFileService mediaFileService,
            MediaFolderService mediaFolderService, SecurityService securityService, MediaFileRepository mediaFileRepository) {
        this.playlistService = playlistService;
        this.mediaFileService = mediaFileService;
        this.mediaFolderService = mediaFolderService;
        this.securityService = securityService;
        this.mediaFileRepository = mediaFileRepository;
    }

    public enum Problem {
        /** The very same file is in the playlist before. */
        REPEATED,
        /** Another file with the same artist, title and length is in the playlist before. */
        DUPLICATE,
        /** The file is missing. */
        MISSING
    }

    public record Song(int id, String title, String artist, String album, String format, Integer bitRate) {

        static Song of(MediaFile file) {
            return new Song(file.getId(), file.getName(), file.getArtist(), file.getAlbumName(), file.getFormat(), file.getBitRate());
        }
    }

    /**
     * @param index       the position of the song in the playlist
     * @param sameAs      the position of the same song in the playlist, or null if there is none
     * @param replacement another copy of a missing song, or null if there is none or the playlist has it already
     */
    public record Issue(int index, Problem problem, Song song, Integer sameAs, Song replacement) {
    }

    /**
     * @param total the number of problems, which may be more than are listed
     */
    public record Report(int id, int total, List<Issue> issues) {
    }

    /**
     * @param index         the position of the song in the playlist
     * @param songId        the song expected there
     * @param replacementId the song to put there, or null to remove it
     */
    public record Fix(int index, int songId, Integer replacementId) {
    }

    /** A song of the playlist that is there to stay. */
    private record Kept(int index, MediaFile file) {
    }

    /**
     * Lists the problems of a playlist without changing it. Replacements are looked for in the user's music folders.
     */
    public Report check(int playlistId, String username) {
        List<MediaFile> files = playlistService.getFilesInPlaylist(playlistId, true);
        Map<Integer, Issue> issues = new TreeMap<>();
        Map<Integer, Integer> firstIndexes = new HashMap<>();
        Map<String, List<Kept>> kept = new HashMap<>();
        List<Kept> missing = new ArrayList<>();

        for (int i = 0; i < files.size(); i++) {
            MediaFile file = files.get(i);
            Integer first = firstIndexes.putIfAbsent(file.getId(), i);
            if (first != null) {
                issues.put(i, new Issue(i, Problem.REPEATED, Song.of(file), first, null));
            } else if (!file.isPresent()) {
                missing.add(new Kept(i, file));
            } else {
                Optional<Kept> same = findSame(kept, file);
                if (same.isPresent()) {
                    issues.put(i, new Issue(i, Problem.DUPLICATE, Song.of(file), same.get().index(), null));
                } else {
                    keep(kept, file, i);
                }
            }
        }

        // only now, as a missing song may also be further down in the playlist
        checkMissing(missing, kept, username).forEach(issue -> issues.put(issue.index(), issue));
        return new Report(playlistId, issues.size(), issues.values().stream().limit(MAX_ISSUES).toList());
    }

    /**
     * The problems of the missing songs.
     *
     * @param kept the other songs of the playlist, to which the replacements are added
     */
    private List<Issue> checkMissing(List<Kept> missing, Map<String, List<Kept>> kept, String username) {
        List<Issue> issues = new ArrayList<>();
        List<Kept> toReplace = new ArrayList<>();
        for (Kept song : missing) {
            Optional<Kept> same = findSame(kept, song.file());
            if (same.isPresent()) {
                issues.add(new Issue(song.index(), Problem.MISSING, Song.of(song.file()), same.get().index(), null));
            } else {
                toReplace.add(song);
            }
        }
        Map<String, List<MediaFile>> copies = findCopies(toReplace, username);
        for (Kept song : toReplace) {
            // a replacement chosen for a song before counts as well
            Optional<Kept> same = findSame(kept, song.file());
            Optional<MediaFile> replacement = same.isPresent() ? Optional.empty() : bestCopy(copies, song.file());
            replacement.ifPresent(file -> keep(kept, file, song.index()));
            issues.add(new Issue(song.index(), Problem.MISSING, Song.of(song.file()),
                    same.map(Kept::index).orElse(null), replacement.map(Song::of).orElse(null)));
        }
        return issues;
    }

    /**
     * Removes and replaces songs. Either all fixes are applied or, if the playlist changed since it was checked or a
     * replacement is not available to the user, none.
     *
     * @return whether the fixes were applied
     */
    public boolean apply(int playlistId, List<Fix> fixes, String username) {
        List<MediaFile> files = new ArrayList<>(playlistService.getFilesInPlaylist(playlistId, true));
        Set<Integer> fixed = new HashSet<>();
        for (Fix fix : fixes) {
            int index = fix.index();
            if (index < 0 || index >= files.size() || !fixed.add(index) || files.get(index).getId() != fix.songId()) {
                return false;
            }
            MediaFile replacement = null;
            if (fix.replacementId() != null) {
                replacement = mediaFileService.getMediaFile(fix.replacementId());
                if (replacement == null || !replacement.isPresent() || replacement.isDirectory()
                        || !securityService.isFolderAccessAllowed(replacement, username)) {
                    return false;
                }
            }
            files.set(index, replacement);
        }
        files.removeIf(Objects::isNull);
        playlistService.setFilesInPlaylist(playlistId, files);
        return true;
    }

    private static void keep(Map<String, List<Kept>> kept, MediaFile file, int index) {
        String key = key(file);
        if (key != null) {
            kept.computeIfAbsent(key, k -> new ArrayList<>()).add(new Kept(index, file));
        }
    }

    private static Optional<Kept> findSame(Map<String, List<Kept>> kept, MediaFile file) {
        String key = key(file);
        return key == null ? Optional.empty() : kept.getOrDefault(key, List.of()).stream().filter(k -> isSameLength(k.file(), file)).findFirst();
    }

    /** The copies of the songs that the user may play, by key. */
    private Map<String, List<MediaFile>> findCopies(List<Kept> songs, String username) {
        Map<String, List<MediaFile>> copies = new HashMap<>();
        List<MediaFile> files = songs.stream().map(Kept::file).filter(file -> key(file) != null).toList();
        if (files.isEmpty()) {
            return copies;
        }
        Set<Integer> folderIds = mediaFolderService.getMusicFoldersForUser(username).stream().map(MusicFolder::getId).collect(Collectors.toSet());
        for (List<MediaFile> chunk : ListUtils.partition(files, QUERY_CHUNK_SIZE)) {
            Set<String> artists = new HashSet<>(chunk.stream().map(MediaFile::getArtist).toList());
            Set<String> titles = new HashSet<>(chunk.stream().map(MediaFile::getTitle).toList());
            for (MediaFile copy : mediaFileRepository.findByArtistInAndTitleIn(artists, titles)) {
                // a file with an index path is a whole album or a track cut out of one
                if (copy.isPresent() && copy.isAudio() && !copy.hasIndex() && folderIds.contains(copy.getFolder().getId())) {
                    copies.computeIfAbsent(key(copy), k -> new ArrayList<>()).add(copy);
                }
            }
        }
        return copies;
    }

    /** The copy to replace the song with: preferably of the same album, then the closest in length, then the best quality. */
    private static Optional<MediaFile> bestCopy(Map<String, List<MediaFile>> copies, MediaFile song) {
        String key = key(song);
        if (key == null) {
            return Optional.empty();
        }
        return copies.getOrDefault(key, List.of()).stream()
                .filter(copy -> copy.getMediaType() == song.getMediaType() && isSameLength(copy, song))
                .min(Comparator.comparing((MediaFile copy) -> !Strings.CI.equals(copy.getAlbumName(), song.getAlbumName()))
                        .thenComparing(copy -> durationDifference(copy, song))
                        .thenComparing(copy -> copy.getBitRate() == null ? 0 : -copy.getBitRate())
                        .thenComparing(MediaFile::getId));
    }

    /** Identifies a song by artist and title; null if one of them is unknown. */
    private static String key(MediaFile file) {
        if (StringUtils.isBlank(file.getArtist()) || StringUtils.isBlank(file.getTitle())) {
            return null;
        }
        return (file.getArtist().trim() + '\n' + file.getTitle().trim()).toLowerCase(Locale.ROOT);
    }

    /** Whether the songs are about as long. An unknown length does not rule it out, as the user decides. */
    private static boolean isSameLength(MediaFile a, MediaFile b) {
        return durationDifference(a, b) <= MAX_DURATION_DIFFERENCE;
    }

    private static double durationDifference(MediaFile a, MediaFile b) {
        return a.getDuration() == null || b.getDuration() == null ? MAX_DURATION_DIFFERENCE : Math.abs(a.getDuration() - b.getDuration());
    }
}
