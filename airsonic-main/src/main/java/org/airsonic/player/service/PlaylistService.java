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
package org.airsonic.player.service;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.PlayQueue;
import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.PlaylistMediaFile;
import org.airsonic.player.domain.User;
import org.airsonic.player.repository.PlaylistMediaFileRepository;
import org.airsonic.player.repository.PlaylistRepository;
import org.airsonic.player.repository.UserRepository;
import org.airsonic.player.service.cache.PlaylistCache;
import org.airsonic.player.service.websocket.AsyncWebSocketClient;
import org.airsonic.player.util.LambdaUtils;
import org.airsonic.player.util.StringUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import jakarta.annotation.Nonnull;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Provides services for loading and saving playlists to and from persistent storage.
 *
 * @author Sindre Mehus
 * @see PlayQueue
 */
@Service
public class PlaylistService {

    private static final Logger LOG = LoggerFactory.getLogger(PlaylistService.class);

    private final UserRepository userRepository;
    private final PlaylistRepository playlistRepository;
    private final AsyncWebSocketClient asyncWebSocketClient;
    private final PlaylistCache playlistCache;
    private final PlaylistMediaFileRepository playlistMediaFileRepository;
    private final MediaFileService mediaFileService;
    private final MediaFolderService mediaFolderService;
    private final PlayerService playerService;

    public PlaylistService(
        UserRepository userRepository,
        PlaylistRepository playlistRepository,
        AsyncWebSocketClient asyncWebSocketClient,
        PlaylistCache playlistCache,
        PlaylistMediaFileRepository playlistMediaFileRepository,
        PlayerService playerService,
        MediaFolderService mediaFolderService,
        MediaFileService mediaFileService
    ) {
        this.userRepository = userRepository;
        this.playlistRepository = playlistRepository;
        this.asyncWebSocketClient = asyncWebSocketClient;
        this.playlistCache = playlistCache;
        this.playlistMediaFileRepository = playlistMediaFileRepository;
        this.playerService = playerService;
        this.mediaFolderService = mediaFolderService;
        this.mediaFileService = mediaFileService;
    }


    /**
     * Returns all playlists.
     *
     * @return All playlists.
     */
    public List<Playlist> getAllPlaylists() {
        Sort sort = Sort.by("name").ascending();
        return playlistRepository.findAll(sort);
    }


    /**
     * Returns all playlists that the given user is allowed to read.
     *
     * @param username The user. If {@code null}, no playlists are returned.
     * @return All playlists that the given user is allowed to read.
     */
    public List<Playlist> getReadablePlaylistsForUser(String username) {

        if (username == null) {
            return Collections.emptyList();
        }

        List<Playlist> result1 = playlistRepository.findByUsername(username);
        List<Playlist> result2 = playlistRepository.findBySharedTrue();
        List<Playlist> result3 = playlistRepository.findByUsernameNotAndSharedUsersUsername(username, username);

        // Remove duplicates.
        return Stream.of(result1, result2, result3)
                .flatMap(r -> r.stream())
                .filter(LambdaUtils.distinctByKey(p -> p.getId()))
                .sorted(Comparator.comparing(Playlist::getName))
                .toList();
    }

    /**
     * Returns all playlists that the given user is allowed to write.
     *
     * @param username The user. If {@code null}, no playlists are returned.
     * @return
     */
    public List<Playlist> getWritablePlaylistsForUser(String username) {
        return userRepository.findByUsername(username).map(user -> {
            if (user.isAdminRole()) {
                return getReadablePlaylistsForUser(username);
            } else {
                return playlistRepository.findByUsernameOrderByNameAsc(username);
            }
        }).orElseGet(() -> {
            LOG.warn("User {} not found", username);
            return new ArrayList<>();
        });

    }

    public Playlist getPlaylist(Integer id) {
        Playlist playlist = playlistCache.getPlaylistById(id);
        if (playlist == null) {
            playlist = playlistRepository.findById(id).orElse(null);
            playlistCache.putPlaylistById(id, playlist);
        }
        return playlist;
    }

    @Transactional
    public List<String> getPlaylistUsers(Integer playlistId) {

        List<String> result = playlistCache.getUsersForPlaylist(playlistId);

        if (CollectionUtils.isEmpty(result)) {
            List<User> users = playlistRepository.findById(playlistId).map(Playlist::getSharedUsers).orElse(Collections.emptyList());
            result = users.stream().map(User::getUsername).filter(Objects::nonNull).toList();
            playlistCache.putUsersForPlaylist(playlistId, result);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<MediaFile> getFilesInPlaylist(int id) {
        return getFilesInPlaylist(id, false);
    }


    @Transactional(readOnly = true)
    public List<MediaFile> getFilesInPlaylist(int id, boolean includeNotPresent) {
        return playlistMediaFileRepository.findMediaFilesByPlaylistId(id).stream()
                .filter(Objects::nonNull)
                .filter(x -> x.isPresent() || includeNotPresent)
                .collect(Collectors.toList());
    }

    /**
     * The positions of the files that match, in order. Clients that are shown only a part of a playlist (songs that
     * are missing or in folders the user may not access are left out) count positions in that part; the entry at a
     * position n they send is at the n-th returned position of the whole playlist.
     */
    public static List<Integer> positionsOf(List<MediaFile> files, Predicate<MediaFile> visible) {
        return IntStream.range(0, files.size()).filter(i -> visible.test(files.get(i))).boxed().toList();
    }

    @Transactional
    public Playlist setFilesInPlaylist(int id, List<MediaFile> files) {
        playlistCache.removePlaylistById(id);
        return playlistRepository.findById(id).map(p -> {
            Playlist playlist = setFilesInPlaylist(p, files);
            playlistRepository.saveAndFlush(playlist);
            return playlist;
        }).orElseGet(
            () -> {
                String safeId = StringUtil.sanitizeForLog(id);
                LOG.warn("Playlist {} not found", safeId);
                return null;
            });
    }

    private Playlist setFilesInPlaylist(Playlist playlist, List<MediaFile> files) {

        // files with an unknown duration are kept; they just add nothing to the playlist's duration
        List<MediaFile> filteredFiles = files.stream().filter(Objects::nonNull).toList();
        int fileCount = filteredFiles.size();
        List<PlaylistMediaFile> playlistMediaFiles =
            playlist.getPlaylistMediaFiles().stream()
                .limit(fileCount).collect(Collectors.toList());
        // update order index and media file
        int orderIndex = 0;
        for (MediaFile file : filteredFiles) {
            if (orderIndex < playlistMediaFiles.size()) {
                PlaylistMediaFile pmf = playlistMediaFiles.get(orderIndex);
                pmf.setMediaFile(file);
                pmf.setOrderIndex(orderIndex);
            } else {
                PlaylistMediaFile pmf = new PlaylistMediaFile(playlist, file, orderIndex);
                playlistMediaFiles.add(pmf);
            }
            orderIndex++;
        }
        playlist.setPlaylistMediaFiles(playlistMediaFiles);
        playlist.setFileCount(filteredFiles.size());
        playlist.setDuration(filteredFiles.stream().map(MediaFile::getDuration).filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum());
        playlist.setChanged(Instant.now());
        return playlist;
    }

    /**
     * Returns the playlists whose songs are picked by a rule.
     */
    public List<Playlist> getSmartPlaylists() {
        return playlistRepository.findBySmartRuleIsNotNull();
    }

    /**
     * Stores the songs a smart playlist picked. If they are the ones it already has, the playlist keeps its order and
     * changed time, so clients that sync by that time don't fetch it again.
     *
     * @param ordered whether the order of the songs matters: if so, the same songs in another order are a change
     * @return whether the playlist has other songs now
     */
    @Transactional
    public boolean setSmartPlaylistFiles(int id, List<MediaFile> files, boolean ordered, Instant refreshed) {
        playlistCache.removePlaylistById(id);
        return playlistRepository.findById(id).map(p -> {
            List<Integer> oldIds = p.getPlaylistMediaFiles().stream().map(f -> f.getMediaFile().getId()).toList();
            List<Integer> newIds = files.stream().map(MediaFile::getId).toList();
            boolean changed = ordered ? !oldIds.equals(newIds) : !Set.copyOf(oldIds).equals(Set.copyOf(newIds));
            if (changed) {
                setFilesInPlaylist(p, files);
            }
            p.setSmartRefreshed(refreshed);
            playlistRepository.saveAndFlush(p);
            return changed;
        }).orElse(false);
    }

    /**
     * Changes the rule of a smart playlist. Its songs are not picked again yet, so it is due for a refresh even if it
     * had one today.
     */
    @Transactional
    public void setSmartRule(int id, String rule) {
        playlistCache.removePlaylistById(id);
        playlistRepository.findById(id).filter(Playlist::isSmart).ifPresent(p -> {
            p.setSmartRule(rule);
            p.setSmartRefreshed(null);
            playlistRepository.saveAndFlush(p);
        });
    }

    /**
     * Records the file an auto-imported playlist comes from.
     */
    @Transactional
    public void setImportedFrom(int id, String importedFrom) {
        playlistCache.removePlaylistById(id);
        playlistRepository.findById(id).ifPresent(p -> {
            p.setImportedFrom(importedFrom);
            playlistRepository.save(p);
        });
    }

    @Transactional
    public void removeFilesInPlaylistByIndices(Integer id, List<Integer> indices) {
        playlistCache.removePlaylistById(id);
        playlistRepository.findById(id).ifPresentOrElse(p -> {
            List<PlaylistMediaFile> files = p.getPlaylistMediaFiles();
            List<MediaFile> newFiles = new ArrayList<>();
            for (int i = 0; i < files.size(); i++) {
                if (!indices.contains(i)) {
                    newFiles.add(files.get(i).getMediaFile());
                }
            }
            Playlist playlist = setFilesInPlaylist(p, newFiles);
            playlistRepository.save(playlist);
        }, () -> {
                String safeId = StringUtil.sanitizeForLog(id);
                LOG.warn("Playlist {} not found", safeId);
            }
        );
    }

    /**
     * Refreshes the file count and duration of all playlists. Only playlists whose stats differ
     * are saved and get a new changed time, so clients that sync by that time don't re-fetch
     * every playlist after each database cleanup.
     *
     * @return the playlists that changed
     */
    @Transactional
    public List<Playlist> refreshPlaylistsStats() {
        return playlistRepository.findAll().stream().filter(p -> {
            int fileCount = p.getPlaylistMediaFiles().size();
            double duration = p.getPlaylistMediaFiles().stream().map(PlaylistMediaFile::getMediaFile).filter(f -> f.getDuration() != null).mapToDouble(MediaFile::getDuration).sum();
            if (p.getFileCount() == fileCount && Double.compare(p.getDuration(), duration) == 0) {
                return false;
            }
            p.setFileCount(fileCount);
            p.setDuration(duration);
            p.setChanged(Instant.now());
            playlistRepository.save(p);
            return true;
        }).toList();
    }

    /**
     * Creates a new playlist.
     *
     * @param name   the playlist name
     * @param shared if true, the playlist is shared with other users
     * @param username the username of the user that created the playlist
     * @return the created playlist
     */
    @Transactional
    public Playlist createPlaylist(String name, boolean shared, String username) {
        Instant now = Instant.now();
        Playlist playlist = new Playlist();
        playlist.setName(name);
        playlist.setShared(shared);
        playlist.setUsername(username);
        playlist.setCreated(now);
        playlist.setChanged(now);
        playlistRepository.save(playlist);
        return playlist;
    }


    /**
     * Creates a new playlist.
     * @param playlist
     */
    @Transactional
    public Playlist createPlaylist(Playlist playlist) {
        Instant now = Instant.now();
        playlist.setCreated(now);
        playlist.setChanged(now);
        playlistRepository.save(playlist);
        if (playlist.getShared()) {
            asyncWebSocketClient.send("/topic/playlists/updated", playlist);
        } else {
            asyncWebSocketClient.sendToUser(playlist.getUsername(), "/queue/playlists/updated", playlist);
        }
        return playlist;
    }

    @Transactional
    public void addPlaylistUser(@Nonnull Playlist playlist, @Nonnull String username) {
        playlistCache.removeUsersForPlaylist(playlist.getId());
        userRepository.findByUsername(username).ifPresentOrElse(user -> {
            playlistRepository.findById(playlist.getId()).ifPresentOrElse(p -> {
                if (!p.getSharedUsers().contains(user)) {
                    p.addSharedUser(user);
                    playlistRepository.save(p);
                    // this might cause dual notifications on the client if the playlist is already public
                    asyncWebSocketClient.sendToUser(username, "/queue/playlists/updated", p);
                } else {
                    LOG.info("Playlist {} already shared with {}", playlist.getId(), username);
                }
            }, () -> {
                    LOG.warn("Playlist {} not found", playlist.getId());
                }
            );
        }, () -> {
                LOG.warn("User {} not found", username);
            }
        );
    }

    @Transactional
    public void deletePlaylistUser(@Nonnull Playlist playlist, @Nonnull String username) {
        playlistCache.removeUsersForPlaylist(playlist.getId());
        playlistRepository.findByIdAndSharedUsersUsername(playlist.getId(), username).ifPresentOrElse(p -> {
            p.removeSharedUserByUsername(username);
            playlistRepository.save(p);
            if (!p.getShared()) {
                asyncWebSocketClient.sendToUser(username, "/queue/playlists/deleted", p.getId());
            }
        }, () -> {
                LOG.warn("Playlist {} shared with {} not found", playlist.getId(), username);
            }
        );
    }

    public boolean isReadAllowed(Playlist playlist, String username) {
        if (username == null) {
            return false;
        }
        if (username.equals(playlist.getUsername()) || playlist.getShared()) {
            return true;
        }
        return getPlaylistUsers(playlist.getId()).contains(username);
    }

    /**
     * Returns the playlist if it exists and the user may read it.
     *
     * @throws org.springframework.security.access.AccessDeniedException If the playlist doesn't exist or the user may not read it.
     */
    public Playlist getReadablePlaylist(int id, String username) {
        Playlist playlist = getPlaylist(id);
        if (playlist == null || !isReadAllowed(playlist, username)) {
            throw new org.springframework.security.access.AccessDeniedException("Playlist " + id + " is not readable by " + username);
        }
        return playlist;
    }

    /**
     * Returns true if the playlist exists.
     *
     * @param id the playlist id
     * @return true if the playlist exists
     */
    @Transactional(readOnly = true)
    public boolean isExist(Integer id) {
        return id != null && playlistRepository.existsById(id);
    }

    public boolean isWriteAllowed(Integer id, String username) {
        return username != null && playlistRepository.existsByIdAndUsername(id, username);
    }

    public boolean isWriteAllowed(Playlist playlist, String username) {
        return username != null && username.equals(playlist.getUsername());
    }

    @Transactional
    public void deletePlaylist(@Nonnull Integer id) {
        playlistCache.removePlaylistById(id);
        playlistCache.removeUsersForPlaylist(id);
        playlistRepository.deleteById(id);
        asyncWebSocketClient.send("/topic/playlists/deleted", id);
    }


    /**
     * Broadcasts the playlist to all users that have access to it.
     *
     * @param id the playlist id to broadcast
     */
    public void broadcastDeleted(int id) {
        asyncWebSocketClient.send("/topic/playlists/deleted", id);
    }

    public void updatePlaylist(Integer id, String name) {
        updatePlaylist(id, name, null, null);
    }

    @Transactional
    public void updatePlaylist(Integer id, String name, String comment, Boolean shared) {
        playlistCache.removePlaylistById(id);
        playlistRepository.findById(id).ifPresentOrElse(p -> {
            if (name != null) p.setName(name);
            if (comment != null) p.setComment(comment);
            if (shared != null) p.setShared(shared);
            p.setChanged(Instant.now());
            playlistRepository.save(p);
        }, () -> {
                String safeId = StringUtil.sanitizeForLog(id);
                LOG.warn("Playlist {} not found", safeId);
            }
        );
    }

    /**
     * Broadcasts the playlist to all users that have access to it.
     *
     * @param playlist the playlist to broadcast
     */
    public void broadcast(Playlist playlist) {
        if (playlist.getShared()) {
            asyncWebSocketClient.send("/topic/playlists/updated", playlist);
        } else {
            asyncWebSocketClient.sendToUser(playlist.getUsername(), "/queue/playlists/updated", playlist);
        }
    }


    /**
     * Broadcasts the playlist to all users that have access to it.
     *
     * @param id the playlist id to broadcast
     * @param isShared if true, the playlist was shared with other users
     * @param filesChangedBroadcastContext if true, the client will know that the files in the playlist have changed
     */
    @Transactional(readOnly = true)
    public void broadcastFileChange(Integer id, boolean isShared, boolean filesChangedBroadcastContext) {
        playlistRepository.findById(id).ifPresent(playlist -> {
            BroadcastedPlaylist bp = new BroadcastedPlaylist(playlist, filesChangedBroadcastContext);
            if (playlist.getShared()) {
                asyncWebSocketClient.send("/topic/playlists/updated", bp);
            } else {
                if (isShared) {
                    asyncWebSocketClient.send("/topic/playlists/deleted", playlist.getId());
                }
                Stream.concat(Stream.of(playlist.getUsername()), playlist.getSharedUsers().stream().map(User::getUsername))
                        .forEach(u -> asyncWebSocketClient.sendToUser(u, "/queue/playlists/updated", bp));
            }
        });
    }

    /**
     * Creates a new playlist for the specified play queue.
     *
     * @param playerId the ID of the player
     * @param username the username of the user creating the playlist
     * @param locale the locale to use for formatting
     * @return the ID of the created playlist
     */
    @Transactional
    public Integer createPlaylistForPlayQueue(@Nonnull Integer playerId, @Nonnull String username, Locale locale) {
        Player player = playerService.getPlayerById(playerId);
        if (player == null) {
            throw new IllegalArgumentException("Player " + playerId + " does not exist");
        }

        DateTimeFormatter dateFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale);
        Instant now = Instant.now();
        String name = dateFormat.format(now.atZone(ZoneId.systemDefault()));

        Playlist playlist = createPlaylist(name, false, username);
        broadcast(playlist);

        playlist = setFilesInPlaylist(playlist, player.getPlayQueue().getFiles());

        playlistRepository.saveAndFlush(playlist);
        return playlist.getId();
    }

    @Transactional
    public Integer createPlaylistForStarredSongs(@Nonnull String username, Locale locale) {

        DateTimeFormatter dateFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale);
        ResourceBundle bundle = ResourceBundle.getBundle("org.airsonic.player.i18n.ResourceBundle", locale);
        Instant now = Instant.now();
        String name = bundle.getString("top.starred") + " " + dateFormat.format(now.atZone(ZoneId.systemDefault()));

        Playlist playlist = createPlaylist(name, false, username);
        broadcast(playlist);

        List<MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        List<MediaFile> musicFiles = mediaFileService.getStarredSongs(0, Integer.MAX_VALUE, username, musicFolders);
        setFilesInPlaylist(playlist, musicFiles);
        return playlist.getId();
    }

    public static class BroadcastedPlaylist extends Playlist {
        private final boolean filesChanged;

        public BroadcastedPlaylist(Playlist p, boolean filesChanged) {
            super(p);
            this.setId(p.getId());
            this.filesChanged = filesChanged;
        }

        public boolean getFilesChanged() {
            return filesChanged;
        }
    }


}
