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

import org.airsonic.player.command.CredentialsManagementCommand.AdminControls;
import org.airsonic.player.command.SignInSettingsCommand;
import org.airsonic.player.security.PasswordEncoderConfig;
import org.airsonic.player.service.SecurityService;
import org.airsonic.player.service.SettingsService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Saves the sign-in and password storage sections of the "Users &amp; sign-in" settings page, which is
 * displayed by {@link UserSettingsController}.
 */
@Controller
public class SignInSettingsController {

    private static final String REDIRECT_TO_SETTINGS = "redirect:/userSettings.view";
    private static final String ADMIN_CONTROLS = "adminControls";

    private final SettingsService settingsService;
    private final SecurityService securityService;

    public SignInSettingsController(SettingsService settingsService, SecurityService securityService) {
        this.settingsService = settingsService;
        this.securityService = securityService;
    }

    /** Adds what the two sections display, except for values that were refused and are shown again. */
    static void addToModel(Model model, SettingsService settingsService, SecurityService securityService) {
        model.addAttribute("signIn", createSignInCommand(settingsService));
        if (!model.containsAttribute(ADMIN_CONTROLS)) {
            model.addAttribute(ADMIN_CONTROLS, createAdminControls(settingsService, securityService));
        }
        model.addAttribute("decodableEncoders", PasswordEncoderConfig.NONLEGACY_DECODABLE_ENCODERS);
        model.addAttribute("nonDecodableEncoders", PasswordEncoderConfig.NONLEGACY_NONDECODABLE_ENCODERS);
        model.addAttribute("encoderAliases", CredentialsManagementController.ENCODER_ALIASES);
    }

    private static SignInSettingsCommand createSignInCommand(SettingsService settingsService) {
        SignInSettingsCommand command = new SignInSettingsCommand();
        command.setSessionDuration(settingsService.getSessionDuration());
        command.setLdapEnabled(settingsService.isLdapEnabled());
        command.setLdapUrl(settingsService.getLdapUrl());
        command.setLdapSearchFilter(settingsService.getLdapSearchFilter());
        command.setLdapManagerDn(settingsService.getLdapManagerDn());
        command.setLdapAutoShadowing(settingsService.isLdapAutoShadowing());
        command.setBrand(settingsService.getBrand());
        command.setSmtpServer(settingsService.getSmtpServer());
        command.setSmtpEncryption(settingsService.getSmtpEncryption());
        command.setSmtpPort(settingsService.getSmtpPort());
        command.setSmtpUser(settingsService.getSmtpUser());
        command.setSmtpFrom(settingsService.getSmtpFrom());
        command.setCaptchaEnabled(settingsService.isCaptchaEnabled());
        command.setRecaptchaSiteKey(settingsService.getRecaptchaSiteKey());
        return command;
    }

    private static AdminControls createAdminControls(SettingsService settingsService, SecurityService securityService) {
        return new AdminControls(
                securityService.checkLegacyCredsPresent(),
                securityService.checkOpenCredsPresent(),
                securityService.checkDefaultAdminCredsPresent(),
                settingsService.getJWTKey(),
                settingsService.getEncryptionPassword(),
                settingsService.getEncryptionSalt(),
                settingsService.getNonDecodablePasswordEncoder(),
                settingsService.getDecodablePasswordEncoder(),
                settingsService.getPreferNonDecodablePasswords());
    }

    /** The submitted form is bound on top of the current values, so refused values are shown again with the system checks. */
    @ModelAttribute(ADMIN_CONTROLS)
    protected AdminControls currentAdminControls() {
        return createAdminControls(settingsService, securityService);
    }

    @PostMapping("/userSettings/signIn")
    protected String saveSignIn(@ModelAttribute("signIn") SignInSettingsCommand command, RedirectAttributes redirectAttributes) {
        settingsService.setSessionDuration(command.getSessionDuration());
        settingsService.setLdapEnabled(command.isLdapEnabled());
        settingsService.setLdapUrl(command.getLdapUrl());
        settingsService.setLdapSearchFilter(command.getLdapSearchFilter());
        settingsService.setLdapManagerDn(command.getLdapManagerDn());
        settingsService.setLdapAutoShadowing(command.isLdapAutoShadowing());

        if (StringUtils.isNotEmpty(command.getLdapManagerPassword())) {
            settingsService.setLdapManagerPassword(command.getLdapManagerPassword());
        }

        settingsService.setSmtpServer(command.getSmtpServer());
        settingsService.setSmtpEncryption(command.getSmtpEncryption());
        settingsService.setSmtpPort(command.getSmtpPort());
        settingsService.setSmtpUser(command.getSmtpUser());
        settingsService.setSmtpFrom(command.getSmtpFrom());

        if (StringUtils.isNotEmpty(command.getSmtpPassword())) {
            settingsService.setSmtpPassword(command.getSmtpPassword());
        }

        settingsService.setCaptchaEnabled(command.isCaptchaEnabled());
        settingsService.setRecaptchaSiteKey(command.getRecaptchaSiteKey());
        if (StringUtils.isNotEmpty(command.getRecaptchaSecretKey())) {
            settingsService.setRecaptchaSecretKey(command.getRecaptchaSecretKey());
        }

        settingsService.save();

        redirectAttributes.addFlashAttribute("settings_toast", true);
        return REDIRECT_TO_SETTINGS;
    }

    @PostMapping("/userSettings/passwords")
    protected String savePasswordStorage(@Validated @ModelAttribute(ADMIN_CONTROLS) AdminControls ac,
            BindingResult br, RedirectAttributes redirectAttributes) {
        if (br.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.adminControls", br);
            redirectAttributes.addFlashAttribute(ADMIN_CONTROLS, ac);
            return REDIRECT_TO_SETTINGS;
        }

        boolean success = true;

        if (ac.getMigrateLegacyCredsToNonLegacyDefault()) {
            success = securityService.migrateLegacyCredsToNonLegacy(false);
        } else if (ac.getMigrateLegacyCredsToNonLegacyDecodableOnly()) {
            success = securityService.migrateLegacyCredsToNonLegacy(true);
        }

        boolean saveSettings = false;
        if (ac.getJwtKeyChanged()) {
            settingsService.setJWTKey(ac.getJwtKey());
            saveSettings = true;
        }

        if (ac.getEncryptionKeyChanged()) {
            settingsService.setEncryptionPassword(ac.getEncryptionKey());
            saveSettings = true;
        }

        if (ac.getNonDecodableEncoderChanged()) {
            settingsService.setNonDecodablePasswordEncoder(ac.getNonDecodableEncoder());
            saveSettings = true;
        }

        if (ac.getDecodableEncoderChanged()) {
            settingsService.setDecodablePasswordEncoder(ac.getDecodableEncoder());
            saveSettings = true;
        }

        if (ac.getNonDecodablePreferenceChanged()) {
            settingsService.setPreferNonDecodablePasswords(ac.getPreferNonDecodable());
            saveSettings = true;
        }

        if (saveSettings) {
            settingsService.save();
        }

        redirectAttributes.addFlashAttribute("settings_toast", success);

        return REDIRECT_TO_SETTINGS;
    }
}
