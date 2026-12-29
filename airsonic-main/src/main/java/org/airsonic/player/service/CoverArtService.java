package org.airsonic.player.service;

import org.airsonic.player.config.AirsonicHomeConfig;
import org.airsonic.player.config.HttpClientConfig;
import org.airsonic.player.domain.Album;
import org.airsonic.player.domain.Artist;
import org.airsonic.player.domain.CoverArt;
import org.airsonic.player.domain.CoverArt.EntityType;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.repository.CoverArtRepository;
import org.airsonic.player.repository.MediaFileRepository;
import org.airsonic.player.service.cache.CoverArtCache;
import org.airsonic.player.util.NetworkUtil;
import org.airsonic.player.util.StringUtil;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.collections4.ListUtils;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class CoverArtService {
    private final MediaFolderService mediaFolderService;
    private final CoverArtRepository coverArtRepository;
    private final MediaFileRepository mediaFileRepository;
    private final SecurityService securityService;
    private final CoverArtCache coverArtCache;
    private final CloseableHttpClient httpClient;
    private final AirsonicHomeConfig homeConfig;
    private final TaskSchedulingService taskSchedulingService;

    private final AtomicBoolean checkingMissingImages = new AtomicBoolean();
    private volatile MissingImageCheck lastMissingImageCheck;

    private static final Logger LOG = LoggerFactory.getLogger(CoverArtService.class);

    // Version of the thumbnail generation algorithm, part of each thumbnail's file name.
    // Increment this if the algorithm changes.
    private static final int THUMBNAIL_VERSION = 1;

    public CoverArtService(MediaFolderService mediaFolderService, CoverArtRepository coverArtRepository,
            MediaFileRepository mediaFileRepository, SecurityService securityService, CoverArtCache coverArtCache,
            CloseableHttpClient httpClient, AirsonicHomeConfig homeConfig, TaskSchedulingService taskSchedulingService) {
        this.mediaFolderService = mediaFolderService;
        this.coverArtRepository = coverArtRepository;
        this.mediaFileRepository = mediaFileRepository;
        this.securityService = securityService;
        this.coverArtCache = coverArtCache;
        this.httpClient = httpClient;
        this.homeConfig = homeConfig;
        this.taskSchedulingService = taskSchedulingService;
    }

    @Transactional
    public void upsert(CoverArt art) {
        coverArtCache.removeCoverArt(art);
        // Update the managed entity instead of merging the detached one, so the
        // read-only artist/album/mediaFile associations are never marked dirty (HHH000502).
        coverArtRepository.findByEntityTypeAndEntityId(art.getEntityType(), art.getEntityId())
            .ifPresentOrElse(existing -> {
                existing.setPath(art.getPath());
                existing.setFolder(art.getFolder());
                existing.setOverridden(art.getOverridden());
                existing.setUpdated(Instant.now());
            }, () -> coverArtRepository.save(art));
    }

    /**
     * Persists the cover art of the media file if it is not already persisted.
     *
     * @param mediaFile the media file
     */
    @Transactional
    public void persistIfNeeded(MediaFile mediaFile) {
        CoverArt mediaFileArt = mediaFile.getArt();
        if (CoverArt.NULL_ART.equals(mediaFileArt)) {
            // the directory was read and holds no cover image any more
            if (mediaFile.getId() != null) {
                removeLostFolderArt(mediaFile.getId());
            }
            mediaFile.setArt(null);
        } else if (mediaFileArt != null) {
            CoverArt art = coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, mediaFile.getId()).orElse(CoverArt.NULL_ART);
            if (CoverArt.NULL_ART.equals(art) || !art.getOverridden()) {
                mediaFileArt.setEntityId(mediaFile.getId());
                mediaFileArt.setEntityType(EntityType.MEDIA_FILE);
                upsert(mediaFileArt);
            }
            mediaFile.setArt(null);
        }
    }

    /**
     * Persists the cover art of the album if it is not already persisted.
     *
     * @param album the album
     */
    @Transactional
    public void persistIfNeeded(Album album) {
        CoverArt albumArt = album.getArt();
        if (albumArt != null && !CoverArt.NULL_ART.equals(albumArt)) {
            CoverArt art = coverArtRepository.findByEntityTypeAndEntityId(EntityType.ALBUM, album.getId()).orElse(CoverArt.NULL_ART);
            if (CoverArt.NULL_ART.equals(art) || !art.getOverridden()) {
                albumArt.setEntityId(album.getId());
                albumArt.setEntityType(EntityType.ALBUM);
                upsert(albumArt);
            }
            album.setArt(null);
        }
    }

    /**
     * Persists the cover art of the artist if it is not already persisted.
     *
     * @param artist
     */
    @Transactional
    public void persistIfNeeded(Artist artist) {
        CoverArt artistArt = artist.getArt();
        if (artistArt != null && !CoverArt.NULL_ART.equals(artistArt)) {
            CoverArt art = coverArtRepository.findByEntityTypeAndEntityId(EntityType.ARTIST, artist.getId()).orElse(CoverArt.NULL_ART);
            if (CoverArt.NULL_ART.equals(art) || !art.getOverridden()) {
                artistArt.setEntityId(artist.getId());
                artistArt.setEntityType(EntityType.ARTIST);
                upsert(artistArt);
            }
            artist.setArt(null);
        }
    }

    public CoverArt getAlbumArt(Integer id) {
        CoverArt art = coverArtCache.getCoverArt(EntityType.ALBUM, id);
        if (art != null) {
            return art;
        }
        art = coverArtRepository.findByEntityTypeAndEntityId(EntityType.ALBUM, id).orElse(CoverArt.NULL_ART);
        coverArtCache.putCoverArt(art);
        return art;
    }

    public CoverArt getArtistArt(Integer id) {
        CoverArt art = coverArtCache.getCoverArt(EntityType.ARTIST, id);
        if (art != null) {
            return art;
        }
        art = coverArtRepository.findByEntityTypeAndEntityId(EntityType.ARTIST, id).orElse(CoverArt.NULL_ART);
        coverArtCache.putCoverArt(art);
        return art;
    }

    /**
     * Returns the ids of all entities of the given type that have cover art, in one query. Use this instead of one
     * {@link #getArtistArt(Integer)} call per entity when building long lists: the cover art cache is small.
     */
    @Transactional(readOnly = true)
    public Set<Integer> getEntityIdsWithArt(EntityType entityType) {
        return new HashSet<>(coverArtRepository.findEntityIdsByEntityType(entityType));
    }

    /**
     * Returns those of the given entity ids that have cover art, in one query per 500 ids. Unlike
     * {@link #getEntityIdsWithArt(EntityType)} this only loads the ids asked for, so it suits one page of a list.
     */
    @Transactional(readOnly = true)
    public Set<Integer> getEntityIdsWithArt(EntityType entityType, Collection<Integer> entityIds) {
        Set<Integer> result = new HashSet<>();
        for (List<Integer> chunk : ListUtils.partition(new ArrayList<>(entityIds), 500)) {
            result.addAll(coverArtRepository.findEntityIdsByEntityTypeAndEntityIdIn(entityType, chunk));
        }
        return result;
    }

    public CoverArt getMediaFileArt(@Param("id") int id) {
        CoverArt art = coverArtCache.getCoverArt(EntityType.MEDIA_FILE, id);
        if (art != null) {
            return art;
        }
        art = coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, id).orElse(CoverArt.NULL_ART);
        coverArtCache.putCoverArt(art);
        return art;
    }

    @Nullable
    public Path getMediaFileArtPath(int id) {
        CoverArt art = getMediaFileArt(id);
        return getFullPath(art);
    }

    @Nullable
    public Path getFullPath(@Nullable CoverArt art) {
        if (art != null && !CoverArt.NULL_ART.equals(art)) {
            return art.getFullPath();
        }
        return null;
    }

    @Transactional
    public void delete(EntityType type, Integer id) {
        coverArtCache.removeCoverArt(type, id);
        coverArtRepository.deleteByEntityTypeAndEntityId(type, id);
    }

    /**
     * Removes the cover art of a directory in which no cover image was found, along with the album and artist art
     * copied from it. Cover art set by hand is kept while its file exists, since the scanner may just not look for it.
     */
    private void removeLostFolderArt(int mediaFileId) {
        coverArtRepository.findByEntityTypeAndEntityId(EntityType.MEDIA_FILE, mediaFileId).ifPresent(art -> {
            boolean missing = !Files.exists(art.getFullPath());
            if (art.getOverridden() && !missing) {
                return;
            }
            List<CoverArt> lost = art.getFolder() == null ? List.of(art)
                    : coverArtRepository.findByFolderAndPath(art.getFolder(), art.getPath()).stream()
                            .filter(a -> missing || !a.getOverridden())
                            .toList();
            lost.forEach(coverArtCache::removeCoverArt);
            coverArtRepository.deleteAll(lost);
            LOG.debug("Removed {} cover art entries for {}, no longer found", lost.size(), art.getFullPath());
            if (missing && art.getFolder() != null) {
                deleteThumbnails(Set.of(CoverArt.imageKey(art.getFolder().getId(), art.getPath())));
            }
        });
    }

    @Transactional
    public void expunge() {
        coverArtCache.clear();
        int deleted = coverArtRepository.deleteOrphaned(EntityType.ALBUM, EntityType.ARTIST, EntityType.MEDIA_FILE);
        LOG.debug("Expunged {} cover art entries", deleted);
        MissingImageCheck check = deleteMissingImages();
        LOG.info("Removed {} cover art entries whose image file is missing", check.removed());
    }

    /**
     * The outcome of a check for cover art whose image file is missing.
     *
     * @param checked            the number of image files looked for
     * @param removed            the number of cover art entries removed
     * @param unreachableFolders the number of music folders with cover art not checked because they could not be found
     */
    public record MissingImageCheck(Instant finished, int checked, int removed, int unreachableFolders) {
    }

    /**
     * Starts removing cover art whose image file is missing, in the background.
     *
     * @return false if a check is already running
     */
    public boolean startMissingImageCheck() {
        if (!checkingMissingImages.compareAndSet(false, true)) {
            return false;
        }
        try {
            taskSchedulingService.scheduleOnce("cover-art-missing-image-check", () -> {
                try {
                    LOG.info("Checking for cover art whose image file is missing...");
                    lastMissingImageCheck = removeMissingImages();
                    LOG.info("Cover art check complete: looked for {} images, removed {} cover art entries",
                            lastMissingImageCheck.checked(), lastMissingImageCheck.removed());
                } catch (RuntimeException e) {
                    LOG.warn("Cover art check failed", e);
                } finally {
                    checkingMissingImages.set(false);
                }
            }, Instant.now(), true);
        } catch (RuntimeException e) {
            checkingMissingImages.set(false);
            throw e;
        }
        return true;
    }

    public boolean isCheckingMissingImages() {
        return checkingMissingImages.get();
    }

    @Nullable
    public MissingImageCheck getLastMissingImageCheck() {
        return lastMissingImageCheck;
    }

    /**
     * Removes cover art whose image file is missing, and their cached thumbnails. Not one transaction: each chunk of
     * deletes commits on its own, so a long check doesn't hold a transaction open while it looks at the disk.
     */
    public MissingImageCheck removeMissingImages() {
        MissingImageCheck check = deleteMissingImages();
        coverArtCache.clear();
        return check;
    }

    /**
     * Deletes cover art whose image file is gone, e.g. deleted or moved since the last scan. Images in a music folder
     * that is not there at all (an unmounted drive) are left alone, since they may well come back.
     *
     */
    private MissingImageCheck deleteMissingImages() {
        Map<Integer, Path> mountedFolders = mediaFolderService.getAllMusicFolders(true, true, true).stream()
                .filter(folder -> Files.isDirectory(folder.getPath()))
                .collect(Collectors.toMap(MusicFolder::getId, MusicFolder::getPath, (a, b) -> a));
        // a folder's image is usually shared by its album and artist art, so check each file once
        Map<Path, Boolean> exists = new HashMap<>();
        Map<EntityType, List<Integer>> missing = new EnumMap<>(EntityType.class);
        Set<String> missingImages = new HashSet<>();
        Set<Integer> unreachableFolders = new HashSet<>();
        for (CoverArtRepository.ImageRef ref : coverArtRepository.findAllImageRefs()) {
            Path root = ref.getFolderId() == null ? null : mountedFolders.get(ref.getFolderId());
            if (root == null || ref.getPath() == null) {
                if (ref.getFolderId() != null && root == null) {
                    unreachableFolders.add(ref.getFolderId());
                }
                continue;
            }
            if (Boolean.FALSE.equals(exists.computeIfAbsent(root.resolve(ref.getPath()), Files::exists))) {
                missing.computeIfAbsent(ref.getEntityType(), t -> new ArrayList<>()).add(ref.getEntityId());
                missingImages.add(CoverArt.imageKey(ref.getFolderId(), ref.getPath()));
            }
        }
        int deleted = 0;
        for (Map.Entry<EntityType, List<Integer>> entry : missing.entrySet()) {
            for (List<Integer> chunk : ListUtils.partition(entry.getValue(), 500)) {
                deleted += coverArtRepository.deleteByEntityTypeAndEntityIdIn(entry.getKey(), chunk);
            }
        }
        deleteThumbnails(missingImages);
        return new MissingImageCheck(Instant.now(), exists.size(), deleted, unreachableFolders.size());
    }

    /**
     * The file name, without extension, of the cached thumbnails of the image with the given key.
     *
     * @see CoverArt#imageKey(Integer, String)
     */
    public static String getThumbnailBaseName(String imageKey) {
        return DigestUtils.sha256Hex(imageKey + "-" + THUMBNAIL_VERSION);
    }

    public Path getThumbnailDirectory() {
        return homeConfig.getAirsonicHome().resolve("thumbs");
    }

    /**
     * Deletes the cached thumbnails, of every size, of the images with the given keys.
     */
    private void deleteThumbnails(Collection<String> imageKeys) {
        if (imageKeys.isEmpty()) {
            return;
        }
        Path thumbnails = getThumbnailDirectory();
        if (!Files.isDirectory(thumbnails)) {
            return;
        }
        List<Path> sizes;
        try (Stream<Path> dirs = Files.list(thumbnails)) {
            sizes = dirs.filter(Files::isDirectory).toList();
        } catch (IOException e) {
            LOG.warn("Could not list thumbnail directory {}", thumbnails, e);
            return;
        }
        for (String imageKey : imageKeys) {
            String name = getThumbnailBaseName(imageKey) + ".jpeg";
            for (Path size : sizes) {
                try {
                    Files.deleteIfExists(size.resolve(name));
                } catch (IOException e) {
                    LOG.debug("Could not delete thumbnail {}", size.resolve(name), e);
                }
            }
        }
    }

    /**
     * Sets the cover art image for the given media file.
     *
     * @param mediaFileId the media file id
     * @param url         the url of the image
     * @throws Exception if the image could not be saved
     */
    public void setCoverArtImageFromUrl(Integer mediaFileId, String url) throws Exception {

        MediaFile dir = mediaFileRepository.findById(mediaFileId).orElseGet(
            () -> {
                String safeMediaFileId = StringUtil.sanitizeForLog(mediaFileId);
                LOG.warn("Could not find media file with id {}", safeMediaFileId);
                return null;
            });
        saveCoverArt(dir, url);
    }

    private void saveCoverArt(MediaFile dir, String imageUrl) throws Exception {
        String url = NetworkUtil.validateUrlForServerRequest(imageUrl);
        HttpGet method = new HttpGet(url);
        method.setConfig(HttpClientConfig.responseTimeout(Timeout.ofSeconds(20)));

        // Attempt to resolve proper suffix.
        String suffix = "jpg";
        if (url.toLowerCase().endsWith(".gif")) {
            suffix = "gif";
        } else if (url.toLowerCase().endsWith(".png")) {
            suffix = "png";
        }

        // Check permissions.
        MusicFolder folder = dir.getFolder();
        Path fullPath = dir.getFullPath();
        Path newCoverFile = fullPath.resolve("cover." + suffix);
        if (!securityService.isWriteAllowed(folder.getPath().relativize(newCoverFile), folder)) {
            throw new SecurityException("Permission denied: " + StringUtil.escapeHtml(newCoverFile.toString()));
        }

        Path backupFile = fullPath.resolve("cover." + suffix + ".backup");
        httpClient.execute(method, response -> {
            if (response.getCode() != HttpStatus.SC_OK) {
                throw new IOException("Failed to download cover art from " + url + ". Status code: " + response.getCode());
            }
            try (InputStream input = response.getEntity().getContent()) {
                // If file exists, create a backup.
                backupCoverArt(newCoverFile, backupFile);

                // Write file.
                Files.copy(input, newCoverFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return null;
        });

        CoverArt coverArt = new CoverArt(dir.getId(), EntityType.MEDIA_FILE,
                folder.getPath().relativize(newCoverFile).toString(), dir.getFolder(), true);
        upsert(coverArt);
    }

    private void backupCoverArt(Path newCoverFile, Path backup) {
        if (Files.exists(newCoverFile)) {
            try {
                Files.move(newCoverFile, backup, StandardCopyOption.REPLACE_EXISTING);
                LOG.info("Backed up old image file to {}", backup);
            } catch (IOException e) {
                LOG.warn("Failed to create image file backup {}", backup, e);
            }
        }
    }
}
