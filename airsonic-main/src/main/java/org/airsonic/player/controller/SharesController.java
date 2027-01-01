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
package org.airsonic.player.controller;

import org.airsonic.player.domain.MediaFile;
import org.airsonic.player.domain.MusicFolder;
import org.airsonic.player.domain.User;
import org.airsonic.player.domain.entity.Share;
import org.airsonic.player.service.MediaFileService;
import org.airsonic.player.service.MediaFolderService;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.ShareService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.ServletRequestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpServletRequest;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Controller for the "Share &amp; upload" page: the shares of the user, and uploading music.
 *
 * @author Sindre Mehus
 */
@Controller
@RequestMapping({"/shares", "/shares.view"})
public class SharesController {

    private final ShareService shareService;
    private final SecurityService securityService;
    private final MediaFileService mediaFileService;
    private final MediaFolderService mediaFolderService;
    private final UploadDirectoryResolver uploadDirectoryResolver;

    public SharesController(ShareService shareService, SecurityService securityService,
            MediaFileService mediaFileService, MediaFolderService mediaFolderService,
            UploadDirectoryResolver uploadDirectoryResolver) {
        this.shareService = shareService;
        this.securityService = securityService;
        this.mediaFileService = mediaFileService;
        this.mediaFolderService = mediaFolderService;
        this.uploadDirectoryResolver = uploadDirectoryResolver;
    }

    @GetMapping
    public String doGet(HttpServletRequest request, Model model) {

        User user = securityService.requireCurrentUser(request);
        boolean sharesAllowed = request.isUserInRole(User.Role.SHARE.name()) || request.isUserInRole(User.Role.SETTINGS.name());
        boolean uploadAllowed = request.isUserInRole(User.Role.UPLOAD.name());

        Map<String, Object> map = new HashMap<>();
        map.put("user", user);
        map.put("sharesAllowed", sharesAllowed);
        map.put("uploadAllowed", uploadAllowed);
        if (sharesAllowed) {
            map.put("shareInfos", getShareInfos(request));
        }
        if (uploadAllowed) {
            map.put("uploadDirectory", uploadDirectoryResolver.resolve(user));
            map.put("uploadOpen", !sharesAllowed || request.getParameter("upload") != null);
        }

        model.addAttribute("model", map);
        return "shares";
    }

    @PostMapping
    public String doPost(HttpServletRequest request, RedirectAttributes redirectAttributes) {
        handleParameters(request);

        redirectAttributes.addFlashAttribute("settings_toast", true);

        return "redirect:shares.view";
    }

    private void handleParameters(HttpServletRequest request) {
        User user = securityService.requireCurrentUser(request);
        for (Share share : shareService.getSharesForUser(user)) {
            int id = share.getId();

            String description = getParameter(request, "description", id);
            boolean delete = getParameter(request, "delete", id) != null;
            String expireIn = getParameter(request, "expireIn", id);

            if (delete) {
                shareService.deleteShare(id);
            } else {
                if (expireIn != null) {
                    share.setExpires(parseExpireIn(expireIn));
                }
                // shares without accessible files are not on the page, so nothing was entered for them
                if (request.getParameter("description[" + id + "]") != null) {
                    share.setDescription(description);
                }
                shareService.updateShare(share);
            }
        }

        boolean deleteExpired = ServletRequestUtils.getBooleanParameter(request, "deleteExpired", false);
        if (deleteExpired) {
            deleteExpiredShares(user);
        }
    }

    private void deleteExpiredShares(User user) {
        Instant now = Instant.now();
        for (Share share : shareService.getSharesForUser(user)) {
            Instant expires = share.getExpires();
            if (expires != null && expires.isBefore(now)) {
                shareService.deleteShare(share.getId());
            }
        }
    }

    private List<ShareInfo> getShareInfos(HttpServletRequest request) {
        List<ShareInfo> result = new ArrayList<>();
        User user = securityService.requireCurrentUser(request);
        List<MusicFolder> musicFolders = mediaFolderService.getMusicFoldersForUser(user.getUsername());

        for (Share share : shareService.getSharesForUser(user)) {
            List<MediaFile> files = shareService.getSharedFiles(share.getId(), musicFolders);
            if (!files.isEmpty()) {
                MediaFile file = files.get(0);
                result.add(new ShareInfo(shareService.getShareUrl(request, share), share, file.isDirectory() ? file :
                        mediaFileService
                        .getParentOf(file)));
            }
        }
        return result;
    }


    private String getParameter(HttpServletRequest request, String name, int id) {
        return StringUtils.trimToNull(request.getParameter(name + "[" + id + "]"));
    }

    private Instant parseExpireIn(String expireIn) {
        long days = Long.parseLong(expireIn);
        if (days == 0L) {
            return null;
        }

        return Instant.now().plus(days, ChronoUnit.DAYS);
    }

    public static class ShareInfo {
        private final String shareUrl;
        private final Share share;
        private final MediaFile dir;

        public ShareInfo(String shareUrl, Share share, MediaFile dir) {
            this.shareUrl = shareUrl;
            this.share = share;
            this.dir = dir;
        }

        public Share getShare() {
            return share;
        }

        public String getShareUrl() {
            return shareUrl;
        }

        public MediaFile getDir() {
            return dir;
        }
    }
}
