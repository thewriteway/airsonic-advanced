package org.airsonic.player.service;

import org.airsonic.player.command.MusicFolderSettingsCommand.MusicFolderInfo;
import org.airsonic.player.domain.MediaFile.MediaType;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.MusicFolder.Type;
import org.airsonic.player.repository.CoverArtRepository;
import org.airsonic.player.repository.MediaFileRepository;
import org.airsonic.player.repository.MusicFolderRepository;
import org.airsonic.player.repository.UserRepository;
import org.airsonic.player.util.FileUtil;
import org.airsonic.player.util.StringUtil;
import org.apache.commons.lang3.tuple.Triple;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;

@Service
public class MediaFolderService {
    private static final Logger LOG = LoggerFactory.getLogger(MediaFolderService.class);

    @Autowired
    private MusicFolderRepository musicFolderRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private MediaFileRepository mediaFileRepository;
    @Autowired
    private CoverArtRepository coverArtRepository;

    private List<MusicFolder> cachedMusicFolders;
    private final ConcurrentMap<String, List<MusicFolder>> cachedMusicFoldersPerUser = new ConcurrentHashMap<>();

    /**
     * Returns all music folders. Non-existing and disabled folders are not included.
     *
     * @return Possibly empty list of all music folders.
     */
    public List<MusicFolder> getAllMusicFolders() {
        return getAllMusicFolders(false, false);
    }

    /**
     * Returns all music folders.
     *
     * @param includeDisabled    Whether to include disabled folders.
     * @param includeNonExisting Whether to include non-existing folders.
     * @return Possibly empty list of all music folders.
     */
    public List<MusicFolder> getAllMusicFolders(boolean includeDisabled, boolean includeNonExisting) {
        if (cachedMusicFolders == null) {
            cachedMusicFolders = musicFolderRepository.findByDeleted(false);
        }
        return cachedMusicFolders.stream()
                .filter(folder -> (includeDisabled || folder.isEnabled()) && (includeNonExisting || Files.exists(folder.getPath())))
                .toList();
    }

    public List<MusicFolder> getAllMusicFolders(boolean includeDisabled, boolean includeNonExisting, boolean includeDeleted) {
        return Stream.concat(
                getAllMusicFolders(includeDisabled, includeNonExisting).stream(),
                includeDeleted ? getDeletedMusicFolders().stream() : Stream.empty())
            .collect(toList());
    }

    /**
     * Returns all music folders a user have access to. Non-existing and disabled folders are not included.
     * <p>
     * The podcast role includes access to the podcast folders. That must not depend on the folders stored for the user,
     * as an account may be older than the podcast folder.
     *
     * @param username Username to get music folders for.
     * @return Possibly empty list of music folders.
     */
    @Transactional
    public List<MusicFolder> getMusicFoldersForUser(String username) {
        return cachedMusicFoldersPerUser.computeIfAbsent(username, u -> {
            return userRepository.findByUsername(u)
                .map(user -> {
                    Stream<MusicFolder> podcastFolders = user.isPodcastRole()
                        ? getAllMusicFolders().stream().filter(folder -> folder.getType() == Type.PODCAST)
                        : Stream.empty();
                    Set<Integer> ids = new HashSet<>();
                    return Stream.concat(user.getMusicFolders().stream(), podcastFolders)
                        .filter(folder -> ids.add(folder.getId()))
                        .filter(folder -> folder.isEnabled() && !folder.isDeleted() && Files.exists(folder.getPath()))
                        .collect(Collectors.toList());
                })
                .orElse(new ArrayList<>());
        });
    }

    /**
     * Returns all music folders a user have access to. Non-existing and disabled folders are not included.
     *
     * @param selectedMusicFolderId If non-null and positive and included in the list of allowed music folders, this methods returns a list of only this music folder.
     * @return Possibly empty list of music folders.
     */
    public List<MusicFolder> getMusicFoldersForUser(String username, Integer selectedMusicFolderId) {
        return getMusicFoldersForUser(username).stream()
                .filter(f -> selectedMusicFolderId == null || selectedMusicFolderId < 0 || f.getId().equals(selectedMusicFolderId))
                .collect(toList());
    }

    /**
     * Returns the ids of the folders the user may access that can't be used right now, because they are disabled or
     * don't exist on disk (an unmounted drive). {@link #getMusicFoldersForUser(String)} leaves these out, so whoever
     * replaces the user's folders based on that list has to add them, or the user loses access for good.
     */
    @Transactional(readOnly = true)
    public Set<Integer> getUnavailableMusicFolderIdsForUser(String username) {
        return userRepository.findByUsername(username)
                .map(user -> user.getMusicFolders().stream()
                        .filter(folder -> !folder.isDeleted() && (!folder.isEnabled() || !Files.exists(folder.getPath())))
                        .map(MusicFolder::getId)
                        .collect(Collectors.toSet()))
                .orElseGet(Set::of);
    }

    @Transactional
    public void setMusicFoldersForUser(String username, Collection<Integer> musicFolderIds) {
        List<MusicFolder> folders = musicFolderRepository.findAllById(musicFolderIds);
        userRepository.findByUsername(username).ifPresent(u -> {
            u.setMusicFolders(folders);
            userRepository.save(u);
        });
        cachedMusicFoldersPerUser.remove(username);
    }

    public MusicFolder getMusicFolderById(Integer id) {
        return getMusicFolderById(id, false, false);
    }

    public MusicFolder getMusicFolderById(Integer id, boolean includeDisabled, boolean includeNonExisting) {
        return getAllMusicFolders(includeDisabled, includeNonExisting).stream().filter(folder -> id.equals(folder.getId())).findAny().orElse(null);
    }

    @Transactional
    public void createMusicFolder(MusicFolder musicFolder) {
        List<MusicFolder> registeredMusicFolders = musicFolderRepository.findAll();
        Triple<List<MusicFolder>, List<MusicFolder>, List<MusicFolder>> overlaps = getMusicFolderPathOverlaps(musicFolder, registeredMusicFolders);

        // deny same path music folders
        if (!overlaps.getLeft().isEmpty()) {
            throw new IllegalArgumentException("Music folder with path " + musicFolder.getPath() + " overlaps with existing music folder path(s) (" + logMusicFolderOverlap(overlaps) + ") and can therefore not be created.");
        }

        musicFolderRepository.saveAndFlush(musicFolder);
        userRepository.findAll().forEach(u -> {
            u.addMusicFolder(musicFolder);
            userRepository.save(u);
        });

        // if new folder has ancestors, reassign portion of closest ancestor's tree to new folder
        if (!overlaps.getMiddle().isEmpty()) {
            MusicFolder ancestor = overlaps.getMiddle().get(0);
            reassignChildren(ancestor, musicFolder);
            clearMediaFileCache();
        }

        if (!overlaps.getRight().isEmpty()) {
            // if new folder has deleted descendants, integrate and true delete the descendants
            overlaps.getRight().stream()
                // deleted
                .filter(f -> f.isDeleted())
                .forEach(f -> {
                    reassignChildren(f, musicFolder);
                    musicFolderRepository.delete(f);
                    clearMediaFileCache();
                });
            // other descendants are ignored, they'll stay under descendant hierarchy
        }

        clearMusicFolderCache();
    }

    private void reassignChildren(MusicFolder oldFolder, MusicFolder newFolder) {
        if (oldFolder == null || newFolder == null) {
            return;
        }

        if (newFolder.getPath().getNameCount() > oldFolder.getPath().getNameCount()) {
            MusicFolder ancestor = oldFolder;
            MusicFolder descendant = newFolder;
            Path relativePath = ancestor.getPath().relativize(descendant.getPath());
            mediaFileRepository.findByFolderAndPathStartsWith(oldFolder, relativePath.toString() + File.separator).forEach(f -> {
                f.setFolder(newFolder);
                f.setPath(relativePath.relativize(f.getRelativePath()).toString());
                f.setParentPath(relativePath.relativize(f.getRelativeParentPath()).toString());
                mediaFileRepository.save(f);
            });

            coverArtRepository.findByFolderAndPathStartsWith(oldFolder, relativePath.toString() + File.separator).forEach(ca -> {
                ca.setFolder(newFolder);
                ca.setPath(relativePath.relativize(ca.getRelativePath()).toString());
                coverArtRepository.save(ca);
            });

            // update Root
            mediaFileRepository.findByFolderAndPath(oldFolder, relativePath.toString()).forEach(f -> {
                f.setFolder(newFolder);
                f.setPath("");
                f.setParentPath(null);
                f.setTitle(descendant.getName());
                f.setMediaType(MediaType.DIRECTORY);
                mediaFileRepository.save(f);
            });
        } else {
            // assign descendant to ancestor
            MusicFolder ancestor = newFolder;
            MusicFolder descendant = oldFolder;
            Path relativePath = ancestor.getPath().relativize(descendant.getPath());
            // update root
            mediaFileRepository.findByFolderAndPath(oldFolder, "").forEach(f -> {
                f.setFolder(newFolder);
                f.setTitle(null);
                f.setPath(relativePath.toString());
                f.setParentPath(relativePath.getParent() == null ? "" : relativePath.getParent().toString());
                mediaFileRepository.save(f);
            });

            //update children
            mediaFileRepository.findByFolder(oldFolder).forEach(f -> {
                f.setFolder(newFolder);
                f.setPath(relativePath.resolve(f.getPath()).toString());
                if (StringUtils.hasLength(f.getParentPath())) {
                    f.setParentPath(relativePath.resolve(f.getParentPath()).toString());
                } else {
                    f.setParentPath(relativePath.toString());
                }
                mediaFileRepository.save(f);
            });

            // update cover art
            coverArtRepository.findByFolder(oldFolder).forEach(ca -> {
                ca.setFolder(newFolder);
                ca.setPath(relativePath.resolve(ca.getPath()).toString());
                coverArtRepository.save(ca);
            });
        }
    }

    /**
     * Deletes a music folder. If the music folder is empty, it is deleted. If the music folder has descendants, it is marked as deleted and disabled.
     *
     * @param id Music folder id.
     */
    @Transactional
    public void deleteMusicFolder(Integer id) {

        musicFolderRepository.findByIdAndDeletedFalse(id).ifPresentOrElse(folder -> {
            // if empty folder, just delete
            if (mediaFileRepository.countByFolder(folder) == 0) {
                musicFolderRepository.delete(folder);
                clearMusicFolderCache();
                return;
            }
            Triple<List<MusicFolder>, List<MusicFolder>, List<MusicFolder>> overlaps = getMusicFolderPathOverlaps(folder, getAllMusicFolders(true, true, true));
            // if folder has ancestors, reassign hierarchy to immediate ancestor and true delete
            if (!overlaps.getMiddle().isEmpty()) {
                reassignChildren(folder, overlaps.getMiddle().get(0));
                musicFolderRepository.delete(folder);
            } else {
                // if folder has descendants, ignore. they'll stay under descendant hierarchy
                folder.setDeleted(true);
                folder.setEnabled(false);
                musicFolderRepository.save(folder);
            }
            mediaFileRepository.findByFolderAndPresentTrue(folder).forEach(f -> {
                f.setChildrenLastUpdated(Instant.ofEpochMilli(1));
                f.setPresent(false);
                mediaFileRepository.save(f);
            });
            clearMusicFolderCache();
            clearMediaFileCache();
        }, () -> {
                LOG.warn("Could not delete music folder id {}", id);
            });

    }

    /**
     * Enables a music folder. If the music folder is a podcast folder, all other music folders are disabled.
     *
     * @param id Music folder id. Must be a podcast folder.
     * @return True if the music folder was enabled, false otherwise.
     */
    @Transactional
    public boolean enablePodcastFolder(int id) {
        return musicFolderRepository.findByIdAndTypeAndDeletedFalse(id, Type.PODCAST).map(podcastFolder -> {
            try {
                clearMusicFolderCache();
                musicFolderRepository.findByIdNotAndTypeAndDeletedFalse(id, Type.PODCAST).forEach(f -> {
                    f.setEnabled(false);
                    f.setChanged(Instant.now());
                    musicFolderRepository.save(f);
                });
                podcastFolder.setEnabled(true);
                musicFolderRepository.save(podcastFolder);
                return true;
            } catch (Exception e) {
                LOG.warn("Could not enable podcast music folder id {} ({})", podcastFolder.getId(), podcastFolder.getName(), e);
                return false;
            }
        }).orElse(false);
    }

    /**
     * Deletes all music folders that are marked as deleted.
     */
    @Transactional
    public void expunge() {
        musicFolderRepository.deleteAllByDeletedTrue();
    }

    /**
     * Updates a music folder by info. The id must be set. If the path is changed, the new path must not overlap with any existing music folder.
     *
     * @param info Music folder info.
     */
    @Transactional
    public void updateMusicFolderByInfo(MusicFolderInfo info) {
        if (info.getId() == null) {
            throw new IllegalArgumentException("Music folder id must be set.");
        }
        MusicFolder musicFolder = info.toMusicFolder();
        if (musicFolder != null) {
            musicFolderRepository.findByIdAndDeletedFalse(info.getId())
                .filter(folder -> {
                    if (folder.getPath().equals(musicFolder.getPath())) {
                        return true;
                    } else {
                        Triple<List<MusicFolder>, List<MusicFolder>, List<MusicFolder>> overlaps = getMusicFolderPathOverlaps(musicFolder, getAllMusicFolders(true, true, true).stream().filter(f -> !f.getId().equals(musicFolder.getId())).toList());
                        if (overlaps.getLeft().isEmpty() && overlaps.getMiddle().isEmpty() && overlaps.getRight().isEmpty()) {
                            return true;
                        } else {
                            LOG.warn("Music folder with path {} overlaps with existing music folder path(s) ({}) and can therefore not be updated.", musicFolder.getPath(), logMusicFolderOverlap(overlaps));
                            return false;
                        }
                    }
                })
                .ifPresentOrElse(f -> {
                    f.setName(musicFolder.getName());
                    f.setPath(musicFolder.getPath());
                    f.setType(musicFolder.getType());
                    f.setEnabled(musicFolder.isEnabled());
                    f.setDeleted(musicFolder.isDeleted());
                    musicFolderRepository.save(f);
                    clearMusicFolderCache();
                }, () -> {
                        throw new IllegalArgumentException("Music folder with path " + musicFolder.getPath() + " overlaps with existing music folder path(s) and can therefore not be updated.");
                    });
        }
    }

    public List<MusicFolder> getDeletedMusicFolders() {
        return musicFolderRepository.findByDeleted(true);
    }

    /**
     * @return List of overlaps
     * <ul>
     * <li>List 1: Exact path overlaps (in no order)
     * <li>List 2: Ancestors of the given folder (closest ancestor first: /a/b/c -> [/a/b, /a])
     * <li>List 3: Descendants of the given folder (closest descendant first: /a/b/c -> [/a/b/c/d, /a/b/c/e, /a/b/c/d/f])
     * </ul>
     */
    public static Triple<List<MusicFolder>, List<MusicFolder>, List<MusicFolder>> getMusicFolderPathOverlaps(MusicFolder folder, List<MusicFolder> allFolders) {
        Path absoluteFolderPath = folder.getPath().normalize().toAbsolutePath();
        List<MusicFolder> sameFolders = allFolders.stream().filter(f -> {
            // is same but not itself
            Path fAbsolute = f.getPath().normalize().toAbsolutePath();
            return fAbsolute.equals(absoluteFolderPath) && !f.getId().equals(folder.getId());
        }).collect(toList());
        List<MusicFolder> ancestorFolders = allFolders.stream().filter(f -> {
            // is ancestor
            Path fAbsolute = f.getPath().normalize().toAbsolutePath();
            return absoluteFolderPath.getNameCount() > fAbsolute.getNameCount()
                    && absoluteFolderPath.startsWith(fAbsolute);
        }).sorted(Comparator.comparing(f -> f.getPath().getNameCount(), Comparator.reverseOrder())).collect(toList());
        List<MusicFolder> descendantFolders = allFolders.stream().filter(f -> {
            // is descendant
            Path fAbsolute = f.getPath().normalize().toAbsolutePath();
            return fAbsolute.getNameCount() > absoluteFolderPath.getNameCount()
                    && fAbsolute.startsWith(absoluteFolderPath);
        }).sorted(Comparator.comparing(f -> f.getPath().getNameCount())).collect(toList());

        return Triple.of(sameFolders, ancestorFolders, descendantFolders);
    }

    public static String logMusicFolderOverlap(Triple<List<MusicFolder>, List<MusicFolder>, List<MusicFolder>> overlaps) {
        StringBuilder result = new StringBuilder("SAME: ");
        result.append(overlaps.getLeft().stream().map(f -> f.getName()).collect(joining(",", "[", "]")));
        result.append(", ANCESTOR: ");
        result.append(overlaps.getMiddle().stream().map(f -> f.getName()).collect(joining(",", "[", "]")));
        result.append(", DESCENDANT: ");
        result.append(overlaps.getRight().stream().map(f -> f.getName()).collect(joining(",", "[", "]")));

        return result.toString();
    }

    public void clearMusicFolderCache() {
        cachedMusicFolders = null;
        cachedMusicFoldersPerUser.clear();
    }

    @CacheEvict(cacheNames = { "mediaFilePathCache", "mediaFileIdCache" }, allEntries = true)
    public void clearMediaFileCache() {
        // eviction is done by @CacheEvict
    }

    /**
     * Migrate music folder root paths. Replaces the given oldRoot prefix with newRoot for all
     * registered music folders whose path starts with oldRoot. The comparison is done on the
     * stored path strings, tolerant of separator style (slash vs backslash), so paths recorded
     * on one OS can be migrated while running on another (e.g. rewriting Windows paths such as
     * "e:\music" to "/var/music" after moving the library to a Linux host). When the migration
     * crosses platforms, the folder-relative paths of the media files and cover art in each
     * migrated folder are rewritten to the new platform's separator as well, so existing media
     * (and the play counts, ratings and playlists attached to it) is found again at the new
     * location instead of being rescanned as new files. No filesystem access is performed and
     * the new root is stored exactly as given. Clears caches after update.
     *
     * @param oldRoot Old root path to replace.
     * @param newRoot New root path to use.
     * @return Number of music folders migrated.
     */
    @Transactional
    public int migrateRootPath(String oldRoot, String newRoot) {
        String oldPrefix = trimTrailingSeparators(oldRoot);
        String newPrefix = trimTrailingSeparators(newRoot);
        if (oldPrefix.isEmpty() || newPrefix.isEmpty()) {
            throw new IllegalArgumentException("Old and new root must be provided");
        }

        String oldKey = oldPrefix.replace('\\', '/');
        // Windows paths (drive letter or UNC) are case-insensitive
        boolean ignoreCase = isWindowsStylePath(oldKey);
        // media scanned on Windows recorded relative paths with backslashes, on other platforms with slashes
        char oldSeparator = ignoreCase ? '\\' : '/';
        char newSeparator = isWindowsStylePath(newPrefix.replace('\\', '/')) ? '\\' : '/';

        // the roots come from a request parameter, sanitize them before logging
        String safeOldPrefix = StringUtil.sanitizeForLog(oldPrefix);
        String safeNewPrefix = StringUtil.sanitizeForLog(newPrefix);

        List<MusicFolder> allFolders = musicFolderRepository.findAll();
        LOG.info("Migrating music folder roots {} -> {} ({} folders to check)", safeOldPrefix, safeNewPrefix, allFolders.size());

        int migrated = 0;
        for (MusicFolder folder : allFolders) {
            String stored = folder.getPath().toString();
            if (!isPathPrefix(stored.replace('\\', '/'), oldKey, ignoreCase)) {
                continue;
            }
            String remainder = stored.substring(oldPrefix.length()).replace('/', newSeparator).replace('\\', newSeparator);
            String newPath = newPrefix + remainder;
            if (LOG.isInfoEnabled()) {
                LOG.info("Migrating music folder '{}' (id {}): {} -> {}", StringUtil.sanitizeForLog(folder.getName()), folder.getId(),
                        StringUtil.sanitizeForLog(stored), StringUtil.sanitizeForLog(newPath));
            }
            musicFolderRepository.updatePathById(folder.getId(), newPath, Instant.now());
            if (oldSeparator != newSeparator) {
                LOG.info("Converting path separators of media files in folder '{}' to '{}', this may take a while on large libraries", folder.getName(), newSeparator);
                int mediaFiles = mediaFileRepository.updatePathSeparatorsByFolderId(folder.getId(), String.valueOf(oldSeparator), String.valueOf(newSeparator));
                int coverArts = coverArtRepository.updatePathSeparatorsByFolderId(folder.getId(), String.valueOf(oldSeparator), String.valueOf(newSeparator));
                LOG.info("Converted {} media file paths and {} cover art paths in folder '{}'", mediaFiles, coverArts, folder.getName());
            }
            migrated++;
        }

        if (migrated > 0) {
            clearMusicFolderCache();
            clearMediaFileCache();
        }
        LOG.info("Music folder root migration complete: {} of {} folders migrated from {} to {}", migrated, allFolders.size(), safeOldPrefix, safeNewPrefix);
        return migrated;
    }

    private static String trimTrailingSeparators(String path) {
        String result = path == null ? "" : path.trim();
        while (result.length() > 1 && (result.endsWith("/") || result.endsWith("\\"))) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static boolean isWindowsStylePath(String normalizedPath) {
        return normalizedPath.startsWith("//")
                || (normalizedPath.length() >= 2 && Character.isLetter(normalizedPath.charAt(0)) && normalizedPath.charAt(1) == ':');
    }

    private static boolean isPathPrefix(String path, String prefix, boolean ignoreCase) {
        if (path.length() < prefix.length() || !path.regionMatches(ignoreCase, 0, prefix, 0, prefix.length())) {
            return false;
        }
        return path.length() == prefix.length() || path.charAt(prefix.length()) == '/';
    }

    /**
     * Returns the music folder that contains the given file. If multiple music folders contain the file, the one with the longest path is returned.
     *
     * @param file             File to get music folder for.
     * @param includeDisabled Whether to include disabled folders.
     * @param includeNonExisting Whether to include non-existing folders.
     * @return Music folder that contains the file, or null if no music folder contains the file.
     */
    public Optional<MusicFolder> getMusicFolderForFile(Path file, boolean includeDisabled, boolean includeNonExisting) {
        return getAllMusicFolders(includeDisabled, includeNonExisting).stream()
                .filter(folder -> FileUtil.isFileInFolder(file, folder.getPath()))
                .sorted(Comparator.comparing(folder -> folder.getPath().getNameCount(), Comparator.reverseOrder()))
                .findFirst();
    }

    /**
     * Returns the music folder that contains the given file. If multiple music folders contain the file, the one with the longest path is returned.
     *
     * @param file File to get music folder for.
     * @return Music folder that contains the file, or null if no music folder contains the file.
     */
    public MusicFolder getMusicFolderForFile(Path file) {
        return getMusicFolderForFile(file, false, true).orElse(null);
    }
}
