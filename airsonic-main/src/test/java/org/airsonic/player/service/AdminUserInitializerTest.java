package org.airsonic.player.service;

import org.airsonic.player.domain.User;
import org.airsonic.player.domain.User.Role;
import org.airsonic.player.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUserInitializerTest {

    @Mock
    private SecurityService securityService;
    @Mock
    private UserRepository userRepository;
    @InjectMocks
    private AdminUserInitializer initializer;

    @Test
    void createsTheAdminWithTheConfiguredPassword() {
        initializer.createAdminUserIfNotExists("configured");

        ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
        verify(securityService).createUser(user.capture(), eq("configured"), eq(SecurityService.ADMIN_CRED_FROM_ENV_COMMENT));
        assertEquals(User.USERNAME_ADMIN, user.getValue().getUsername());
        assertEquals(Set.of(Role.values()), user.getValue().getRoles());
    }

    @Test
    void generatesAPasswordWhenNoneIsConfigured() {
        initializer.createAdminUserIfNotExists(" ");

        verify(securityService).createUser(any(), matches("[0-9A-Za-z]{30}"), eq(SecurityService.ADMIN_CRED_GENERATED_COMMENT));
    }

    @Test
    void keepsAnExistingAdmin() {
        when(userRepository.existsById(User.USERNAME_ADMIN)).thenReturn(true);

        initializer.createAdminUserIfNotExists("configured");

        verifyNoInteractions(securityService);
    }

    @Test
    void aFailureDoesNotStopTheServer() {
        doThrow(new IllegalStateException("database")).when(securityService).createUser(any(), any(), any());

        assertDoesNotThrow(() -> initializer.createAdminUserIfNotExists("configured"));
    }
}
