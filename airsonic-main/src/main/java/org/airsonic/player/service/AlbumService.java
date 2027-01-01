package org.airsonic.player.service;

import org.airsonic.player.domain.Album;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.entity.StarredAlbum;
import org.airsonic.player.repository.AlbumRepository;
import org.airsonic.player.repository.GenreSpecifications;
import org.airsonic.player.repository.OffsetBasedPageRequest;
import org.airsonic.player.repository.StarredAlbumRepository;
import org.apache.commons.collections4.ListUtils;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Order;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class AlbumService {

    private final AlbumRepository albumRepository;
    private final StarredAlbumRepository starredAlbumRepository;
    private final SettingsService settingsService;

    public AlbumService(AlbumRepository albumRepository, StarredAlbumRepository starredAlbumRepository, SettingsService settingsService) {
        this.albumRepository = albumRepository;
        this.starredAlbumRepository = starredAlbumRepository;
        this.settingsService = settingsService;
    }

    /**
     * Get album by id
     *
     * @param albumId album id to get
     * @return album or null if not found
     */
    public Album getAlbum(int albumId) {
        return albumRepository.findById(albumId).orElse(null);
    }

    /**
     * Get album by artist and name
     *
     * @param artist artist name to get album for
     * @param name  album name to get album for
     * @return album or null if not found
     */
    public Optional<Album> getAlbumByArtistAndName(String artist, String name) {
        if (!StringUtils.hasLength(artist) || !StringUtils.hasLength(name)) {
            return Optional.ofNullable(null);
        }
        return albumRepository.findByArtistAndName(artist, name);
    }

    /**
     * Get album by artist and name
     *
     * @param mediaFile media file to get album for
     * @return album or null if not found
     */
    public Album getAlbumByMediaFile(MediaFile mediaFile) {
        if (mediaFile == null || mediaFile.getAlbumArtist() == null || mediaFile.getAlbumName() == null) {
            return null;
        }
        return albumRepository.findByArtistAndName(mediaFile.getAlbumArtist(), mediaFile.getAlbumName()).orElse(null);
    }

    /**
     * Returns the album ids of the given media files, keyed by media file id, as {@link #getAlbumByMediaFile} finds
     * them, in one query per 500 distinct albums. Media files without a matching album are left out.
     */
    @Transactional(readOnly = true)
    public Map<Integer, Integer> getAlbumIdsByMediaFile(Collection<MediaFile> mediaFiles) {
        Map<List<String>, List<Integer>> mediaFileIdsByAlbum = new LinkedHashMap<>();
        for (MediaFile mediaFile : mediaFiles) {
            if (mediaFile != null && mediaFile.getAlbumArtist() != null && mediaFile.getAlbumName() != null) {
                mediaFileIdsByAlbum.computeIfAbsent(List.of(mediaFile.getAlbumArtist(), mediaFile.getAlbumName()),
                        k -> new ArrayList<>()).add(mediaFile.getId());
            }
        }
        Map<Integer, Integer> result = new HashMap<>();
        for (List<List<String>> chunk : ListUtils.partition(new ArrayList<>(mediaFileIdsByAlbum.keySet()), 500)) {
            Set<String> artists = new HashSet<>();
            Set<String> names = new HashSet<>();
            chunk.forEach(key -> {
                artists.add(key.get(0));
                names.add(key.get(1));
            });
            for (Object[] row : albumRepository.findIdArtistAndNameByArtistInAndNameIn(artists, names)) {
                List<Integer> mediaFileIds = mediaFileIdsByAlbum.get(List.of((String) row[1], (String) row[2]));
                if (mediaFileIds != null) {
                    mediaFileIds.forEach(id -> result.put(id, (Integer) row[0]));
                }
            }
        }
        return result;
    }

    /**
     * Get albums sorted by id
     *
     * @param musicFolders music folders to search in
     * @param count       count
     * @param offset     offset
     * @return albums or empty list if not found
     */
    public List<Album> getAlbums(List<MusicFolder> musicFolders, int count, int offset) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        return albumRepository.findByFolderInAndPresentTrue(musicFolders,
                new OffsetBasedPageRequest(offset, count, Sort.by("id")));
    }


    /**
     * Get album by artist name in music folders
     *
     * @param artist       artist name to get album for
     * @param musicFolders music folders to search in
     * @return albums or empty list if not found
     */
    public List<Album> getAlbumsByArtist(String artist, List<MusicFolder> musicFolders) {
        if (artist == null || CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        return albumRepository.findByArtistAndFolderInAndPresentTrue(artist, musicFolders);
    }

    /**
     * Returns albums in alphabetical order.
     *
     * @param byArtist     Whether to sort by artist name
     * @param musicFolders Only return albums from these folders.
     * @param ignoreCase   Use case insensitive sorting
     * @return Albums in alphabetical order.
     */
    public List<Album> getAlphabeticalAlbums(boolean byArtist, boolean ignoreCase, List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }

        Sort sortByArtist = ignoreCase ? Sort.by(Order.asc("artist").ignoreCase()) : Sort.by(Order.asc("artist"));
        Sort sortByAlbum = ignoreCase ? Sort.by(Order.asc("name").ignoreCase()) : Sort.by(Order.asc("name"));
        Sort sortById = Sort.by(Order.asc("id"));
        Sort sort = byArtist ? sortByArtist.and(sortByAlbum) : sortByAlbum;

        return albumRepository.findByFolderInAndPresentTrue(musicFolders,
                sort.and(sortById));
    }

    /**
     * Returns albums in alphabetical order.
     *
     * @param offset       Number of albums to skip.
     * @param count        Maximum number of albums to return.
     * @param byArtist     Whether to sort by artist name
     * @param musicFolders Only return albums from these folders.
     * @param ignoreCase   Use case insensitive sorting
     * @return Albums in alphabetical order.
     */
    public List<Album> getAlphabeticalAlbums(int offset, int size, boolean byArtist, boolean ignoreCase,
            List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }

        Sort sortByArtist = ignoreCase ? Sort.by(Order.asc("artist").ignoreCase()) : Sort.by(Order.asc("artist"));
        Sort sortByAlbum = ignoreCase ? Sort.by(Order.asc("name").ignoreCase()) : Sort.by(Order.asc("name"));
        Sort sortById = Sort.by(Order.asc("id"));
        Sort sort = byArtist ? sortByArtist.and(sortByAlbum) : sortByAlbum;

        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, size, sort.and(sortById));
        return albumRepository.findByFolderInAndPresentTrue(musicFolders, pageRequest);
    }

    /**
     * Returns the most frequently played albums.
     *
     * @param offset       Number of albums to skip.
     * @param count        Maximum number of albums to return.
     * @param musicFolders Only return albums from these folders.
     * @return The most frequently played albums.
     */
    public List<Album> getMostFrequentlyPlayedAlbums(int offset, int size, List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, size,
                Sort.by(Order.desc("playCount"), Order.asc("id")));
        return albumRepository.findByFolderInAndPlayCountGreaterThanAndPresentTrue(
                musicFolders, new AtomicInteger(0), pageRequest);
    }

    /**
     * Returns the most recently played albums.
     *
     * @param offset       Number of albums to skip.
     * @param count        Maximum number of albums to return.
     * @param musicFolders Only return albums from these folders.
     * @return The most recently played albums.
     */
    public List<Album> getMostResentlyPlayedAlbums(int offset, int size, List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, size,
                Sort.by(Order.desc("lastPlayed"), Order.asc("id")));
        return albumRepository.findByFolderInAndLastPlayedNotNullAndPresentTrue(
                musicFolders, pageRequest);
    }

    /**
     * Returns the most recently added albums.
     *
     * @param offset       Number of albums to skip.
     * @param count        Maximum number of albums to return.
     * @param musicFolders Only return albums from these folders.
     * @return The most recently added albums.
     */
    public List<Album> getRecentlyAddedAlbums(int offset, int size, List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, size,
                Sort.by(Order.desc("created"), Order.desc("id")));
        return albumRepository.findByFolderInAndPresentTrue(musicFolders, pageRequest);
    }

    /**
     * Returns albums in a genre.
     *
     * @param offset       Number of albums to skip.
     * @param count        Maximum number of albums to return.
     * @param genre        The genre name.
     * @param musicFolders Only return albums from these folders.
     * @return Albums in the genre, including albums whose genre tag holds several genres.
     */
    public List<Album> getAlbumsByGenre(int offset, int count, String genre, List<MusicFolder> musicFolders) {
        if (genre == null || CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, count, Sort.by(Order.asc("id")));
        String separators = settingsService.getGenreSeparators();
        Specification<Album> spec = (root, query, cb) -> cb.and(
                root.get("folder").in(musicFolders),
                cb.isTrue(root.get("present")),
                GenreSpecifications.matches(cb, root.get("genre"), genre, separators));
        return albumRepository.findAll(spec, pageRequest);
    }

    /**
     * Returns albums in a year range.
     *
     * @param offset       Number of albums to skip.
     * @param count        Maximum number of albums to return.
     * @param startYear    The start year. If it is after the end year, the latest albums come first.
     * @param endYear      The end year.
     * @param musicFolders Only return albums from these folders.
     * @return Albums in the year range.
     */
    public List<Album> getAlbumsByYear(int offset, int count, int startYear, int endYear,
            List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        Sort sort = (startYear <= endYear) ? Sort.by(Order.asc("year"), Order.asc("id"))
                : Sort.by(Order.desc("year"), Order.asc("id"));
        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, count, sort);

        return albumRepository.findByFolderInAndYearBetweenAndPresentTrue(musicFolders,
                Math.min(startYear, endYear), Math.max(startYear, endYear), pageRequest);
    }

    /**
     * Star or unstar album for user
     *
     * @param albumId  album id to star
     * @param username username to star album for
     * @param star     true to star, false to unstar
     * @return true if success, false if otherwise
     */
    @Transactional
    public boolean starOrUnstar(int albumId, String username, boolean star) {
        if (!StringUtils.hasLength(username)) {
            return false;
        }
        return albumRepository.findById(albumId).map(album -> {
            if (star) {
                starredAlbumRepository.findByAlbumAndUsername(album, username).ifPresentOrElse(starredAlbum -> {
                    // already starred
                }, () -> {
                    // not starred yet
                        starredAlbumRepository.save(new StarredAlbum(album, username, Instant.now()));
                    });
            } else {
                starredAlbumRepository.deleteByAlbumAndUsername(album, username);
            }
            return true;
        }).orElse(false);
    }

    /**
     * Get the starred dates of those of the given albums that the user has starred, in one query per 500 albums.
     *
     * @param albumIds album ids to check
     * @param username username to check. If null or empty, return empty map
     * @return starred date by album id
     */
    @Transactional(readOnly = true)
    public Map<Integer, Instant> getAlbumStarredDates(Collection<Integer> albumIds, String username) {
        if (!StringUtils.hasLength(username) || albumIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Integer, Instant> result = new HashMap<>();
        for (List<Integer> chunk : ListUtils.partition(new ArrayList<>(albumIds), 500)) {
            for (Object[] row : starredAlbumRepository.findAlbumIdAndCreatedByUsernameAndAlbumIdIn(username, chunk)) {
                result.put((Integer) row[0], (Instant) row[1]);
            }
        }
        return result;
    }

    /**
     * Get date of album star
     *
     * @param albumId  album id to get star date for
     * @param username username to get star date for
     * @return date of album star or null if not starred
     */
    @Transactional
    public Instant getAlbumStarredDate(Integer albumId, String username) {
        if (albumId == null || !StringUtils.hasLength(username)) {
            return null;
        }
        return starredAlbumRepository.findByAlbumIdAndUsername(albumId, username)
                .map(StarredAlbum::getCreated)
                .orElse(null);
    }

    /**
     * Get starred albums for user
     *
     * @param username     username to get starred albums for
     * @param musicFolders music folders to search in
     * @return list of starred albums
     */
    @Transactional
    public List<Album> getStarredAlbums(String username, List<MusicFolder> musicFolders) {
        if (!StringUtils.hasLength(username) || CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        return starredAlbumRepository
                .findByUsernameAndAlbumFolderInAndAlbumPresentTrue(username, musicFolders,
                        Sort.by(Order.desc("created"), Order.asc("albumId")))
                .stream().map(StarredAlbum::getAlbum).toList();
    }

    /**
     * Get starred albums for user
     *
     * @param offset       offset
     * @param size         size
     * @param username     username to get starred albums for
     * @param musicFolders music folders to search in
     * @return list of starred albums
     */
    @Transactional
    public List<Album> getStarredAlbums(int offset, int size, String username, List<MusicFolder> musicFolders) {
        if (!StringUtils.hasLength(username) || CollectionUtils.isEmpty(musicFolders)) {
            return Collections.emptyList();
        }
        OffsetBasedPageRequest pageRequest = new OffsetBasedPageRequest(offset, size,
                Sort.by(Order.desc("created"), Order.asc("albumId")));
        return starredAlbumRepository
                .findByUsernameAndAlbumFolderInAndAlbumPresentTrue(username, musicFolders,
                        pageRequest)
                .stream().map(StarredAlbum::getAlbum).toList();
    }

    /**
     * delete all albums that are not present
     */
    @Transactional
    public void expunge() {
        albumRepository.deleteAllByPresentFalse();
    }

    /**
     * Get ids of albums that are not present
     *
     * @return list of album ids
     */
    public List<Integer> getExpungeIds() {
        return albumRepository.findByPresentFalse().stream().map(Album::getId).toList();
    }

    /**
     * Get count of albums in music folders
     *
     * @param musicFolders music folders to search in
     * @return count of albums
     */
    public int getAlbumCount(List<MusicFolder> musicFolders) {
        if (CollectionUtils.isEmpty(musicFolders)) {
            return 0;
        }
        return albumRepository.countByFolderInAndPresentTrue(musicFolders);
    }

    /**
     * mark all albums as non present that were last scanned before lastScanned
     *
     * @param lastScanned last scanned date
     */
    @Transactional
    public void markNonPresent(Instant lastScanned) {
        if (albumRepository.existsByLastScannedBeforeAndPresentTrue(lastScanned)) {
            albumRepository.markNonPresent(lastScanned);
        }
    }

    /**
     * Save album to database
     *
     * @param album album to save
     */
    @Transactional
    public Album save(Album album) {
        albumRepository.save(album);
        return album;
    }

}
