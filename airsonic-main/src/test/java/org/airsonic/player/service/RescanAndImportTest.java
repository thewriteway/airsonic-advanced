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

 Copyright 2027 (C) Airsonic Authors
 */
package org.airsonic.player.service;

import org.airsonic.player.TestCaseUtils;
import org.airsonic.player.ajax.TagWSController;
import org.airsonic.player.controller.CaptionsController;
import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.User;
import org.airsonic.player.repository.ArtistRepository;
import org.airsonic.player.service.metadata.FFmpegParser;
import org.airsonic.player.service.metadata.JaudiotaggerParser;
import org.airsonic.player.service.metadata.MetaData;
import org.airsonic.player.service.upnp.DispatchingContentDirectory;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jupnp.support.model.BrowseFlag;
import org.jupnp.support.model.BrowseResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What becomes of files on disk: when they change after the first scan, are listed in a playlist, get new tags, or are
 * browsed over DLNA.
 */
@SpringBootTest
class RescanAndImportTest {

    private static final Path RESOURCES = Paths.get("src", "test", "resources");
    private static final Path AUDIO_BOOK = RESOURCES.resolve("MEDIAS/m4baudiobook/m4btest.m4b");
    private static final Path RETAGGED_AUDIO_BOOK = RESOURCES.resolve("metadata/retagged.m4b");
    private static final Path CUE_FOLDER = RESOURCES.resolve("MEDIAS/cueAndFlac");
    private static final Path MP3 = RESOURCES.resolve("MEDIAS/piano.mp3");

    @TempDir
    private static Path home;
    @TempDir
    private Path root;

    @Autowired
    private MediaFolderService mediaFolderService;
    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private MediaScannerService mediaScannerService;
    @Autowired
    private SettingsService settingsService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private PlaylistFileService playlistFileService;
    @Autowired
    private PlaylistService playlistService;
    @Autowired
    private FFmpegParser ffmpegParser;
    @Autowired
    private JaudiotaggerParser jaudiotaggerParser;
    @Autowired
    private TagWSController tagWSController;
    @Autowired
    private CaptionsController captionsController;
    @Autowired
    private DispatchingContentDirectory contentDirectory;
    @Autowired
    private ArtistRepository artistRepository;

    private MusicFolder folder;
    private Integer importedPlaylist;
    private boolean cueIndexing;
    private boolean hideVirtualTracks;
    private String playlistFolder;
    private String dlnaUrl;

    @BeforeAll
    static void setup() {
        System.setProperty("airsonic.home", home.toString());
    }

    @BeforeEach
    void createFolder() {
        cueIndexing = settingsService.getEnableCueIndexing();
        hideVirtualTracks = settingsService.getHideVirtualTracks();
        playlistFolder = settingsService.getPlaylistFolder();
        dlnaUrl = settingsService.getDlnaBaseLANURL();
        settingsService.setEnableCueIndexing(true);
        settingsService.setDlnaBaseLANURL("http://127.0.0.1:4040");
        folder = new MusicFolder(root, "music" + root.getFileName(), MusicFolder.Type.MEDIA, true, Instant.now());
        mediaFolderService.createMusicFolder(folder);
    }

    /** The settings and the database may be shared with other tests. */
    @AfterEach
    void cleanUp() {
        settingsService.setEnableCueIndexing(cueIndexing);
        settingsService.setHideVirtualTracks(hideVirtualTracks);
        settingsService.setPlaylistFolder(playlistFolder);
        settingsService.setDlnaBaseLANURL(dlnaUrl);
        if (importedPlaylist != null) {
            playlistService.deletePlaylist(importedPlaylist);
        }
        mediaFolderService.deleteMusicFolder(folder.getId());
    }

    private Path add(Path source, String name) throws Exception {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.copy(source, file, StandardCopyOption.REPLACE_EXISTING);
    }

    private Path addSong(String name, String artist, String album, String title) throws Exception {
        Path file = add(MP3, name);
        AudioFile audioFile = AudioFileIO.read(file.toFile());
        audioFile.setTag(audioFile.createDefaultTag());
        if (artist != null) {
            audioFile.getTag().setField(FieldKey.ARTIST, artist);
            audioFile.getTag().setField(FieldKey.ALBUM, album);
            audioFile.getTag().setField(FieldKey.TITLE, title);
        }
        audioFile.commit();
        return file;
    }

    private static void changeLater(Path file) throws Exception {
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().plusSeconds(3600)));
    }

    private void scan() {
        TestCaseUtils.execScan(mediaScannerService);
    }

    private MediaFile base(String name) {
        return mediaFileService.getMediaFile(Paths.get(name), folder);
    }

    /** The files and tracks in the directory, as they are in the database. */
    private List<MediaFile> visibleChildren(String directory) {
        return mediaFileService.getChildrenOf(base(directory), true, false, true, true).stream()
                .filter(mediaFileService::showMediaFile)
                .toList();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void newTagsOfAnAudioBookAreFoundByARescan(boolean hideVirtualTracks) throws Exception {
        settingsService.setHideVirtualTracks(hideVirtualTracks);
        Path book = add(AUDIO_BOOK, "book/book.m4b");
        scan();
        List<Integer> ids = visibleChildren("book").stream().map(MediaFile::getId).toList();
        assertThat(ids).hasSize(hideVirtualTracks ? 1 : 2);

        add(RETAGGED_AUDIO_BOOK, "book/book.m4b");
        changeLater(book);
        scan();

        assertThat(visibleChildren("book")).extracting(MediaFile::getAlbumName).containsOnly("retagged");
        // the same rows, so that stars and playlists still refer to them
        assertThat(visibleChildren("book")).extracting(MediaFile::getId).containsExactlyElementsOf(ids);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anAudioBookComesBackWithItsDrive(boolean hideVirtualTracks) throws Exception {
        settingsService.setHideVirtualTracks(hideVirtualTracks);
        add(AUDIO_BOOK, "book/book.m4b");
        scan();
        Path unmounted = root.resolveSibling(root.getFileName() + "-unmounted");
        Files.move(root, unmounted);
        try {
            scan();
        } finally {
            Files.move(unmounted, root);
        }
        scan();

        assertThat(visibleChildren("book")).hasSize(hideVirtualTracks ? 1 : 2).allMatch(MediaFile::isPresent);
    }

    @Test
    void openingAChangedAudioBookKeepsItsChapters() throws Exception {
        settingsService.setHideVirtualTracks(false);
        Path book = add(AUDIO_BOOK, "book/book.m4b");
        scan();
        Integer id = base("book/book.m4b").getId();
        changeLater(book);

        mediaFileService.getMediaFile(id, true);
        assertThat(visibleChildren("book")).hasSize(2);

        scan();
        assertThat(visibleChildren("book")).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void newTagsOfAFileWithACueSheetAreFoundByARescan(boolean openFirst) throws Exception {
        Path flac = add(CUE_FOLDER.resolve("airsonic-test.flac"), "cue/airsonic-test.flac");
        add(CUE_FOLDER.resolve("airsonic-test.cue"), "cue/airsonic-test.cue");
        scan();
        Integer id = base("cue/airsonic-test.flac").getId();
        AudioFile audioFile = AudioFileIO.read(flac.toFile());
        audioFile.getTagOrCreateAndSetDefault().setField(FieldKey.GENRE, "Zydeco");
        audioFile.commit();
        changeLater(flac);

        if (openFirst) {
            mediaFileService.getMediaFile(id, true);
        }
        scan();

        settingsService.setHideVirtualTracks(true);
        assertThat(visibleChildren("cue")).hasSize(1).extracting(MediaFile::getGenre).containsOnly("Zydeco");
        settingsService.setHideVirtualTracks(false);
        assertThat(visibleChildren("cue")).hasSize(2).extracting(MediaFile::getGenre).containsOnly("Zydeco");
    }

    @Test
    void numbersWithATotalAndFullDatesAreRead() {
        for (MetaData metaData : List.of(
                ffmpegParser.getRawMetaData(RESOURCES.resolve("metadata/numbers.m4a")),
                jaudiotaggerParser.getRawMetaData(RESOURCES.resolve("metadata/numbers.flac")))) {
            assertThat(metaData.getTrackNumber()).isEqualTo(3);
            assertThat(metaData.getDiscNumber()).isEqualTo(1);
            assertThat(metaData.getYear()).isEqualTo(2009);
        }
    }

    private List<String> importPlaylist(String file, String entry) throws Exception {
        Files.writeString(root.resolve(file), entry + "\n");
        settingsService.setPlaylistFolder(root.toString());
        playlistFileService.importPlaylists();
        importedPlaylist = playlistService.getAllPlaylists().stream().filter(playlist -> file.equals(playlist.getImportedFrom()))
                .findAny().map(Playlist::getId).orElseThrow();
        return playlistService.getFilesInPlaylist(importedPlaylist).stream()
                .map(song -> song.getPath().replace('\\', '/')).toList();
    }

    @Test
    void aSongIsImportedOnceWhenPlaylistsAreInTheMusicFolder() throws Exception {
        addSong("album/song.mp3", "Artist", "Album", "Song");
        scan();
        assertThat(importPlaylist("list.m3u", "album/song.mp3")).containsExactly("album/song.mp3");
    }

    @Test
    void playlistEntriesAreRelativeToThePlaylist() throws Exception {
        addSong("song.mp3", "Artist", "Other", "Other");
        addSong("album/song.mp3", "Artist", "Album", "Song");
        scan();
        assertThat(importPlaylist("album/list.m3u", "song.mp3")).containsExactly("album/song.mp3");
    }

    @Test
    void playlistEntriesMayStillBeRelativeToThePlaylistFolder() throws Exception {
        addSong("album/song.mp3", "Artist", "Album", "Song");
        Files.createDirectories(root.resolve("lists"));
        scan();
        assertThat(importPlaylist("lists/list.m3u", "album/song.mp3")).containsExactly("album/song.mp3");
    }

    @Test
    void aFileWithACueSheetIsImportedWithoutItsTracks() throws Exception {
        add(CUE_FOLDER.resolve("airsonic-test.flac"), "cue/airsonic-test.flac");
        add(CUE_FOLDER.resolve("airsonic-test.cue"), "cue/airsonic-test.cue");
        scan();
        assertThat(importPlaylist("list.m3u", "cue/airsonic-test.flac")).containsExactly("cue/airsonic-test.flac");
    }

    private void setArtist(Path file, String artist) {
        String username = "tagger" + System.nanoTime();
        User user = new User(username, null);
        user.setRoles(Set.of(User.Role.STREAM, User.Role.COVERART));
        securityService.createUser(user, "secret", "test");
        mediaFolderService.setMusicFoldersForUser(username, List.of(folder.getId()));
        TagWSController.TagData data = new TagWSController.TagData();
        data.setMediaFileId(mediaFileService.getMediaFile(file).getId());
        data.setArtist(artist);
        data.setAlbum("Album");
        data.setTitle("Song");
        assertThat(tagWSController.setTags(() -> username, data)).isEqualTo("UPDATED");
    }

    @Test
    void correctingTheArtistDoesNotKeepTheOldOneAsAlbumArtist() throws Exception {
        Path song = addSong("album/song.mp3", "Misspelt", "Album", "Song");
        scan();

        setArtist(song, "Correct");

        assertThat(AudioFileIO.read(song.toFile()).getTag().getFirst(FieldKey.ALBUM_ARTIST)).isEmpty();
        assertThat(mediaFileService.getMediaFile(song).getArtist()).isEqualTo("Correct");
        assertThat(mediaFileService.getMediaFile(song).getAlbumArtist()).isEqualTo("Correct");
    }

    @Test
    void editingTagsKeepsTheAlbumArtistOfTheFile() throws Exception {
        Path song = addSong("album/song.mp3", "Singer", "Album", "Song");
        AudioFile audioFile = AudioFileIO.read(song.toFile());
        audioFile.getTag().setField(FieldKey.ALBUM_ARTIST, "Various");
        audioFile.commit();
        scan();

        setArtist(song, "Other Singer");

        assertThat(mediaFileService.getMediaFile(song).getAlbumArtist()).isEqualTo("Various");
    }

    @Test
    void subtitlesMayHaveAnUppercaseExtension() throws Exception {
        Path video = add(MP3, "video/movie.mp4");
        Files.writeString(root.resolve("video/movie.SRT"), "1\n");
        List<CaptionsController.CaptionInfo> captions = captionsController.listCaptions(mediaFileService.getMediaFile(video), "/");
        assertThat(captions).extracting(CaptionsController.CaptionInfo::getFormat).containsExactly("srt");
    }

    @Test
    void dlnaReturnsAllThatIsLeftForACountOfZero() throws Exception {
        addSong("album/1.mp3", "Artist", "Album", "First Dlnasong");
        addSong("album/2.mp3", "Artist", "Album", "Second Dlnasong");
        scan();

        BrowseResult browsed = contentDirectory.browse("folder-" + base("album").getId(), BrowseFlag.DIRECT_CHILDREN, "*", 1, 0, null);
        assertThat(browsed.getCountLong()).isEqualTo(1);

        String criteria = "upnp:class derivedfrom \"object.item.audioItem\" and dc:title contains \"Dlnasong\"";
        assertThat(contentDirectory.search("0", criteria, "*", 0, 0, null).getCountLong()).isEqualTo(2);
        assertThat(contentDirectory.search("0", criteria, "*", 1, 0, null).getCountLong()).isEqualTo(1);
        assertThat(contentDirectory.search("0", criteria, "*", 0, 1, null).getCountLong()).isEqualTo(1);
    }

    @Test
    void dlnaShowsOnlyTheArtistsSongsForAllAlbums() throws Exception {
        addSong("first/song.mp3", "Dlna Artist", "First", "One");
        addSong("second/song.mp3", "Dlna Artist", "Second", "Two");
        addSong("untagged.mp3", null, null, null);
        scan();
        int artistId = artistRepository.findByName("Dlna Artist").orElseThrow().getId();

        BrowseResult result = contentDirectory.browse("album-allByArtist_" + artistId, BrowseFlag.DIRECT_CHILDREN, "*", 0, 0, null);

        assertThat(result.getCountLong()).isEqualTo(2);
        assertThat(result.getResult()).contains("One", "Two").doesNotContain("untagged");
    }
}
