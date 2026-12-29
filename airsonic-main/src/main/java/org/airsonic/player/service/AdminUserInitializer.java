package org.airsonic.player.service;

import org.airsonic.player.domain.User;
import org.airsonic.player.domain.User.Role;
import org.airsonic.player.repository.UserRepository;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.RandomStringGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Ensures at startup that an administrative account exists.
 * <p>
 * This is a component of its own so that {@link SecurityService#createUser} is called from outside its class and runs
 * in a transaction: either the whole account is stored or nothing is.
 */
@Component
public class AdminUserInitializer implements SmartInitializingSingleton {

    private static final Logger LOG = LoggerFactory.getLogger(AdminUserInitializer.class);

    private final SecurityService securityService;
    private final UserRepository userRepository;

    public AdminUserInitializer(SecurityService securityService, UserRepository userRepository) {
        this.securityService = securityService;
        this.userRepository = userRepository;
    }

    @Override
    public void afterSingletonsInstantiated() {
        createAdminUserIfNotExists(System.getenv("AIRSONIC_ADMIN_PASSWORD"));
    }

    /**
     * Creates the admin user if there is none, with the given password or, if it is blank, a strong random one.
     * <p>
     * The generated password is logged once at startup so the operator can retrieve it. This behavior provides a secure
     * alternative to hard-coded credentials embedded in migrations or source.
     */
    void createAdminUserIfNotExists(String configuredPassword) {
        try {
            if (userRepository.existsById(User.USERNAME_ADMIN)) {
                return;
            }

            boolean configured = StringUtils.isNotBlank(configuredPassword);
            String password = configured ? configuredPassword : generatePassword();

            User admin = new User(User.USERNAME_ADMIN, null);
            admin.setRoles(Set.of(Role.values()));
            securityService.createUser(admin, password,
                    configured ? SecurityService.ADMIN_CRED_FROM_ENV_COMMENT : SecurityService.ADMIN_CRED_GENERATED_COMMENT);

            if (configured) {
                LOG.info("Created admin user '{}' using password from AIRSONIC_ADMIN_PASSWORD environment variable.", User.USERNAME_ADMIN);
            } else {
                LOG.warn("Created admin user '{}' with generated password: {}. Change this password immediately.", User.USERNAME_ADMIN, password);
            }
        } catch (Exception e) {
            LOG.warn("Failed to ensure admin user exists:", e);
        }
    }

    private static String generatePassword() {
        return new RandomStringGenerator.Builder().withinRange('0', 'z').filteredBy(Character::isLetterOrDigit).get()
                .generate(30);
    }
}
