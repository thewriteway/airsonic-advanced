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

import org.airsonic.player.command.UserSettingsCommand;
import org.airsonic.player.domain.*;
import org.airsonic.player.domain.Bookmark;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.PlayQueue;
import org.airsonic.player.domain.User;
import org.airsonic.player.i18n.LocaleResolver;
import org.airsonic.player.service.*;
import org.airsonic.player.service.metadata.MetaData;
import org.airsonic.player.service.metadata.Track;
import org.airsonic.player.service.podcast.PodcastDownloadClient;
import org.airsonic.player.service.search.IndexType;
import org.airsonic.player.util.NetworkUtil;
import org.airsonic.player.util.StringUtil;
import org.airsonic.player.util.Util;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.acls.model.NotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestUtils;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.context.request.ServletWebRequest;
import org.subsonic.restapi.*;
import org.subsonic.restapi.Lyrics;
import org.subsonic.restapi.PodcastStatus;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import javax.xml.datatype.XMLGregorianCalendar;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.Map.Entry;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.airsonic.player.security.RESTRequestParameterProcessingFilter.decrypt;
import static org.springframework.web.bind.ServletRequestUtils.*;

/**
 * Multi-controller used for the REST API.
 * <p/>
 * For documentation, please refer to api.jsp.
 * <p/>
 * Note: Exceptions thrown from the methods are intercepted by RESTFilter.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping(value = "/rest", method = {RequestMethod.GET, RequestMethod.POST})
public class SubsonicRESTController {

    private static final Logger LOG = LoggerFactory.getLogger(SubsonicRESTController.class);

    @Autowired
    private SettingsService settingsService;
    @Autowired
    private SecurityService securityService;
    @Autowired
    private PlayerService playerService;
    @Autowired
    private MediaFileService mediaFileService;
    @Autowired
    private LastFmService lastFmService;
    @Autowired
    private MusicIndexService musicIndexService;
    @Autowired
    private DownloadController downloadController;
    @Autowired
    private CoverArtController coverArtController;
    @Autowired
    private AvatarController avatarController;
    @Autowired
    private UserSettingsController userSettingsController;
    @Autowired
    private StatusService statusService;
    @Autowired
    private StreamController streamController;
    @Autowired
    private HLSController hlsController;
    @Autowired
    private CaptionsController captionsController;
    @Autowired
    private ShareService shareService;
    @Autowired
    private PlaylistService playlistService;
    @Autowired
    private LyricsService lyricsService;
    @Autowired
    private PlayQueueService playQueueService;
    @Autowired
    private JukeboxService jukeboxService;
    @Autowired
    private AudioScrobblerService audioScrobblerService;
    @Autowired
    private PodcastPersistenceService podcastPersistenceService;
    @Autowired
    private PodcastManagementService podcastManagementService;
    @Autowired
    private PodcastDownloadClient podcastDownloadClient;
    @Autowired
    private RatingService ratingService;
    @Autowired
    private SearchService searchService;
    @Autowired
    private ArtistService artistService;
    @Autowired
    private AlbumService albumService;
    @Autowired
    private BookmarkService bookmarkService;
    @Autowired
    private MediaScannerService mediaScannerService;
    @Autowired
    private MediaFolderService mediaFolderService;
    @Autowired
    private LocaleResolver localeResolver;
    @Autowired
    private UserService userService;
    @Autowired
    private PersonalSettingsService personalSettingsService;
    @Autowired
    private InternetRadioService internetRadioService;
    @Autowired
    private LibraryStatusService libraryStatusService;
    @Autowired
    private JaxbContentService jaxbContentService;


    private final JAXBWriter jaxbWriter = new JAXBWriter();

    private static final String NO_LONGER_SUPPORTED = "No longer supported";
    private static final String ACCESS_DENIED = "Access denied";
    private static final String DESCRIPTION_PARAMETER = "description";
    private static final String MEDIA_FILE_NOT_FOUND = "Media file not found: ";
    private static final String ADMINISTRATE_PODCASTS = "administrate podcasts";

    /**
     * Upper bound for any per-request count on the search endpoints, and for offsets on the
     * Lucene-scored paths. Scored queries flow to {@code SearchServiceImpl} as
     * {@code searcher.search(query, offset + count)}, which makes Lucene pre-allocate a
     * {@code TopDocs} collector sized to {@code offset + count} before collecting any document: an
     * authenticated client passing {@code songCount=2147483647} could exhaust the heap, and an
     * abusive {@code offset} could overflow {@code offset + count} to a negative. Clamping both to
     * this ceiling bounds the allocation to {@code 2 * MAX_SEARCH_COUNT} and removes the overflow.
     * <p>
     * The search3 empty-query branch is different: it enumerates the database through
     * {@code OffsetBasedPageRequest} (an SQL OFFSET, no allocation scales with it), so a deep
     * offset is legitimate pagination there. Clamping it would make every page beyond the first
     * 500 entries return the same slice and stall full-library syncs, so enumeration offsets are
     * only floored at zero.
     * <p>
     * The value matches the getAlbumList / getAlbumList2 size ceiling.
     */
    static final int MAX_SEARCH_COUNT = 500;

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public void handleMissingRequestParam(HttpServletRequest request,
                                          HttpServletResponse response,
                                          MissingServletRequestParameterException exception) {
        error(request, response, ErrorCode.MISSING_PARAMETER, "Required param (" + exception.getParameterName() + ") is missing");
    }

    @RequestMapping({"/ping", "/ping.view"})
    public void ping(HttpServletRequest request, HttpServletResponse response) {
        Response res = createResponse();
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getOpenSubsonicExtensions", "/getOpenSubsonicExtensions.view"})
    public void getOpenSubsonicExtensions(HttpServletRequest request, HttpServletResponse response) {
        OpenSubsonicExtensions container = new OpenSubsonicExtensions();
        container.getOpenSubsonicExtension().addAll(OPENSUBSONIC_EXTENSIONS);
        Response res = createResponse();
        res.setOpenSubsonicExtensions(container);
        jaxbWriter.writeResponse(request, response, res);
    }

    private static final List<OpenSubsonicExtension> OPENSUBSONIC_EXTENSIONS = buildExtensionList();

    private static List<OpenSubsonicExtension> buildExtensionList() {
        return List.of(
            buildExtension("formPost", 1)
        );
    }

    private static OpenSubsonicExtension buildExtension(String name, int... versions) {
        OpenSubsonicExtension ext = new OpenSubsonicExtension();
        ext.setName(name);
        for (int v : versions) {
            ext.getVersions().add(v);
        }
        return ext;
    }


    /**
     * CAUTION : this method is required by mobile applications and must not be removed.
     */
    @RequestMapping({"/getLicense", "/getLicense.view"})
    public void getLicense(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        License license = new License();

        license.setEmail("airsonic@github.com");
        license.setValid(true);
        XMLGregorianCalendar farFuture = jaxbWriter.convertDate(Instant.now().plus(ChronoUnit.YEARS.getDuration().multipliedBy(100)));
        license.setLicenseExpires(farFuture);
        license.setTrialExpires(farFuture);

        Response res = createResponse();
        res.setLicense(license);
        jaxbWriter.writeResponse(request, response, res);
    }


    @RequestMapping({"/getMusicFolders", "/getMusicFolders.view"})
    public void getMusicFolders(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);

        MusicFolders musicFolders = new MusicFolders();
        String username = securityService.getCurrentUsername(request);
        for (org.airsonic.player.domain.MusicFolder musicFolder : mediaFolderService.getMusicFoldersForUser(username)) {
            org.subsonic.restapi.MusicFolder mf = new org.subsonic.restapi.MusicFolder();
            mf.setId(musicFolder.getId());
            mf.setName(musicFolder.getName());
            musicFolders.getMusicFolder().add(mf);
        }
        Response res = createResponse();
        res.setMusicFolders(musicFolders);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getIndexes", "/getIndexes.view"})
    public void getIndexes(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        Response res = createResponse();
        String username = securityService.getCurrentUser(request).getUsername();
        Integer musicFolderId = getIntParameter(request, "musicFolderId");

        long ifModifiedSince = getLongParameter(request, "ifModifiedSince", 0L);
        long lastModified = libraryStatusService.getLastModified(username, musicFolderId);

        if (lastModified <= ifModifiedSince) {
            jaxbWriter.writeResponse(request, response, res);
            return;
        }

        Indexes indexes = new Indexes();
        indexes.setLastModified(lastModified);
        indexes.setIgnoredArticles(settingsService.getIgnoredArticles());

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        if (musicFolderId != null) {
            for (org.airsonic.player.domain.MusicFolder musicFolder : musicFolders) {
                if (musicFolderId.equals(musicFolder.getId())) {
                    musicFolders = Collections.singletonList(musicFolder);
                    break;
                }
            }
        }

        addAllIfAny(indexes::getShortcut, jaxbContentService.createJaxbArtists(musicIndexService.getShortcuts(musicFolders), username));

        MusicFolderContent musicFolderContent = musicIndexService.getMusicFolderContent(musicFolders, false);
        // the index spans the whole library, so load all of the user's stars and ratings in one query each
        // rather than querying per artist directory
        Map<Integer, Instant> starredDates = mediaFileService.getMediaFileStarredDates(username);
        Map<Integer, Integer> userRatings = ratingService.getRatingsForUser(username);
        Map<Integer, Double> averageRatings = ratingService.getAverageRatings();

        // the artist list limit only shortens this list: every folder can still be opened by id
        Map<MusicIndex, List<MusicIndex.SortableArtistWithMediaFiles>> indexedArtists =
                limitIndex(musicFolderContent.getIndexedArtists(), settingsService.getRestArtistLimit());
        for (Map.Entry<MusicIndex, List<MusicIndex.SortableArtistWithMediaFiles>> entry : indexedArtists.entrySet()) {
            Index index = new Index();
            indexes.getIndex().add(index);
            index.setName(entry.getKey().getIndex());

            for (MusicIndex.SortableArtistWithMediaFiles artist : entry.getValue()) {
                for (MediaFile mediaFile : artist.getMediaFiles()) {
                    if (mediaFile.isDirectory()) {
                        Instant starredDate = starredDates.get(mediaFile.getId());
                        org.subsonic.restapi.Artist a = new org.subsonic.restapi.Artist();
                        index.getArtist().add(a);
                        a.setId(String.valueOf(mediaFile.getId()));
                        a.setName(artist.getName());
                        a.setStarred(jaxbWriter.convertDate(starredDate));

                        if (mediaFile.isAlbum()) {
                            a.setAverageRating(averageRatings.get(mediaFile.getId()));
                            a.setUserRating(userRatings.get(mediaFile.getId()));
                        }
                    }
                }
            }
        }

        // Add children
        Player player = playerService.getPlayer(request, response, username);

        addAllIfAny(indexes::getChild, jaxbContentService.createJaxbChildren(player, musicFolderContent.getSingleSongs(), username));

        res.setIndexes(indexes);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getGenres", "/getGenres.view"})
    public void getGenres(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        org.subsonic.restapi.Genres genres = new org.subsonic.restapi.Genres();

        for (org.airsonic.player.domain.Genre genre : mediaFileService.getGenres(false)) {
            org.subsonic.restapi.Genre g = new org.subsonic.restapi.Genre();
            genres.getGenre().add(g);
            g.setContent(genre.getName());
            g.setAlbumCount(genre.getAlbumCount());
            g.setSongCount(genre.getSongCount());
        }
        Response res = createResponse();
        res.setGenres(genres);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getSongsByGenre", "/getSongsByGenre.view"})
    public void getSongsByGenre(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        Songs songs = new Songs();

        String genre = getRequiredStringParameter(request, "genre");
        int offset = getIntParameter(request, "offset", 0);
        int count = getIntParameter(request, "count", 10);
        count = Math.clamp(count, 0, 500);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        addAllIfAny(songs::getSong, jaxbContentService.createJaxbChildren(player, mediaFileService.getSongsByGenre(offset, count, genre, musicFolders), username));
        Response res = createResponse();
        res.setSongsByGenre(songs);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getArtists", "/getArtists.view"})
    public void getArtists(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);

        ArtistsID3 result = new ArtistsID3();
        result.setIgnoredArticles(settingsService.getIgnoredArticles());
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        List<org.airsonic.player.domain.Artist> artists = artistService.getAlphabeticalArtists(musicFolders);
        Map<MusicIndex, List<MusicIndex.SortableArtistWithArtist>> indexedArtists =
                limitIndex(musicIndexService.getIndexedArtists(artists), settingsService.getRestArtistLimit());
        java.util.function.Function<org.airsonic.player.domain.Artist, ArtistID3> toJaxbArtist = indexedArtists.isEmpty()
                ? null : jaxbContentService.createJaxbArtistConverter(username);
        for (Map.Entry<MusicIndex, List<MusicIndex.SortableArtistWithArtist>> entry : indexedArtists.entrySet()) {
            IndexID3 index = new IndexID3();
            result.getIndex().add(index);
            index.setName(entry.getKey().getIndex());
            for (MusicIndex.SortableArtistWithArtist sortableArtist : entry.getValue()) {
                index.getArtist().add(toJaxbArtist.apply(sortableArtist.getArtist()));
            }
        }

        Response res = createResponse();
        res.setArtists(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getSimilarSongs", "/getSimilarSongs.view"})
    public void getSimilarSongs(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);

        int id = getRequiredIntParameter(request, "id");
        int count = getIntParameter(request, "count", 50);
        // count sizes a random-songs query page for the artist and each of up to 100 similar artists
        count = Math.clamp(count, 0, 500);

        SimilarSongs result = new SimilarSongs();

        MediaFile mediaFile = mediaFileService.getMediaFile(id);
        if (mediaFile == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Media file not found.");
            return;
        }
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        List<MediaFile> similarSongs = lastFmService.getSimilarSongsByMediaFile(mediaFile, count, musicFolders);
        Player player = playerService.getPlayer(request, response, username);
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, similarSongs, username));

        Response res = createResponse();
        res.setSimilarSongs(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getSimilarSongs2", "/getSimilarSongs2.view"})
    public void getSimilarSongs2(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);

        int id = getRequiredIntParameter(request, "id");
        int count = getIntParameter(request, "count", 50);
        // the work is bounded downstream, but a negative count crashes the final subList
        count = Math.clamp(count, 0, 500);

        SimilarSongs2 result = new SimilarSongs2();

        org.airsonic.player.domain.Artist artist = artistService.getArtist(id);
        if (artist == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Artist not found.");
            return;
        }

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        List<MediaFile> similarSongs = lastFmService.getSimilarSongs(artist, count, musicFolders);
        Player player = playerService.getPlayer(request, response, username);
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, similarSongs, username));

        Response res = createResponse();
        res.setSimilarSongs2(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getTopSongs", "/getTopSongs.view"})
    public void getTopSongs(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);

        String artist = getRequiredStringParameter(request, "artist");
        int count = getIntParameter(request, "count", 50);

        TopSongs result = new TopSongs();

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        List<MediaFile> topSongs = lastFmService.getTopSongs(artist, count, musicFolders);
        Player player = playerService.getPlayer(request, response, username);
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, topSongs, username));

        Response res = createResponse();
        res.setTopSongs(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getArtistInfo", "/getArtistInfo.view"})
    public void getArtistInfo(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);

        int id = getRequiredIntParameter(request, "id");
        int count = getIntParameter(request, "count", 20);
        boolean includeNotPresent = ServletRequestUtils.getBooleanParameter(request, "includeNotPresent", false);

        ArtistInfo result = new ArtistInfo();

        MediaFile mediaFile = mediaFileService.getMediaFile(id);
        if (mediaFile == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Media file not found.");
            return;
        }
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        List<MediaFile> similarArtists = lastFmService.getSimilarArtistsByMediaFile(mediaFile, count, includeNotPresent, musicFolders);
        addAllIfAny(result::getSimilarArtist, jaxbContentService.createJaxbArtists(similarArtists, username));
        ArtistBio artistBio = lastFmService.getArtistBioByMediaFile(mediaFile, localeResolver.resolveLocale(request));
        if (artistBio != null) {
            result.setBiography(artistBio.getBiography());
            result.setMusicBrainzId(artistBio.getMusicBrainzId());
            result.setLastFmUrl(artistBio.getLastFmUrl());
        }
        // extract base url
        String baseUrl = NetworkUtil.getBaseUrl(request);
        result.setSmallImageUrl(artistService.getArtistImageUrlByMediaFile(baseUrl, mediaFile, 34, username));
        result.setMediumImageUrl(artistService.getArtistImageUrlByMediaFile(baseUrl, mediaFile, 64, username));
        result.setLargeImageUrl(artistService.getArtistImageUrlByMediaFile(baseUrl, mediaFile, 300, username));

        Response res = createResponse();
        res.setArtistInfo(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getArtistInfo2", "/getArtistInfo2.view"})
    public void getArtistInfo2(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);

        int id = getRequiredIntParameter(request, "id");
        int count = getIntParameter(request, "count", 20);
        boolean includeNotPresent = ServletRequestUtils.getBooleanParameter(request, "includeNotPresent", false);

        ArtistInfo2 result = new ArtistInfo2();

        org.airsonic.player.domain.Artist artist = artistService.getArtist(id);
        if (artist == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Artist not found.");
            return;
        }

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        List<org.airsonic.player.domain.Artist> similarArtists = lastFmService.getSimilarArtists(artist, count, includeNotPresent, musicFolders);
        addAllIfAny(result::getSimilarArtist, jaxbContentService.createJaxbArtistsID3(similarArtists, username));
        ArtistBio artistBio = lastFmService.getArtistBio(artist, localeResolver.resolveLocale(request));
        if (artistBio != null) {
            result.setBiography(artistBio.getBiography());
            result.setMusicBrainzId(artistBio.getMusicBrainzId());
            result.setLastFmUrl(artistBio.getLastFmUrl());
        }
        String baseUrl = NetworkUtil.getBaseUrl(request);
        result.setSmallImageUrl(artistService.getArtistImageURL(baseUrl, artist.getName(), 34, username));
        result.setMediumImageUrl(artistService.getArtistImageURL(baseUrl, artist.getName(), 64, username));
        result.setLargeImageUrl(artistService.getArtistImageURL(baseUrl, artist.getName(), 300, username));
        Response res = createResponse();
        res.setArtistInfo2(result);
        jaxbWriter.writeResponse(request, response, res);
    }




    @RequestMapping({"/getArtist", "/getArtist.view"})
    public void getArtist(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        String username = securityService.getCurrentUsername(request);
        int id = getRequiredIntParameter(request, "id");
        org.airsonic.player.domain.Artist artist = artistService.getArtist(id);
        if (artist == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Artist not found.");
            return;
        }

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);
        ArtistWithAlbumsID3 result = jaxbContentService.createJaxbArtist(new ArtistWithAlbumsID3(), artist, username);
        addAllIfAny(result::getAlbum, jaxbContentService.createJaxbAlbums(
                albumService.getAlbumsByArtist(artist.getName(), musicFolders), username));

        Response res = createResponse();
        res.setArtist(result);
        jaxbWriter.writeResponse(request, response, res);
    }


    @RequestMapping({"/getAlbum", "/getAlbum.view"})
    public void getAlbum(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int id = getRequiredIntParameter(request, "id");
        Album album = albumService.getAlbum(id);
        if (album == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Album not found.");
            return;
        }

        // the songs of an album may be spread over several music folders
        List<MediaFile> songs = mediaFileService.getSongsForAlbum(album.getArtist(), album.getName()).stream()
                .filter(song -> securityService.isFolderAccessAllowed(song, username))
                .toList();
        if (songs.isEmpty() && album.getFolder() != null && mediaFolderService.getMusicFoldersForUser(username).stream()
                .noneMatch(folder -> folder.getId().equals(album.getFolder().getId()))) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, ACCESS_DENIED);
            return;
        }

        AlbumWithSongsID3 result = jaxbContentService.createJaxbAlbum(new AlbumWithSongsID3(), album, username);
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, songs, username));

        Response res = createResponse();
        res.setAlbum(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getSong", "/getSong.view"})
    public void getSong(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int id = getRequiredIntParameter(request, "id");
        MediaFile song = mediaFileService.getMediaFile(id);
        if (song == null || song.isDirectory()) {
            error(request, response, ErrorCode.NOT_FOUND, "Song not found.");
            return;
        }
        if (!securityService.isFolderAccessAllowed(song, username)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, ACCESS_DENIED);
            return;
        }

        Response res = createResponse();
        res.setSong(jaxbContentService.createJaxbChild(player, song, username));
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getMusicDirectory", "/getMusicDirectory.view"})
    public void getMusicDirectory(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int id = getRequiredIntParameter(request, "id");
        MediaFile dir = mediaFileService.getMediaFile(id);
        if (dir == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Directory not found");
            return;
        }
        if (!securityService.isFolderAccessAllowed(dir, username)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, ACCESS_DENIED);
            return;
        }

        MediaFile parent = mediaFileService.getParentOf(dir);
        Directory directory = new Directory();
        directory.setId(String.valueOf(id));
        try {
            if (Objects.nonNull(parent) && !mediaFileService.isRoot(parent)) {
                directory.setParent(String.valueOf(parent.getId()));
            }
        } catch (SecurityException x) {
            // Ignored.
        }
        directory.setName(dir.getName());
        directory.setStarred(jaxbWriter.convertDate(mediaFileService.getMediaFileStarredDate(dir, username)));
        directory.setPlayCount((long) dir.getPlayCount());

        if (dir.isAlbum()) {
            directory.setAverageRating(ratingService.getAverageRating(dir));
            directory.setUserRating(ratingService.getRatingForUser(username, dir));
        }

        addAllIfAny(directory::getChild, jaxbContentService.createJaxbChildren(player, mediaFileService.getVisibleChildrenOf(dir, true, true), username));

        Response res = createResponse();
        res.setDirectory(directory);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/search", "/search.view"})
    public void search(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        String any = request.getParameter("any");
        String artist = request.getParameter("artist");
        String album = request.getParameter("album");
        String title = request.getParameter("title");

        StringBuilder query = new StringBuilder();
        if (any != null) {
            query.append(any).append(" ");
        }
        if (artist != null) {
            query.append(artist).append(" ");
        }
        if (album != null) {
            query.append(album).append(" ");
        }
        if (title != null) {
            query.append(title);
        }

        SearchCriteria criteria = new SearchCriteria();
        criteria.setQuery(query.toString().trim());
        criteria.setCount(clampSearchCount(getIntParameter(request, "count", 20)));
        criteria.setOffset(clampSearchCount(getIntParameter(request, "offset", 0)));
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);

        org.airsonic.player.domain.SearchResult result = searchService.search(criteria, musicFolders, IndexType.SONG);
        org.subsonic.restapi.SearchResult searchResult = new org.subsonic.restapi.SearchResult();
        searchResult.setOffset(result.getOffset());
        searchResult.setTotalHits(result.getTotalHits());

        addAllIfAny(searchResult::getMatch, jaxbContentService.createJaxbChildren(player, result.getMediaFiles(), username));
        Response res = createResponse();
        res.setSearchResult(searchResult);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/search2", "/search2.view"})
    public void search2(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        SearchResult2 searchResult = new SearchResult2();

        String query = request.getParameter("query");
        SearchCriteria criteria = new SearchCriteria();
        criteria.setQuery(StringUtils.trimToEmpty(query));
        criteria.setCount(clampSearchCount(getIntParameter(request, "artistCount", 20)));
        criteria.setOffset(clampSearchCount(getIntParameter(request, "artistOffset", 0)));
        org.airsonic.player.domain.SearchResult artists = searchService.search(criteria, musicFolders, IndexType.ARTIST);
        addAllIfAny(searchResult::getArtist, jaxbContentService.createJaxbArtists(artists.getMediaFiles(), username));

        criteria.setCount(clampSearchCount(getIntParameter(request, "albumCount", 20)));
        criteria.setOffset(clampSearchCount(getIntParameter(request, "albumOffset", 0)));
        org.airsonic.player.domain.SearchResult albums = searchService.search(criteria, musicFolders, IndexType.ALBUM);
        addAllIfAny(searchResult::getAlbum, jaxbContentService.createJaxbChildren(player, albums.getMediaFiles(), username));

        criteria.setCount(clampSearchCount(getIntParameter(request, "songCount", 20)));
        criteria.setOffset(clampSearchCount(getIntParameter(request, "songOffset", 0)));
        org.airsonic.player.domain.SearchResult songs = searchService.search(criteria, musicFolders, IndexType.SONG);
        addAllIfAny(searchResult::getSong, jaxbContentService.createJaxbChildren(player, songs.getMediaFiles(), username));

        Response res = createResponse();
        res.setSearchResult2(searchResult);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/search3", "/search3.view"})
    public void search3(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        SearchResult3 searchResult = new SearchResult3();

        String query = request.getParameter("query");
        // replace empty string with null
        query = "\"\"".equals(query) ? null : query;
        int songCount = clampSearchCount(getIntParameter(request, "songCount", 20));
        int songOffset = getIntParameter(request, "songOffset", 0);
        int albumCount = clampSearchCount(getIntParameter(request, "albumCount", 20));
        int albumOffset = getIntParameter(request, "albumOffset", 0);
        int artistCount = clampSearchCount(getIntParameter(request, "artistCount", 20));
        int artistOffset = getIntParameter(request, "artistOffset", 0);
        if (StringUtils.isEmpty(query)) {
            // listing the whole library (client sync): honour the API list limits. Searches by name are not limited.
            artistCount = limitPageSize(artistOffset, artistCount, settingsService.getRestArtistLimit());
            albumCount = limitPageSize(albumOffset, albumCount, settingsService.getRestAlbumLimit());
            if (artistCount > 0) {
                addAllIfAny(searchResult::getArtist, jaxbContentService.createJaxbArtistsID3(
                        artistService.getArtists(musicFolders, artistCount, enumerationOffset(artistOffset)), username));
            }
            if (albumCount > 0) {
                addAllIfAny(searchResult::getAlbum, jaxbContentService.createJaxbAlbums(
                        albumService.getAlbums(musicFolders, albumCount, enumerationOffset(albumOffset)), username));
            }
            if (songCount > 0) {
                addAllIfAny(searchResult::getSong, jaxbContentService.createJaxbChildren(player,
                        mediaFileService.getSongs(musicFolders, songCount, enumerationOffset(songOffset)), username));
            }
        } else {
            SearchCriteria criteria = new SearchCriteria();
            criteria.setQuery(StringUtils.trimToEmpty(query));
            criteria.setCount(artistCount);
            criteria.setOffset(clampSearchCount(artistOffset));
            org.airsonic.player.domain.SearchResult result = searchService.search(criteria, musicFolders, IndexType.ARTIST_ID3);
            addAllIfAny(searchResult::getArtist, jaxbContentService.createJaxbArtistsID3(result.getArtists(), username));

            criteria.setCount(albumCount);
            criteria.setOffset(clampSearchCount(albumOffset));
            result = searchService.search(criteria, musicFolders, IndexType.ALBUM_ID3);
            addAllIfAny(searchResult::getAlbum, jaxbContentService.createJaxbAlbums(result.getAlbums(), username));

            criteria.setCount(songCount);
            criteria.setOffset(clampSearchCount(songOffset));
            result = searchService.search(criteria, musicFolders, IndexType.SONG);
            addAllIfAny(searchResult::getSong, jaxbContentService.createJaxbChildren(player, result.getMediaFiles(), username));
        }

        Response res = createResponse();
        res.setSearchResult3(searchResult);
        jaxbWriter.writeResponse(request, response, res);
    }

    /**
     * Bounds a search count or offset to {@code [0, MAX_SEARCH_COUNT]}. Silent: a client requesting
     * more simply receives {@code MAX_SEARCH_COUNT} back rather than an error. The floor also
     * normalises a negative value, which {@code getIntParameter} passes through unchanged.
     */
    static int clampSearchCount(int value) {
        return Math.clamp(value, 0, MAX_SEARCH_COUNT);
    }

    /**
     * Bounds an offset for the search3 empty-query database enumeration: non-negative only, no
     * upper ceiling. The offset feeds {@code OffsetBasedPageRequest} as an SQL OFFSET, so any
     * depth is safe and deep values are required for full-library pagination.
     */
    static int enumerationOffset(int value) {
        return Math.max(0, value);
    }

    /**
     * Adds the entries to the list the getter returns, but only if there are any: the JAXB getter creates an
     * empty list on first call, which would then be written as an empty array instead of being left out.
     */
    private static <T> void addAllIfAny(Supplier<List<T>> list, List<? extends T> entries) {
        if (!entries.isEmpty()) {
            list.get().addAll(entries);
        }
    }

    /**
     * Shrinks a page so that it ends within the first {@code limit} entries of a list (the API list limits in
     * the advanced settings), so a client paging through the list stops at the limit.
     *
     * @param limit zero for no limit
     * @return the page size to fetch, zero if the page starts at or beyond the limit
     */
    static int limitPageSize(int offset, int size, int limit) {
        if (limit <= 0) {
            return size;
        }
        int remaining = Math.max(0, limit - Math.max(0, offset));
        return Math.clamp(size, 0, remaining);
    }

    /**
     * Keeps the first {@code limit} artists of an alphabetical index, dropping index letters left empty.
     *
     * @param limit zero for no limit
     */
    static <K, V> Map<K, List<V>> limitIndex(SortedMap<K, List<V>> index, int limit) {
        if (limit <= 0) {
            return index;
        }
        Map<K, List<V>> result = new LinkedHashMap<>();
        int remaining = limit;
        for (Map.Entry<K, List<V>> entry : index.entrySet()) {
            if (remaining <= 0) {
                break;
            }
            List<V> artists = entry.getValue();
            if (artists.size() > remaining) {
                artists = artists.subList(0, remaining);
            }
            result.put(entry.getKey(), artists);
            remaining -= artists.size();
        }
        return result;
    }

    @RequestMapping({"/getPlaylists", "/getPlaylists.view"})
    public void getPlaylists(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);

        org.airsonic.player.domain.User user = securityService.getCurrentUser(request);
        String authenticatedUsername = user.getUsername();
        String requestedUsername = request.getParameter("username");

        if (requestedUsername == null) {
            requestedUsername = authenticatedUsername;
        } else if (!user.isAdminRole()) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, authenticatedUsername + " is not authorized to get playlists for " + requestedUsername);
            return;
        }

        Playlists result = new Playlists();

        for (org.airsonic.player.domain.Playlist playlist : playlistService.getReadablePlaylistsForUser(requestedUsername)) {
            result.getPlaylist().add(jaxbContentService.createJaxbPlaylist(new org.subsonic.restapi.Playlist(), playlist));
        }

        Response res = createResponse();
        res.setPlaylists(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getPlaylist", "/getPlaylist.view"})
    public void getPlaylist(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int id = getRequiredIntParameter(request, "id");

        org.airsonic.player.domain.Playlist playlist = playlistService.getPlaylist(id);
        if (playlist == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Playlist not found: " + id);
            return;
        }
        if (!playlistService.isReadAllowed(playlist, username)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "Permission denied for playlist " + id);
            return;
        }
        PlaylistWithSongs result = jaxbContentService.createJaxbPlaylist(new PlaylistWithSongs(), playlist);
        List<MediaFile> playlistFiles = playlistService.getFilesInPlaylist(id).stream()
                .filter(mediaFile -> securityService.isFolderAccessAllowed(mediaFile, username))
                .toList();
        addAllIfAny(result::getEntry, jaxbContentService.createJaxbChildren(player, playlistFiles, username));

        Response res = createResponse();
        res.setPlaylist(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/jukeboxControl", "/jukeboxControl.view"})
    public void jukeboxControl(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request, true);

        org.airsonic.player.domain.User user = requireRole(request, response, org.airsonic.player.domain.User::isJukeboxRole, "use jukebox");
        if (user == null) {
            return;
        }

        Player player = playerService.getPlayer(request, response, user.getUsername());

        boolean returnPlaylist = false;
        String action = getRequiredStringParameter(request, "action");

        switch (action) {
            case "start":
                playQueueService.start(player);
                break;
            case "stop":
                playQueueService.stop(player);
                break;
            case "skip":
                int index = getRequiredIntParameter(request, "index");
                long offset = getLongParameter(request, "offset", 0) * 1000;
                playQueueService.skip(player, index, offset);
                break;
            case "add":
                int[] ids = getIntParameters(request, "id");
                playQueueService.add(player, Arrays.stream(ids).boxed().toList(), null, true, true);
                break;
            case "set":
                ids = getIntParameters(request, "id");
                playQueueService.reset(player, Arrays.stream(ids).boxed().toList(), true);
                break;
            case "clear":
                playQueueService.clear(player);
                break;
            case "remove":
                index = getRequiredIntParameter(request, "index");
                playQueueService.remove(player, Arrays.asList(index));
                break;
            case "shuffle":
                playQueueService.shuffle(player);
                break;
            case "setGain":
                float gain = getRequiredFloatParameter(request, "gain");
                playQueueService.setJukeboxGain(player, gain);
                break;
            case "get":
                returnPlaylist = true;
                break;
            case "status":
                // No action necessary.
                break;
            default:
                throw new Exception("Unknown jukebox action: '" + action + "'.");
        }

        String username = securityService.getCurrentUsername(request);
        PlayQueue playQueue = player.getPlayQueue();

        // this variable is only needed for the JukeboxLegacySubsonicService. To be removed.
        boolean controlsJukebox = jukeboxService.canControl(player);

        int currentIndex = controlsJukebox && !playQueue.isEmpty() ? Math.max(0, playQueue.getIndex()) : -1;
        boolean playing = controlsJukebox && !playQueue.isEmpty() && playQueue.getStatus() == PlayQueue.Status.PLAYING;
        float gain;
        int position;
        gain = jukeboxService.getGain(player);
        position = controlsJukebox && !playQueue.isEmpty() ? jukeboxService.getPosition(player) : 0;

        Response res = createResponse();
        if (returnPlaylist) {
            JukeboxPlaylist result = new JukeboxPlaylist();
            res.setJukeboxPlaylist(result);
            result.setCurrentIndex(currentIndex);
            result.setPlaying(playing);
            result.setGain(gain);
            result.setPosition(position);
            addAllIfAny(result::getEntry, jaxbContentService.createJaxbChildren(player, playQueue.getFiles(), username));
        } else {
            JukeboxStatus result = new JukeboxStatus();
            res.setJukeboxStatus(result);
            result.setCurrentIndex(currentIndex);
            result.setPlaying(playing);
            result.setGain(gain);
            result.setPosition(position);
        }

        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/createPlaylist", "/createPlaylist.view"})
    public void createPlaylist(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request, true);
        String username = securityService.getCurrentUsername(request);

        Integer playlistId = getIntParameter(request, "playlistId");
        String name = request.getParameter("name");
        if (playlistId == null && name == null) {
            error(request, response, ErrorCode.MISSING_PARAMETER, "Playlist ID or name must be specified.");
            return;
        }

        org.airsonic.player.domain.Playlist playlist;
        if (playlistId != null) {
            playlist = playlistService.getPlaylist(playlistId);
            if (playlist == null) {
                error(request, response, ErrorCode.NOT_FOUND, "Playlist not found: " + playlistId);
                return;
            }
            if (!playlistService.isWriteAllowed(playlist, username)) {
                error(request, response, ErrorCode.NOT_AUTHORIZED, "Permission denied for playlist " + playlistId);
                return;
            }
            if (playlist.isSmart()) {
                error(request, response, ErrorCode.NOT_AUTHORIZED, "The songs of a smart playlist can't be changed: " + playlistId);
                return;
            }
        } else {
            playlist = playlistService.createPlaylist(name, false, username);
            playlistService.broadcast(playlist);
        }

        List<MediaFile> songs = new ArrayList<>();
        for (int id : getIntParameters(request, "songId")) {
            MediaFile song = mediaFileService.getMediaFile(id);
            if (song != null) {
                songs.add(song);
            }
        }
        playlistService.setFilesInPlaylist(playlist.getId(), songs);
        playlistService.broadcastFileChange(playlist.getId(), false, true);

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/updatePlaylist", "/updatePlaylist.view"})
    public void updatePlaylist(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request, true);
        String username = securityService.getCurrentUsername(request);

        int id = getRequiredIntParameter(request, "playlistId");
        org.airsonic.player.domain.Playlist playlist = playlistService.getPlaylist(id);
        if (playlist == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Playlist not found: " + id);
            return;
        }
        if (!playlistService.isWriteAllowed(playlist, username)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "Permission denied for playlist " + id);
            return;
        }
        if (playlist.isSmart() && (getIntParameters(request, "songIndexToRemove").length > 0 || getIntParameters(request, "songIdToAdd").length > 0)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "The songs of a smart playlist can't be changed: " + id);
            return;
        }

        // create new object to not mutate the cache
        String name = request.getParameter("name");
        String comment = request.getParameter("comment");
        Boolean shared = getBooleanParameter(request, "public");

        // keep the songs the app was not shown (see getPlaylist): the indexes it sends do not count them
        List<MediaFile> songs = new ArrayList<>(playlistService.getFilesInPlaylist(id, true));
        List<Integer> shownPositions = PlaylistService.positionsOf(songs,
            song -> song.isPresent() && securityService.isFolderAccessAllowed(song, username));
        boolean songsChanged = false;

        SortedSet<Integer> tmp = new TreeSet<>();
        for (int songIndexToRemove : getIntParameters(request, "songIndexToRemove")) {
            tmp.add(songIndexToRemove);
        }
        // validate before changing anything
        if (!tmp.isEmpty() && (tmp.first() < 0 || tmp.last() >= shownPositions.size())) {
            error(request, response, ErrorCode.GENERIC, "Song index out of range for playlist " + id);
            return;
        }
        playlistService.updatePlaylist(id, name, comment, shared);

        List<Integer> songIndexesToRemove = new ArrayList<>(tmp);
        Collections.reverse(songIndexesToRemove);
        for (Integer songIndexToRemove : songIndexesToRemove) {
            songs.remove(shownPositions.get(songIndexToRemove).intValue());
            songsChanged = true;
        }
        for (int songToAdd : getIntParameters(request, "songIdToAdd")) {
            MediaFile song = mediaFileService.getMediaFile(songToAdd);
            if (song != null) {
                songs.add(song);
                songsChanged = true;
            }
        }
        if (songsChanged) {
            playlistService.setFilesInPlaylist(id, songs);
        }
        playlistService.broadcastFileChange(id, playlist.getShared(), songsChanged);

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/deletePlaylist", "/deletePlaylist.view"})
    public void deletePlaylist(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request, true);
        String username = securityService.getCurrentUsername(request);

        int id = getRequiredIntParameter(request, "id");
        if (!playlistService.isExist(id)) {
            error(request, response, ErrorCode.NOT_FOUND, "Playlist not found: " + id);
            return;
        }
        if (!playlistService.isWriteAllowed(id, username)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "Permission denied for playlist " + id);
            return;
        }
        playlistService.deletePlaylist(id);
        playlistService.broadcastDeleted(id);

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getAlbumList", "/getAlbumList.view"})
    public void getAlbumList(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int size = getIntParameter(request, "size", 10);
        int offset = getIntParameter(request, "offset", 0);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        size = limitPageSize(offset, Math.clamp(size, 0, 500), settingsService.getRestAlbumLimit());
        String type = getRequiredStringParameter(request, "type");

        List<MediaFile> albums;
        if (size == 0) {
            albums = List.of();
        } else if ("highest".equals(type)) {
            albums = ratingService.getHighestRatedAlbums(offset, size, musicFolders);
        } else if ("frequent".equals(type)) {
            albums = mediaFileService.getMostFrequentlyPlayedAlbums(offset, size, musicFolders);
        } else if ("recent".equals(type)) {
            albums = mediaFileService.getMostRecentlyPlayedAlbums(offset, size, musicFolders);
        } else if ("newest".equals(type)) {
            albums = mediaFileService.getNewestAlbums(offset, size, musicFolders);
        } else if ("starred".equals(type)) {
            albums = mediaFileService.getStarredAlbums(offset, size, username, musicFolders);
        } else if ("alphabeticalByArtist".equals(type)) {
            albums = mediaFileService.getAlphabeticalAlbums(offset, size, true, musicFolders);
        } else if ("alphabeticalByName".equals(type)) {
            albums = mediaFileService.getAlphabeticalAlbums(offset, size, false, musicFolders);
        } else if ("byGenre".equals(type)) {
            albums = mediaFileService.getAlbumsByGenre(offset, size, getRequiredStringParameter(request, "genre"), musicFolders);
        } else if ("byYear".equals(type)) {
            albums = mediaFileService.getAlbumsByYear(offset, size, getRequiredIntParameter(request, "fromYear"),
                    getRequiredIntParameter(request, "toYear"), musicFolders);
        } else if ("random".equals(type)) {
            albums = searchService.getRandomAlbums(size, musicFolders);
        } else {
            throw new Exception("Invalid list type: " + type);
        }

        AlbumList result = new AlbumList();
        addAllIfAny(result::getAlbum, jaxbContentService.createJaxbChildren(player, albums, username));

        Response res = createResponse();
        res.setAlbumList(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getAlbumList2", "/getAlbumList2.view"})
    public void getAlbumList2(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        int size = getIntParameter(request, "size", 10);
        int offset = getIntParameter(request, "offset", 0);
        size = limitPageSize(offset, Math.clamp(size, 0, 500), settingsService.getRestAlbumLimit());
        String type = getRequiredStringParameter(request, "type");
        String username = securityService.getCurrentUsername(request);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        List<Album> albums;
        if (size == 0) {
            albums = List.of();
        } else if ("frequent".equals(type)) {
            albums = albumService.getMostFrequentlyPlayedAlbums(offset, size, musicFolders);
        } else if ("recent".equals(type)) {
            albums = albumService.getMostResentlyPlayedAlbums(offset, size, musicFolders);
        } else if ("newest".equals(type)) {
            albums = albumService.getRecentlyAddedAlbums(offset, size, musicFolders);
        } else if ("alphabeticalByArtist".equals(type)) {
            albums = albumService.getAlphabeticalAlbums(offset, size, true, false, musicFolders);
        } else if ("alphabeticalByName".equals(type)) {
            albums = albumService.getAlphabeticalAlbums(offset, size, false, false, musicFolders);
        } else if ("byGenre".equals(type)) {
            albums = albumService.getAlbumsByGenre(offset, size, getRequiredStringParameter(request, "genre"), musicFolders);
        } else if ("byYear".equals(type)) {
            albums = albumService.getAlbumsByYear(offset, size, getRequiredIntParameter(request, "fromYear"),
                                              getRequiredIntParameter(request, "toYear"), musicFolders);
        } else if ("starred".equals(type)) {
            albums = albumService.getStarredAlbums(offset, size, username, musicFolders);
        } else if ("random".equals(type)) {
            albums = searchService.getRandomAlbumsId3(size, musicFolders);
        } else {
            throw new Exception("Invalid list type: " + type);
        }
        AlbumList2 result = new AlbumList2();
        addAllIfAny(result::getAlbum, jaxbContentService.createJaxbAlbums(albums, username));
        Response res = createResponse();
        res.setAlbumList2(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getRandomSongs", "/getRandomSongs.view"})
    public void getRandomSongs(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int size = getIntParameter(request, "size", 10);
        size = Math.clamp(size, 0, 500);
        String genre = getStringParameter(request, "genre");
        Integer fromYear = getIntParameter(request, "fromYear");
        Integer toYear = getIntParameter(request, "toYear");
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);
        RandomSearchCriteria criteria = new RandomSearchCriteria(size, genre, fromYear, toYear, musicFolders);

        Songs result = new Songs();
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, searchService.getRandomSongs(criteria), username));
        Response res = createResponse();
        res.setRandomSongs(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getVideos", "/getVideos.view"})
    public void getVideos(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int size = getIntParameter(request, "size", Integer.MAX_VALUE);
        int offset = getIntParameter(request, "offset", 0);
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);

        Videos result = new Videos();
        addAllIfAny(result::getVideo, jaxbContentService.createJaxbChildren(player, mediaFileService.getVideos(musicFolders, size, offset), username));
        Response res = createResponse();
        res.setVideos(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getNowPlaying", "/getNowPlaying.view"})
    public void getNowPlaying(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        NowPlaying result = new NowPlaying();

        Stream.concat(statusService.getActivePlayStatuses().stream(),
                statusService.getInactivePlayStatuses().stream())
            .forEach(s -> {
                NowPlayingEntry entry = new NowPlayingEntry();
                entry.setUsername(s.getPlayer().getUsername());
                entry.setPlayerId(s.getPlayer().getId());
                entry.setPlayerName(s.getPlayer().getName());
                entry.setMinutesAgo((int) s.getMinutesAgo());
                result.getEntry().add(jaxbContentService.createJaxbChild(entry, s.getPlayer(), s.getMediaFile(), entry.getUsername()));
            });

        Response res = createResponse();
        res.setNowPlaying(result);
        jaxbWriter.writeResponse(request, response, res);
    }


    @RequestMapping({"/download", "/download.view"})
    public ResponseEntity<Resource> download(Principal p,
            @RequestParam(required = false, name = "id") String id,
            @RequestParam(required = false, name = "playlist") Integer playlist,
            @RequestParam(required = false, name = "player") Integer player,
            @RequestParam(required = false, name = "i") List<Integer> indices,
            ServletWebRequest swr) throws Exception {
        HttpServletRequest request = wrapRequest(swr.getRequest());
        final Integer playerId = Optional.ofNullable(request.getParameter("player")).map(Integer::valueOf).orElse(null);
        Optional<Integer> idInt = Optional.ofNullable(id).map(this::mapId).filter(SubsonicRESTController::isNumericOrEmpty).map(Integer::valueOf);

        User user = securityService.getUserByName(p.getName());
        if (!user.isDownloadRole()) {
            throw new APIException(ErrorCode.NOT_AUTHORIZED, user.getUsername() + " is not authorized to download files.");
        }
        return downloadController.handleRequest(p, idInt, playlist, playerId, indices,
                new ServletWebRequest(request, swr.getResponse()));
    }

    public static class APIException extends Exception {
        private String message;
        private ErrorCode error;

        public APIException(ErrorCode error, String message) {
            this.message = message;
            this.error = error;
        }

        public APIException(ErrorCode error) {
            this(error, error.getMessage());
        }

        @Override
        public String getMessage() {
            return message;
        }

        public ErrorCode getError() {
            return error;
        }
    }

    @ExceptionHandler(APIException.class)
    public ResponseEntity<String> apiException(ServletWebRequest swr, APIException exception) {
        Entry<String, String> exceptionResponse = jaxbWriter.serializeForType(swr.getRequest(),
                jaxbWriter.createErrorResponse(exception));
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(exceptionResponse.getKey()))
                .body(exceptionResponse.getValue());
    }

    @RequestMapping({"/stream", "/stream.view"})
    public ResponseEntity<Resource> stream(Authentication authentication,
            @RequestParam(required = false, name = "playlist") Integer playlist,
            @RequestParam(required = false, name = "format") String format,
            @RequestParam(required = false, name = "suffix") String suffix,
            @RequestParam("maxBitRate") Optional<Integer> maxBitRate,
            @RequestParam("id") Optional<Integer> id,
            @RequestParam("path") Optional<String> path,
            @RequestParam(required = false, name = "timeOffset") Double timeOffset,
            ServletWebRequest swr) throws Exception {
        HttpServletRequest request = wrapRequest(swr.getRequest());
        User user = securityService.getUserByName(authentication.getName());
        if (!user.isStreamRole()) {
            throw new APIException(ErrorCode.NOT_AUTHORIZED, user.getUsername() + " is not authorized to play files.");
        }

        return streamController.handleRequest(authentication, playlist, format, suffix, maxBitRate, id, path,
                timeOffset, new ServletWebRequest(request, swr.getResponse()));
    }

    @RequestMapping({"/hls", "/hls.view"})
    public void hls(Authentication authentication, @RequestParam("id") Integer id, HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isStreamRole, "play files") == null) {
            return;
        }

        hlsController.handleHlsRequest(authentication, id, request, response);
    }

    @RequestMapping({"/scrobble", "/scrobble.view"})
    public void scrobble(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        boolean submission = getBooleanParameter(request, "submission", true);
        int[] ids = getRequiredIntParameters(request, "id");
        long[] times = getLongParameters(request, "time");
        if (times.length > 0 && times.length != ids.length) {
            error(request, response, ErrorCode.GENERIC, "Wrong number of timestamps: " + times.length);
            return;
        }

        for (int i = 0; i < ids.length; i++) {
            int id = ids[i];
            MediaFile file = mediaFileService.getMediaFile(id);
            if (file == null) {
                LOG.warn("File to scrobble not found: {}", id);
                continue;
            }
            Instant time = times.length == 0 ? null : Instant.ofEpochMilli(times[i]);

            statusService.addRemotePlay(new PlayStatus(UUID.randomUUID(), file, player, time == null ? Instant.now() : time));
            // a "now playing" notification (submission=false) comes at the start of the song, so only a submission is a play
            if (submission) {
                mediaFileService.incrementPlayCount(player, file);
            }
            audioScrobblerService.register(file, player.getUsername(), submission, time);
        }

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/star", "/star.view"})
    public void star(HttpServletRequest request, HttpServletResponse response) {
        starOrUnstar(request, response, true);
    }

    @RequestMapping({"/unstar", "/unstar.view"})
    public void unstar(HttpServletRequest request, HttpServletResponse response) {
        starOrUnstar(request, response, false);
    }

    private void starOrUnstar(HttpServletRequest request, HttpServletResponse response, boolean star) {
        request = wrapRequest(request);

        String username = securityService.getCurrentUser(request).getUsername();
        for (int id : getIntParameters(request, "id")) {
            MediaFile mediaFile = mediaFileService.getMediaFile(id);
            if (mediaFile == null) {
                error(request, response, ErrorCode.NOT_FOUND, MEDIA_FILE_NOT_FOUND + id);
                return;
            }
            if (star) {
                mediaFileService.starMediaFiles(List.of(id), username);
            } else {
                mediaFileService.unstarMediaFiles(List.of(id), username);
            }
        }
        for (int albumId : getIntParameters(request, "albumId")) {
            if (!albumService.starOrUnstar(albumId, username, star)) {
                error(request, response, ErrorCode.NOT_FOUND, "Album not found: " + albumId);
                return;
            }
        }
        for (int artistId : getIntParameters(request, "artistId")) {
            if (!artistService.starOrUnstar(artistId, username, star)) {
                error(request, response, ErrorCode.NOT_FOUND, "Artist not found: " + artistId);
                return;
            }
        }
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getStarred", "/getStarred.view"})
    public void getStarred(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        Starred result = new Starred();
        addAllIfAny(result::getArtist, jaxbContentService.createJaxbArtists(mediaFileService.getStarredArtists(0, Integer.MAX_VALUE, username, musicFolders), username));
        addAllIfAny(result::getAlbum, jaxbContentService.createJaxbChildren(player, mediaFileService.getStarredAlbums(0, Integer.MAX_VALUE, username, musicFolders), username));
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, mediaFileService.getStarredSongs(0, Integer.MAX_VALUE, username, musicFolders), username));
        Response res = createResponse();
        res.setStarred(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getStarred2", "/getStarred2.view"})
    public void getStarred2(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);
        Integer musicFolderId = getIntParameter(request, "musicFolderId");
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username, musicFolderId);

        Starred2 result = new Starred2();
        addAllIfAny(result::getArtist, jaxbContentService.createJaxbArtistsID3(artistService.getStarredArtists(username, musicFolders), username));
        addAllIfAny(result::getAlbum, jaxbContentService.createJaxbAlbums(
                albumService.getStarredAlbums(username, musicFolders), username));
        addAllIfAny(result::getSong, jaxbContentService.createJaxbChildren(player, mediaFileService.getStarredSongs(0, Integer.MAX_VALUE, username, musicFolders), username));
        Response res = createResponse();
        res.setStarred2(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getPodcasts", "/getPodcasts.view"})
    public void getPodcasts(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);
        boolean includeEpisodes = getBooleanParameter(request, "includeEpisodes", true);
        Integer channelId = getIntParameter(request, "id");

        Podcasts result = new Podcasts();

        List<org.airsonic.player.domain.PodcastChannel> channels = channelId == null
                ? podcastPersistenceService.getAllChannels()
                : Stream.ofNullable(podcastPersistenceService.getChannel(channelId)).toList();
        for (org.airsonic.player.domain.PodcastChannel channel : channels) {
            org.subsonic.restapi.PodcastChannel c = new org.subsonic.restapi.PodcastChannel();
            result.getChannel().add(c);

            c.setId(String.valueOf(channel.getId()));
            c.setUrl(channel.getUrl());
            c.setStatus(PodcastStatus.valueOf(channel.getStatus().name()));
            c.setTitle(channel.getTitle());
            c.setDescription(channel.getDescription());
            c.setCoverArt(CoverArtController.PODCAST_COVERART_PREFIX + channel.getId());
            c.setOriginalImageUrl(channel.getImageUrl());
            c.setErrorMessage(channel.getErrorMessage());

            if (includeEpisodes) {
                addAllIfAny(c::getEpisode, createJaxbPodcastEpisodes(player, username,
                        podcastPersistenceService.getEpisodes(channel.getId())));
            }
        }
        Response res = createResponse();
        res.setPodcasts(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getNewestPodcasts", "/getNewestPodcasts.view"})
    public void getNewestPodcasts(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        int count = getIntParameter(request, "count", 20);
        // the episode table bounds the work, but a negative count crashes the subList in getNewestEpisodes
        count = Math.clamp(count, 0, 500);
        NewestPodcasts result = new NewestPodcasts();

        addAllIfAny(result::getEpisode, createJaxbPodcastEpisodes(player, username,
                podcastPersistenceService.getNewestEpisodes(count)));

        Response res = createResponse();
        res.setNewestPodcasts(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    /**
     * Converts episodes in bulk: the media file entries of downloaded episodes are built with
     * {@link JaxbContentService#createJaxbChildren} rather than several queries per episode.
     */
    private List<org.subsonic.restapi.PodcastEpisode> createJaxbPodcastEpisodes(Player player, String username,
            List<org.airsonic.player.domain.PodcastEpisode> episodes) {
        List<MediaFile> mediaFiles = episodes.stream().map(org.airsonic.player.domain.PodcastEpisode::getMediaFile)
                .filter(Objects::nonNull).toList();
        Iterator<org.subsonic.restapi.PodcastEpisode> children = jaxbContentService
                .createJaxbChildren(player, mediaFiles, username, org.subsonic.restapi.PodcastEpisode::new).iterator();

        List<org.subsonic.restapi.PodcastEpisode> result = new ArrayList<>(episodes.size());
        for (org.airsonic.player.domain.PodcastEpisode episode : episodes) {
            MediaFile mediaFile = episode.getMediaFile();
            org.subsonic.restapi.PodcastEpisode e;
            if (mediaFile != null) {
                e = children.next();
                e.setStreamId(String.valueOf(mediaFile.getId()));
            } else {
                e = new org.subsonic.restapi.PodcastEpisode();
            }

            e.setId(String.valueOf(episode.getId()));  // Overwrites the previous "id" attribute.
            e.setChannelId(String.valueOf(episode.getChannel().getId()));
            e.setStatus(PodcastStatus.valueOf(episode.getStatus().name()));
            e.setTitle(episode.getTitle());
            e.setDescription(episode.getDescription());
            e.setPublishDate(jaxbWriter.convertDate(episode.getPublishDate()));
            result.add(e);
        }
        return result;
    }

    @RequestMapping({"/refreshPodcasts", "/refreshPodcasts.view"})
    public void refreshPodcasts(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isPodcastRole, ADMINISTRATE_PODCASTS) == null) {
            return;
        }
        podcastManagementService.refreshAllChannels(true);
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/createPodcastChannel", "/createPodcastChannel.view"})
    public void createPodcastChannel(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isPodcastRole, ADMINISTRATE_PODCASTS) == null) {
            return;
        }

        String url = getRequiredStringParameter(request, "url");
        podcastManagementService.createChannel(url);
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/deletePodcastChannel", "/deletePodcastChannel.view"})
    public void deletePodcastChannel(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isPodcastRole, ADMINISTRATE_PODCASTS) == null) {
            return;
        }

        int id = getRequiredIntParameter(request, "id");
        podcastManagementService.deleteChannel(id);
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/deletePodcastEpisode", "/deletePodcastEpisode.view"})
    public void deletePodcastEpisode(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isPodcastRole, ADMINISTRATE_PODCASTS) == null) {
            return;
        }

        int id = getRequiredIntParameter(request, "id");
        podcastPersistenceService.deleteEpisode(id, true);
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/downloadPodcastEpisode", "/downloadPodcastEpisode.view"})
    public void downloadPodcastEpisode(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isPodcastRole, ADMINISTRATE_PODCASTS) == null) {
            return;
        }

        int id = getRequiredIntParameter(request, "id");
        org.airsonic.player.domain.PodcastEpisode episode = podcastPersistenceService.getEpisode(id, true);
        if (episode == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Podcast episode " + id + " not found.");
            return;
        }

        podcastDownloadClient.downloadEpisode(episode.getId());
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/exportPodcasts/opml", "/exportPodcasts/opml.view"})
    public ResponseEntity<PodcastExportOPML> exportPodcastOPML(HttpServletRequest request, HttpServletResponse response)
            throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isPodcastRole, ADMINISTRATE_PODCASTS) == null) {
            return null;
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.builder("attachment").filename("airsonic.opml", StandardCharsets.UTF_8).build());
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_XML);

        return ResponseEntity.ok().headers(headers).body(podcastPersistenceService.exportAllChannels());
    }

    @RequestMapping({"/getInternetRadioStations", "/getInternetRadioStations.view"})
    public void getInternetRadioStations(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);

        InternetRadioStations result = new InternetRadioStations();
        for (InternetRadio radio : internetRadioService.getEnabledInternetRadios()) {
            InternetRadioStation i = new InternetRadioStation();
            i.setId(String.valueOf(radio.getId()));
            i.setName(radio.getName());
            i.setStreamUrl(radio.getStreamUrl());
            i.setHomePageUrl(radio.getHomepageUrl());
            result.getInternetRadioStation().add(i);
        }
        Response res = createResponse();
        res.setInternetRadioStations(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getBookmarks", "/getBookmarks.view"})
    public void getBookmarks(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        Bookmarks result = new Bookmarks();
        // a bookmark whose file is gone is skipped rather than failing the whole list
        List<Bookmark> bookmarks = new ArrayList<>();
        List<MediaFile> mediaFiles = new ArrayList<>();
        for (Bookmark bookmark : bookmarkService.getBookmarks(username)) {
            MediaFile mediaFile = mediaFileService.getMediaFile(bookmark.getMediaFileId());
            if (mediaFile != null) {
                bookmarks.add(bookmark);
                mediaFiles.add(mediaFile);
            }
        }
        List<Child> entries = jaxbContentService.createJaxbChildren(player, mediaFiles, username);
        for (int i = 0; i < bookmarks.size(); i++) {
            Bookmark bookmark = bookmarks.get(i);
            org.subsonic.restapi.Bookmark b = new org.subsonic.restapi.Bookmark();
            result.getBookmark().add(b);
            b.setPosition(bookmark.getPositionMillis());
            b.setUsername(bookmark.getUsername());
            b.setComment(bookmark.getComment());
            b.setCreated(jaxbWriter.convertDate(bookmark.getCreated()));
            b.setChanged(jaxbWriter.convertDate(bookmark.getChanged()));
            b.setEntry(entries.get(i));
        }

        Response res = createResponse();
        res.setBookmarks(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/createBookmark", "/createBookmark.view"})
    public void createBookmark(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        int mediaFileId = getRequiredIntParameter(request, "id");
        long position = getRequiredLongParameter(request, "position");
        String comment = request.getParameter("comment");

        MediaFile file = mediaFileService.getMediaFile(mediaFileId);
        if (file == null || !securityService.isFolderAccessAllowed(file, username)) {
            error(request, response, ErrorCode.NOT_FOUND, MEDIA_FILE_NOT_FOUND + mediaFileId);
            return;
        }
        // an explicit request, so save the position as given (setBookmark skips positions near the start or end)
        if (!bookmarkService.createBookmark(username, mediaFileId, position, comment)) {
            error(request, response, ErrorCode.GENERIC, "Failed to save bookmark for " + mediaFileId);
            return;
        }

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/deleteBookmark", "/deleteBookmark.view"})
    public void deleteBookmark(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        String username = securityService.getCurrentUsername(request);
        int mediaFileId = getRequiredIntParameter(request, "id");
        bookmarkService.deleteBookmark(username, mediaFileId);

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getPlayQueue", "/getPlayQueue.view"})
    public void getPlayQueue(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        SavedPlayQueue playQueue = playQueueService.loadSavedPlayQueueForRest(username);
        if (playQueue == null) {
            writeEmptyResponse(request, response);
            return;
        }

        org.subsonic.restapi.PlayQueue restPlayQueue = new org.subsonic.restapi.PlayQueue();
        restPlayQueue.setUsername(playQueue.getUsername());
        restPlayQueue.setCurrent(Optional.ofNullable(playQueue.getCurrentMediaFile()).map(MediaFile::getId).orElse(null));
        restPlayQueue.setPosition(playQueue.getPositionMillis());
        restPlayQueue.setChanged(jaxbWriter.convertDate(playQueue.getChanged()));
        restPlayQueue.setChangedBy(playQueue.getChangedBy());

        addAllIfAny(restPlayQueue::getEntry, jaxbContentService.createJaxbChildren(player,
                playQueue.getMediaFiles().stream().filter(Objects::nonNull).toList(), username));

        Response res = createResponse();
        res.setPlayQueue(restPlayQueue);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/savePlayQueue", "/savePlayQueue.view"})
    public void savePlayQueue(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        List<Integer> mediaFileIds = Arrays.stream(getIntParameters(request, "id")).boxed().toList();
        Integer current = getIntParameter(request, "current");
        Long position = getLongParameter(request, "position");
        String changedBy = getRequiredStringParameter(request, "c");

        // current is optional, and a queue without ids clears the saved queue
        if (current != null && !mediaFileIds.contains(current)) {
            error(request, response, ErrorCode.GENERIC, "Current track is not included in play queue");
            return;
        }

        playQueueService.savePlayQueue(username, mediaFileIds, current, position, changedBy);

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getShares", "/getShares.view"})
    public void getShares(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);
        org.airsonic.player.domain.User user = securityService.getCurrentUser(request);
        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);

        Shares result = new Shares();
        for (org.airsonic.player.domain.entity.Share share : shareService.getSharesForUser(user)) {
            org.subsonic.restapi.Share s = createJaxbShare(request, share);
            result.getShare().add(s);

            addAllIfAny(s::getEntry, jaxbContentService.createJaxbChildren(player, shareService.getSharedFiles(share.getId(), musicFolders), username));
        }
        Response res = createResponse();
        res.setShares(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/createShare", "/createShare.view"})
    public void createShare(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        String username = securityService.getCurrentUsername(request);
        Player player = playerService.getPlayer(request, response, username);

        if (requireRole(request, response, org.airsonic.player.domain.User::isShareRole, "share media") == null) {
            return;
        }

        // shares play as the guest user, who can access every music folder, so check the sharing user's access here
        List<MediaFile> files = new ArrayList<>();
        for (int id : getRequiredIntParameters(request, "id")) {
            MediaFile file = mediaFileService.getMediaFile(id);
            if (file == null) {
                error(request, response, ErrorCode.NOT_FOUND, MEDIA_FILE_NOT_FOUND + id);
                return;
            }
            if (!securityService.isFolderAccessAllowed(file, username)) {
                error(request, response, ErrorCode.NOT_AUTHORIZED, "Access denied to media file " + id);
                return;
            }
            files.add(file);
        }

        org.airsonic.player.domain.entity.Share share = shareService.createShare(username, files);
        share.setDescription(request.getParameter(DESCRIPTION_PARAMETER));
        long expires = getLongParameter(request, "expires", 0L);
        if (expires != 0) {
            share.setExpires(Instant.ofEpochMilli(expires));
        }
        shareService.updateShare(share);

        Shares result = new Shares();
        org.subsonic.restapi.Share s = createJaxbShare(request, share);
        result.getShare().add(s);

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);

        addAllIfAny(s::getEntry, jaxbContentService.createJaxbChildren(player, shareService.getSharedFiles(share.getId(), musicFolders), username));

        Response res = createResponse();
        res.setShares(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/deleteShare", "/deleteShare.view"})
    public void deleteShare(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        org.airsonic.player.domain.User user = securityService.getCurrentUser(request);
        int id = getRequiredIntParameter(request, "id");

        org.airsonic.player.domain.entity.Share share = shareService.getShareById(id);
        if (share == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Shared media not found.");
            return;
        }
        if (!user.isAdminRole() && !share.getUsername().equals(user.getUsername())) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "Not authorized to delete shared media.");
            return;
        }

        shareService.deleteShare(id);
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/updateShare", "/updateShare.view"})
    public void updateShare(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        org.airsonic.player.domain.User user = securityService.getCurrentUser(request);
        int id = getRequiredIntParameter(request, "id");

        org.airsonic.player.domain.entity.Share share = shareService.getShareById(id);
        if (share == null) {
            error(request, response, ErrorCode.NOT_FOUND, "Shared media not found.");
            return;
        }
        if (!user.isAdminRole() && !share.getUsername().equals(user.getUsername())) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "Not authorized to modify shared media.");
            return;
        }

        if (hasParameter(request, DESCRIPTION_PARAMETER)) {
            share.setDescription(request.getParameter(DESCRIPTION_PARAMETER));
        }
        String expiresString = request.getParameter("expires");
        if (expiresString != null) {
            long expires = Long.parseLong(expiresString);
            share.setExpires(expires == 0L ? null : Instant.ofEpochMilli(expires));
        }
        shareService.updateShare(share);
        writeEmptyResponse(request, response);
    }

    private org.subsonic.restapi.Share createJaxbShare(HttpServletRequest request, org.airsonic.player.domain.entity.Share share) {
        org.subsonic.restapi.Share result = new org.subsonic.restapi.Share();
        result.setId(String.valueOf(share.getId()));
        result.setUrl(shareService.getShareUrl(request, share));
        result.setUsername(share.getUsername());
        result.setCreated(jaxbWriter.convertDate(share.getCreated()));
        result.setVisitCount(share.getVisitCount());
        result.setDescription(share.getDescription());
        result.setExpires(jaxbWriter.convertDate(share.getExpires()));
        result.setLastVisited(jaxbWriter.convertDate(share.getLastVisited()));
        return result;
    }

    @RequestMapping({"/getCoverArt", "/getCoverArt.view"})
    public void getCoverArt(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        coverArtController.get(
                ServletRequestUtils.getStringParameter(request, "id"),
                ServletRequestUtils.getIntParameter(request, "size"),
                ServletRequestUtils.getIntParameter(request, "offset", 60),
                request, response);
    }

    @RequestMapping({"/getAvatar", "/getAvatar.view"})
    public void getAvatar(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        Integer id = ServletRequestUtils.getIntParameter(request, "id");
        String username = ServletRequestUtils.getStringParameter(request, "username");
        boolean forceCustom = ServletRequestUtils.getBooleanParameter(request, "forceCustom", false);
        avatarController.handleRequest(id, username, forceCustom, response);
    }

    @RequestMapping({"/changePassword", "/changePassword.view"})
    public void changePassword(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        String username = getRequiredStringParameter(request, "username");
        String password = decrypt(getRequiredStringParameter(request, "password"));

        org.airsonic.player.domain.User authUser = securityService.getCurrentUser(request);

        boolean allowed = authUser.isAdminRole()
                || username.equals(authUser.getUsername()) && authUser.isSettingsRole();

        if (!allowed) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, authUser.getUsername() + " is not authorized to change password for " + username);
            return;
        }

        securityService.createAirsonicCredential(username, password, "Created via Subsonic REST API");

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getUser", "/getUser.view"})
    public void getUser(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        String username = getRequiredStringParameter(request, "username");

        org.airsonic.player.domain.User currentUser = securityService.getCurrentUser(request);
        if (!username.equals(currentUser.getUsername()) && !currentUser.isAdminRole()) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, currentUser.getUsername() + " is not authorized to get details for other users.");
            return;
        }

        org.airsonic.player.domain.User requestedUser = securityService.getUserByName(username);
        if (requestedUser == null) {
            error(request, response, ErrorCode.NOT_FOUND, "No such user: " + username);
            return;
        }

        Response res = createResponse();
        res.setUser(createJaxbUser(requestedUser));
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getUsers", "/getUsers.view"})
    public void getUsers(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);

        if (requireRole(request, response, org.airsonic.player.domain.User::isAdminRole, "get details for other users") == null) {
            return;
        }

        Users result = new Users();
        for (org.airsonic.player.domain.User user : userService.getAllUsers()) {
            result.getUser().add(createJaxbUser(user));
        }

        Response res = createResponse();
        res.setUsers(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    private org.subsonic.restapi.User createJaxbUser(org.airsonic.player.domain.User user) {
        UserSettings userSettings = personalSettingsService.getUserSettings(user.getUsername());

        org.subsonic.restapi.User result = new org.subsonic.restapi.User();
        result.setUsername(user.getUsername());
        result.setEmail(user.getEmail());
        result.setScrobblingEnabled(userSettings.getLastFmEnabled());
        result.setAdminRole(user.isAdminRole());
        result.setSettingsRole(user.isSettingsRole());
        result.setDownloadRole(user.isDownloadRole());
        result.setUploadRole(user.isUploadRole());
        result.setPlaylistRole(true);  // Since 1.8.0
        result.setCoverArtRole(user.isCoverArtRole());
        result.setCommentRole(user.isCommentRole());
        result.setPodcastRole(user.isPodcastRole());
        result.setStreamRole(user.isStreamRole());
        result.setJukeboxRole(user.isJukeboxRole());
        result.setShareRole(user.isShareRole());
        // currently this role isn't supported by airsonic
        result.setVideoConversionRole(false);
        // Useless
        result.setAvatarLastChanged(null);

        TranscodeScheme transcodeScheme = userSettings.getTranscodeScheme();
        if (transcodeScheme != null && transcodeScheme != TranscodeScheme.OFF) {
            result.setMaxBitRate(transcodeScheme.getMaxBitRate());
        }

        List<org.airsonic.player.domain.MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(user.getUsername());
        for (org.airsonic.player.domain.MusicFolder musicFolder : musicFolders) {
            result.getFolder().add(musicFolder.getId());
        }
        return result;
    }

    @RequestMapping({"/createUser", "/createUser.view"})
    public void createUser(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isAdminRole, "create new users") == null) {
            return;
        }

        UserSettingsCommand command = new UserSettingsCommand();
        String newUsername = getRequiredStringParameter(request, "username");
        if (securityService.getUserByName(newUsername) != null) {
            // creating the user again would reset the existing one
            error(request, response, ErrorCode.GENERIC, "User already exists: " + newUsername);
            return;
        }
        command.setUsername(newUsername);
        command.setPassword(decrypt(getRequiredStringParameter(request, "password")));
        command.setEmail(getRequiredStringParameter(request, "email"));
        command.setLdapAuthenticated(getBooleanParameter(request, "ldapAuthenticated", false));
        command.setAdminRole(getBooleanParameter(request, "adminRole", false));
        command.setCommentRole(getBooleanParameter(request, "commentRole", false));
        command.setCoverArtRole(getBooleanParameter(request, "coverArtRole", false));
        command.setDownloadRole(getBooleanParameter(request, "downloadRole", false));
        command.setStreamRole(getBooleanParameter(request, "streamRole", true));
        command.setUploadRole(getBooleanParameter(request, "uploadRole", false));
        command.setJukeboxRole(getBooleanParameter(request, "jukeboxRole", false));
        command.setPodcastRole(getBooleanParameter(request, "podcastRole", false));
        command.setSettingsRole(getBooleanParameter(request, "settingsRole", true));
        command.setShareRole(getBooleanParameter(request, "shareRole", false));
        command.setTranscodeSchemeName(TranscodeScheme.OFF.name());

        int[] folderIds = ServletRequestUtils.getIntParameters(request, "musicFolderId");
        if (folderIds.length == 0) {
            folderIds = Util.toIntArray(org.airsonic.player.domain.MusicFolder.toIdList(mediaFolderService.getAllMusicFolders()));
        }
        command.setAllowedMusicFolderIds(folderIds);

        userSettingsController.createUser(command);
        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/updateUser", "/updateUser.view"})
    public void updateUser(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        org.airsonic.player.domain.User user = requireRole(request, response, org.airsonic.player.domain.User::isAdminRole, "update users");
        if (user == null) {
            return;
        }

        String username = getRequiredStringParameter(request, "username");
        org.airsonic.player.domain.User u = securityService.getUserByName(username);
        UserSettings s = personalSettingsService.getUserSettings(username);

        if (u == null) {
            error(request, response, ErrorCode.NOT_FOUND, "No such user: " + username);
            return;
        } else if (org.airsonic.player.domain.User.USERNAME_ADMIN.equals(username)) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, "Not allowed to change admin user");
            return;
        }

        UserSettingsCommand command = new UserSettingsCommand();
        command.setUsername(username);
        command.setEmail(getStringParameter(request, "email", u.getEmail()));
        command.setLdapAuthenticated(getBooleanParameter(request, "ldapAuthenticated", u.isLdapAuthenticated()));
        command.setAdminRole(getBooleanParameter(request, "adminRole", u.isAdminRole()));
        command.setCommentRole(getBooleanParameter(request, "commentRole", u.isCommentRole()));
        command.setCoverArtRole(getBooleanParameter(request, "coverArtRole", u.isCoverArtRole()));
        command.setDownloadRole(getBooleanParameter(request, "downloadRole", u.isDownloadRole()));
        command.setStreamRole(getBooleanParameter(request, "streamRole", u.isStreamRole()));
        command.setUploadRole(getBooleanParameter(request, "uploadRole", u.isUploadRole()));
        command.setJukeboxRole(getBooleanParameter(request, "jukeboxRole", u.isJukeboxRole()));
        command.setPodcastRole(getBooleanParameter(request, "podcastRole", u.isPodcastRole()));
        command.setSettingsRole(getBooleanParameter(request, "settingsRole", u.isSettingsRole()));
        command.setShareRole(getBooleanParameter(request, "shareRole", u.isShareRole()));

        int maxBitRate = getIntParameter(request, "maxBitRate", s.getTranscodeScheme().getMaxBitRate());
        TranscodeScheme transcodeScheme = TranscodeScheme.fromMaxBitRate(maxBitRate);
        if (transcodeScheme == null) {
            error(request, response, ErrorCode.GENERIC, "Unsupported maxBitRate: " + maxBitRate);
            return;
        }
        command.setTranscodeSchemeName(transcodeScheme.name());

        if (hasParameter(request, "password")) {
            command.setPassword(decrypt(getRequiredStringParameter(request, "password")));
            command.setPasswordChange(true);
        }

        int[] folderIds = ServletRequestUtils.getIntParameters(request, "musicFolderId");
        if (folderIds.length == 0) {
            folderIds = Util.toIntArray(org.airsonic.player.domain.MusicFolder.toIdList(mediaFolderService.getMusicFoldersForUser(username)));
        }
        command.setAllowedMusicFolderIds(folderIds);

        userSettingsController.updateUser(command);
        writeEmptyResponse(request, response);
    }

    private boolean hasParameter(HttpServletRequest request, String name) {
        return request.getParameter(name) != null;
    }

    @RequestMapping({"/deleteUser", "/deleteUser.view"})
    public void deleteUser(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        if (requireRole(request, response, org.airsonic.player.domain.User::isAdminRole, "delete users") == null) {
            return;
        }

        String username = getRequiredStringParameter(request, "username");
        try {
            String currentUsername = securityService.getCurrentUsername(request);
            securityService.deleteUser(username, currentUsername);
        } catch (SecurityService.SelfDeletionException sde) {
            error(request, response, ErrorCode.NOT_AUTHORIZED, sde.getMessage());
            return;
        }

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getChatMessages", "/getChatMessages.view"})
    public ResponseEntity<String> getChatMessages(HttpServletRequest request, HttpServletResponse response) {
        return ResponseEntity.status(HttpStatus.GONE).body(NO_LONGER_SUPPORTED);
    }

    @RequestMapping({"/addChatMessage", "/addChatMessage.view"})
    public ResponseEntity<String> addChatMessage(HttpServletRequest request, HttpServletResponse response) {
        return ResponseEntity.status(HttpStatus.GONE).body(NO_LONGER_SUPPORTED);
    }

    @RequestMapping({"/getLyrics", "/getLyrics.view"})
    public void getLyrics(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        String artist = request.getParameter("artist");
        String title = request.getParameter("title");

        String username = securityService.getCurrentUsername(request);
        List<MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(username);


        Lyrics result = new Lyrics();
        result.setArtist(artist);
        result.setTitle(title);
        org.airsonic.player.domain.Lyrics lyrics = lyricsService.getLyricsFromArtistAndTitle(artist, title, musicFolders);
        if (lyrics != null) {
            result.setContent(lyrics.getLyrics());
        }

        Response res = createResponse();
        res.setLyrics(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/setRating", "/setRating.view"})
    public void setRating(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        Integer rating = getRequiredIntParameter(request, "rating");
        if (rating == 0) {
            rating = null;
        }

        int id = getRequiredIntParameter(request, "id");
        MediaFile mediaFile = mediaFileService.getMediaFile(id);
        if (mediaFile == null) {
            error(request, response, ErrorCode.NOT_FOUND, "File not found: " + id);
            return;
        }

        String username = securityService.getCurrentUsername(request);
        ratingService.setRatingForUser(username, mediaFile, rating);

        writeEmptyResponse(request, response);
    }

    @RequestMapping({"/getAlbumInfo", "/getAlbumInfo.view"})
    public void getAlbumInfo(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        int id = ServletRequestUtils.getRequiredIntParameter(request, "id");

        MediaFile mediaFile = this.mediaFileService.getMediaFile(id);
        if (mediaFile == null) {
            error(request, response, SubsonicRESTController.ErrorCode.NOT_FOUND, "Media file not found.");
            return;
        }
        AlbumNotes albumNotes = this.lastFmService.getAlbumNotesByMediaFile(mediaFile);

        AlbumInfo result = getAlbumInfoInternal(albumNotes);
        Response res = createResponse();
        res.setAlbumInfo(result);
        this.jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getAlbumInfo2", "/getAlbumInfo2.view"})
    public void getAlbumInfo2(HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);

        int id = ServletRequestUtils.getRequiredIntParameter(request, "id");

        Album album = albumService.getAlbum(id);
        if (album == null) {
            error(request, response, SubsonicRESTController.ErrorCode.NOT_FOUND, "Album not found.");
            return;
        }
        AlbumNotes albumNotes = this.lastFmService.getAlbumNotesByAlbum(album);

        AlbumInfo result = getAlbumInfoInternal(albumNotes);
        Response res = createResponse();
        res.setAlbumInfo(result);
        this.jaxbWriter.writeResponse(request, response, res);
    }

    private AlbumInfo getAlbumInfoInternal(AlbumNotes albumNotes) {
        AlbumInfo result = new AlbumInfo();
        if (albumNotes != null) {
            result.setNotes(albumNotes.getNotes());
            result.setMusicBrainzId(albumNotes.getMusicBrainzId());
            result.setLastFmUrl(albumNotes.getLastFmUrl());
            result.setSmallImageUrl(albumNotes.getSmallImageUrl());
            result.setMediumImageUrl(albumNotes.getMediumImageUrl());
            result.setLargeImageUrl(albumNotes.getLargeImageUrl());
        }
        return result;
    }

    @RequestMapping({"/getVideoInfo", "/getVideoInfo.view"})
    public void getVideoInfo(Authentication authentication, HttpServletRequest request, HttpServletResponse response) throws Exception {
        request = wrapRequest(request);
        int id = getRequiredIntParameter(request, "id");
        MediaFile video = getAccessibleVideo(authentication, id);

        VideoInfo result = new VideoInfo();
        result.setId(String.valueOf(id));

        // Caption ids are list positions so external caption file paths aren't exposed
        List<CaptionsController.CaptionInfo> captionInfos = captionsController.listCaptions(video, NetworkUtil.getBaseUrl(request));
        for (int i = 0; i < captionInfos.size(); i++) {
            Captions captions = new Captions();
            captions.setId(String.valueOf(i));
            captions.setName(captionInfos.get(i).getLanguage());
            result.getCaptions().add(captions);
        }

        MetaData metaData = captionsController.getVideoMetaData(video);
        if (metaData != null) {
            for (Track track : metaData.getAudioTracks()) {
                AudioTrack audioTrack = new AudioTrack();
                audioTrack.setId(String.valueOf(track.getId()));
                audioTrack.setName(track.getLanguageName());
                audioTrack.setLanguageCode(track.getLanguage());
                result.getAudioTrack().add(audioTrack);
            }
        }

        Response res = createResponse();
        res.setVideoInfo(result);
        jaxbWriter.writeResponse(request, response, res);
    }

    @RequestMapping({"/getCaptions", "/getCaptions.view"})
    public ResponseEntity<Resource> getCaptions(Authentication authentication,
            @RequestParam("id") int id,
            @RequestParam(required = false, name = "format") String format,
            HttpServletRequest request) throws Exception {
        HttpServletRequest wrappedRequest = wrapRequest(request);
        getAccessibleVideo(authentication, id);
        try {
            return captionsController.handleRequest(authentication, id, null, format, wrappedRequest);
        } catch (NotFoundException | IllegalArgumentException e) {
            throw new APIException(ErrorCode.NOT_FOUND, e.getMessage());
        }
    }

    private MediaFile getAccessibleVideo(Authentication authentication, int id) throws APIException {
        MediaFile video = mediaFileService.getMediaFile(id);
        if (video == null || !video.isVideo()) {
            throw new APIException(ErrorCode.NOT_FOUND, "Video not found: " + id);
        }
        if (!securityService.isFolderAccessAllowed(video, authentication.getName())) {
            throw new APIException(ErrorCode.NOT_AUTHORIZED, "Access denied to video " + id);
        }
        return video;
    }

    @RequestMapping({"/startScan", "/startScan.view"})
    public void startScan(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        mediaScannerService.scanLibrary();
        getScanStatus(request, response);
    }

    @RequestMapping({"/getScanStatus", "/getScanStatus.view"})
    public void getScanStatus(HttpServletRequest request, HttpServletResponse response) {
        request = wrapRequest(request);
        ScanStatus scanStatus = new ScanStatus();
        scanStatus.setScanning(this.mediaScannerService.isScanning());
        scanStatus.setCount((long) this.mediaScannerService.getScanCount());

        Response res = createResponse();
        res.setScanStatus(scanStatus);
        this.jaxbWriter.writeResponse(request, response, res);
    }

    private HttpServletRequest wrapRequest(HttpServletRequest request) {
        return wrapRequest(request, false);
    }

    private HttpServletRequest wrapRequest(final HttpServletRequest request, boolean jukebox) {
        final Integer playerId = createPlayerIfNecessary(request, jukebox);
        return new HttpServletRequestWrapper(request) {
            @Override
            public String getParameter(String name) {
                // Returns the correct player to be used in PlayerService.getPlayer()
                if ("player".equals(name)) {
                    return playerId == null ? null : String.valueOf(playerId);
                }

                // Support old style ID parameters.
                if ("id".equals(name)) {
                    return mapId(request.getParameter("id"));
                }

                return super.getParameter(name);
            }
        };
    }

    /**
     * Keeps the commons-lang 2 meaning of {@code isNumeric}, which accepted the empty string.
     */
    private static boolean isNumericOrEmpty(String s) {
        return s != null && (s.isEmpty() || StringUtils.isNumeric(s));
    }

    private String mapId(String id) {
        if (id == null || id.startsWith(CoverArtController.ALBUM_COVERART_PREFIX) ||
                id.startsWith(CoverArtController.ARTIST_COVERART_PREFIX) || isNumericOrEmpty(id)) {
            return id;
        }

        try {
            String path = StringUtil.utf8HexDecode(id);
            MediaFile mediaFile = mediaFileService.getMediaFile(path);
            return String.valueOf(mediaFile.getId());
        } catch (Exception x) {
            return id;
        }
    }

    private Response createResponse() {
        return jaxbWriter.createResponse(true);
    }

    private void writeEmptyResponse(HttpServletRequest request, HttpServletResponse response) {
        jaxbWriter.writeResponse(request, response, createResponse());
    }

    /**
     * Returns the current user if they have the given role. Otherwise writes a
     * NOT_AUTHORIZED error to the response and returns {@code null}.
     */
    private org.airsonic.player.domain.User requireRole(HttpServletRequest request, HttpServletResponse response,
            java.util.function.Predicate<org.airsonic.player.domain.User> role, String action) {
        org.airsonic.player.domain.User user = securityService.getCurrentUser(request);
        if (user == null || !role.test(user)) {
            String username = user == null ? "The current user" : user.getUsername();
            error(request, response, ErrorCode.NOT_AUTHORIZED, username + " is not authorized to " + action + ".");
            return null;
        }
        return user;
    }

    public void error(HttpServletRequest request, HttpServletResponse response, ErrorCode code, String message) {
        jaxbWriter.writeErrorResponse(request, response, code, message);
    }

    private Integer createPlayerIfNecessary(HttpServletRequest request, boolean jukebox) {
        String username = request.getRemoteUser();
        String clientId = request.getParameter("c");
        if (jukebox) {
            clientId += "-jukebox";
        }

        List<Player> players = playerService.getPlayersForUserAndClientId(username, clientId);

        // If not found, create it.
        if (players.isEmpty()) {
            Player player = new Player();
            player.setIpAddress(request.getRemoteAddr());
            player.setUsername(username);
            player.setClientId(clientId);
            player.setName(clientId);
            player.setTechnology(jukebox ? PlayerTechnology.JUKEBOX : PlayerTechnology.EXTERNAL_WITH_PLAYLIST);
            playerService.createPlayer(player);
            players = playerService.getPlayersForUserAndClientId(username, clientId);
        }

        // Return the player ID.
        return !players.isEmpty() ? players.get(0).getId() : null;
    }

    public enum ErrorCode {

        GENERIC(0, "A generic error."),
        MISSING_PARAMETER(10, "Required parameter is missing."),
        PROTOCOL_MISMATCH_CLIENT_TOO_OLD(20, "Incompatible Airsonic REST protocol version. Client must upgrade."),
        PROTOCOL_MISMATCH_SERVER_TOO_OLD(30, "Incompatible Airsonic REST protocol version. Server must upgrade."),
        NOT_AUTHENTICATED(40, "Wrong username or password."),
        NOT_AUTHENTICATED_UPGRADE_TO_NON_HASHED(41, "Wrong username or password, but try authenticating via non-hashed password."),
        NOT_AUTHORIZED(50, "User is not authorized for the given operation."),
        NOT_FOUND(70, "Requested data was not found.");

        private final int code;
        private final String message;

        ErrorCode(int code, String message) {
            this.code = code;
            this.message = message;
        }

        public int getCode() {
            return code;
        }

        public String getMessage() {
            return message;
        }
    }
}
