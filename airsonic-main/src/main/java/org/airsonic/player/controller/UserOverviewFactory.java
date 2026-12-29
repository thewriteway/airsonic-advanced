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
package org.airsonic.player.controller;

import org.airsonic.player.domain.Player;
import org.airsonic.player.domain.Playlist;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.UserCredential;
import org.airsonic.player.domain.entity.Share;
import org.airsonic.player.repository.PlaylistRepository;
import org.airsonic.player.repository.ShareRepository;
import org.airsonic.player.service.PlayerService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.util.StringUtil;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/** Collects what administrators see about a user on the users page. */
@Component
public class UserOverviewFactory {

    /** Comments of the credentials that were saved together with the user itself. */
    private static final List<String> CREATION_COMMENTS = List.of(SecurityService.NEW_USER_CRED_COMMENT,
            SecurityService.ADMIN_CRED_GENERATED_COMMENT, SecurityService.ADMIN_CRED_FROM_ENV_COMMENT, SecurityService.GUEST_CRED_COMMENT);

    private final SecurityService securityService;
    private final PlayerService playerService;
    private final PlaylistRepository playlistRepository;
    private final ShareRepository shareRepository;

    public UserOverviewFactory(SecurityService securityService, PlayerService playerService,
            PlaylistRepository playlistRepository, ShareRepository shareRepository) {
        this.securityService = securityService;
        this.playerService = playerService;
        this.playlistRepository = playlistRepository;
        this.shareRepository = shareRepository;
    }

    /**
     * @param since      when the user was created, or the oldest trace of them, or null
     * @param sinceExact whether since is when the user was created
     * @param age        the time from since until today, or null
     * @param lastPlayed when one of their players last played something, or null
     */
    public record UserOverview(LocalDate since, boolean sinceExact, Period age, Instant lastPlayed, int players,
            int playlists, int shares, String streamed, String downloaded, String uploaded) {
    }

    UserOverview create(User user, Locale locale) {
        String username = user.getUsername();
        List<UserCredential> credentials = securityService.getCredentials(username, UserCredential.App.values());
        List<Playlist> playlists = playlistRepository.findByUsername(username);
        List<Share> shares = shareRepository.findByUsername(username);
        List<Player> players = playerService.getPlayersForUser(username);

        // The user itself has no date. The first password has the same one, unless it was removed or
        // the user is older than this table, in which case something else of the user may be older.
        Instant created = oldest(credentials.stream().filter(UserOverviewFactory::savedWithUser).map(UserCredential::getCreated));
        Instant trace = oldest(Stream.of(credentials.stream().map(UserCredential::getCreated),
                playlists.stream().map(Playlist::getCreated), shares.stream().map(Share::getCreated)).flatMap(s -> s));
        boolean exact = created != null && created.equals(trace);
        LocalDate since = trace == null ? null : LocalDate.ofInstant(trace, ZoneId.systemDefault());

        return new UserOverview(since, exact, since == null ? null : Period.between(since, LocalDate.now(ZoneId.systemDefault())),
                // the type is only known once a player has played something
                players.stream().filter(p -> p.getType() != null).map(Player::getLastSeen).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null),
                players.size(), playlists.size(), shares.size(), StringUtil.formatBytes(user.getBytesStreamed(), locale),
                StringUtil.formatBytes(user.getBytesDownloaded(), locale), StringUtil.formatBytes(user.getBytesUploaded(), locale));
    }

    private static boolean savedWithUser(UserCredential credential) {
        // later changes are added to the end of the comment
        return credential.getComment() != null && CREATION_COMMENTS.stream().anyMatch(credential.getComment()::startsWith);
    }

    private static Instant oldest(Stream<Instant> instants) {
        return instants.filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
    }
}
