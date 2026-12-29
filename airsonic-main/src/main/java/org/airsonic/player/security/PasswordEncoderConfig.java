package org.airsonic.player.security;

import org.airsonic.player.service.JWTSecurityService;
import org.airsonic.player.service.SettingsService;
import org.apache.commons.codec.binary.Base16;
import org.apache.commons.collections4.SetUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.security.crypto.password.*;
import org.springframework.security.crypto.scrypt.SCryptPasswordEncoder;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.airsonic.player.security.MultipleCredsMatchingAuthenticationProvider.SALT_TOKEN_MECHANISM_SPECIALIZATION;

@Configuration
public class PasswordEncoderConfig {

    private static final Logger LOG = LoggerFactory.getLogger(PasswordEncoderConfig.class);

    @Autowired
    private SettingsService settingsService;

    private static final String AES_GCM_ENCODER = "encrypted-AES-GCM";

    private static final Map<String, PasswordEncoder> CONFIGURED_ENCODERS = new HashMap<>(Map.of(
            "bcrypt", new BCryptPasswordEncoder(),
            "pbkdf2", Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8(),
            "scrypt", SCryptPasswordEncoder.defaultsForSpringSecurity_v5_8(),
            "argon2", Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8(),

            // AES-GCM encrypted encoder (secure two-way encryption when needed)
            AES_GCM_ENCODER, new AesGcmPasswordEncoder(), // placeholder (real instance created below)
            AES_GCM_ENCODER + SALT_TOKEN_MECHANISM_SPECIALIZATION,
                    new SaltedTokenPasswordEncoder(new AesGcmPasswordEncoder()))); // placeholder (real instance created below)

    /** Read-only view of the encoders by their id. */
    public static final Map<String, PasswordEncoder> ENCODERS = Collections.unmodifiableMap(CONFIGURED_ENCODERS);

    public static final Set<String> NONLEGACY_ENCODERS = ENCODERS.keySet().stream()
            .filter(e -> !Strings.CS.containsAny(e, "legacy", SALT_TOKEN_MECHANISM_SPECIALIZATION))
            .collect(Collectors.toSet());
    public static final Set<String> DECODABLE_ENCODERS = Set.of(AES_GCM_ENCODER);
    public static final Set<String> NONLEGACY_DECODABLE_ENCODERS = SetUtils.intersection(DECODABLE_ENCODERS,
            NONLEGACY_ENCODERS);
    public static final Set<String> NONLEGACY_NONDECODABLE_ENCODERS = SetUtils.difference(NONLEGACY_ENCODERS,
            DECODABLE_ENCODERS);

    public static final Set<String> OPENTEXT_ENCODERS = Set.of();

    @Bean
    public PasswordEncoder passwordEncoder() {
        boolean generatedKeys = false;

        String encryptionKeyPass = settingsService.getEncryptionPassword();
        if (StringUtils.isBlank(encryptionKeyPass)) {
            LOG.warn("Generating new encryption key password");
            encryptionKeyPass = JWTSecurityService.generateKey();
            settingsService.setEncryptionPassword(encryptionKeyPass);
            generatedKeys = true;
        }

        String encryptionKeySalt = settingsService.getEncryptionSalt();
        if (StringUtils.isBlank(encryptionKeySalt)) {
            LOG.warn("Generating new encryption key salt");
            Base16 base16 = new Base16();
            encryptionKeySalt = base16.encodeToString(KeyGenerators.secureRandom(16).generateKey());
            settingsService.setEncryptionSalt(encryptionKeySalt);
            generatedKeys = true;
        }

        if (generatedKeys) {
            settingsService.save();
        }

        AesGcmPasswordEncoder encoder = new AesGcmPasswordEncoder(encryptionKeyPass, encryptionKeySalt);
        CONFIGURED_ENCODERS.put(AES_GCM_ENCODER, encoder);
        CONFIGURED_ENCODERS.put(AES_GCM_ENCODER + SALT_TOKEN_MECHANISM_SPECIALIZATION,
                new SaltedTokenPasswordEncoder(encoder));

        // Force the use of argon2 as the default encoder
        DelegatingPasswordEncoder pEncoder = new DelegatingPasswordEncoder("argon2", ENCODERS) {
            @Override
            protected boolean upgradeEncodingNonNull(String prefixEncodedPassword) {
                // Leave decodable credentials alone: the user opted into two-way encryption
                // (required for salted-token auth used by Subsonic apps) and promoting them
                // to a one-way hash would silently revoke that capability
                if (DECODABLE_ENCODERS.stream().anyMatch(e -> prefixEncodedPassword.startsWith("{" + e + "}"))) {
                    return false;
                }
                // Promote everything else (legacy, bcrypt, ...) to argon2
                return !prefixEncodedPassword.startsWith("{argon2}");
            }
        };

        pEncoder.setDefaultPasswordEncoderForMatches(new PasswordEncoder() {
            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                return false;
            }

            @Override
            public String encode(CharSequence rawPassword) {
                return null;
            }
        });

        return pEncoder;
    }
}