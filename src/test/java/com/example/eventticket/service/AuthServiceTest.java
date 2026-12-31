package com.example.eventticket.service;

import com.example.eventticket.dto.AuthResponse;
import com.example.eventticket.dto.LoginRequest;
import com.example.eventticket.dto.RegisterRequest;
import com.example.eventticket.dto.UserResponse;
import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.exception.UnauthorizedException;
import com.example.eventticket.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String DUMMY_PASSWORD = "dummy-password-for-timing-protection";
    private static final String DUMMY_HASH = "dummy-hash";

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(DUMMY_PASSWORD)).thenReturn(DUMMY_HASH);
        authService = new AuthService(userRepository, passwordEncoder, jwtService);
    }

    // ----- register -----

    @Test
    void registerTrimsNameLowercasesEmailAndAlwaysCreatesUserRole() {
        when(userRepository.existsByEmail("asha@example.com")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("encoded-hash");
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 11L);
            return saved;
        });
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);

        UserResponse response = authService.register(
                new RegisterRequest("  Asha Rao  ", "  Asha@Example.COM ", "secret123"));

        assertThat(response.id()).isEqualTo(11L);
        assertThat(response.name()).isEqualTo("Asha Rao");
        assertThat(response.email()).isEqualTo("asha@example.com");
        assertThat(response.role()).isEqualTo(Role.USER);

        verify(userRepository).saveAndFlush(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getName()).isEqualTo("Asha Rao");
        assertThat(saved.getEmail()).isEqualTo("asha@example.com");
        assertThat(saved.getPasswordHash()).isEqualTo("encoded-hash");
        assertThat(saved.getRole()).isEqualTo(Role.USER);
    }

    @Test
    void registerRejectsDuplicateEmailAfterNormalization() {
        when(userRepository.existsByEmail("asha@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Asha Rao", "ASHA@example.com", "secret123")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Email is already registered");

        verify(passwordEncoder, never()).encode("secret123");
        verify(userRepository, never()).saveAndFlush(any(User.class));
        verifyNoInteractions(jwtService);
    }

    @Test
    void registerTranslatesConcurrentDuplicateInsertIntoConflict() {
        when(userRepository.existsByEmail("asha@example.com")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("encoded-hash");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("uk_users_email"));

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Asha Rao", "asha@example.com", "secret123")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Email is already registered");
    }

    // ----- login -----

    @Test
    void loginReturnsTokenAndUserForValidCredentials() {
        User user = user(11L, "Asha Rao", "asha@example.com", "stored-hash", Role.USER);
        when(userRepository.findByEmail("asha@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret123", "stored-hash")).thenReturn(true);
        when(jwtService.issue(user)).thenReturn(new JwtService.IssuedToken("jwt-token", 86400L));

        AuthResponse response = authService.login(new LoginRequest("  Asha@Example.COM ", "secret123"));

        assertThat(response.token()).isEqualTo("jwt-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(86400L);
        assertThat(response.user().id()).isEqualTo(11L);
        assertThat(response.user().name()).isEqualTo("Asha Rao");
        assertThat(response.user().email()).isEqualTo("asha@example.com");
        assertThat(response.user().role()).isEqualTo(Role.USER);
        verify(userRepository).findByEmail("asha@example.com");
        verify(passwordEncoder).matches("secret123", "stored-hash");
        verify(jwtService).issue(user);
    }

    @Test
    void loginRunsDummyPasswordCheckForUnknownEmail() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.matches("whatever", DUMMY_HASH)).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@example.com", "whatever")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid email or password");

        verify(passwordEncoder).matches("whatever", DUMMY_HASH);
        verifyNoInteractions(jwtService);
    }

    @Test
    void loginRejectsWrongPasswordWithSameMessageAsUnknownEmail() {
        User user = user(11L, "Asha Rao", "asha@example.com", "stored-hash", Role.USER);
        when(userRepository.findByEmail("asha@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong-password", "stored-hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("asha@example.com", "wrong-password")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid email or password");

        verifyNoInteractions(jwtService);
    }

    // ----- me -----

    @Test
    void meReturnsCurrentUserForNormalizedEmail() {
        User user = user(11L, "Asha Rao", "asha@example.com", "stored-hash", Role.ADMIN);
        when(userRepository.findByEmail("asha@example.com")).thenReturn(Optional.of(user));

        UserResponse response = authService.me("  Asha@Example.COM ");

        assertThat(response.id()).isEqualTo(11L);
        assertThat(response.name()).isEqualTo("Asha Rao");
        assertThat(response.email()).isEqualTo("asha@example.com");
        assertThat(response.role()).isEqualTo(Role.ADMIN);
    }

    @Test
    void meRejectsMissingEmailWithoutTouchingRepository() {
        assertThatThrownBy(() -> authService.me(null))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid access token");
        assertThatThrownBy(() -> authService.me("   "))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid access token");

        verifyNoInteractions(userRepository);
    }

    @Test
    void meRejectsUnknownUser() {
        when(userRepository.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.me("ghost@example.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");
    }

    // ----- normalizeEmail -----

    @Test
    void normalizeEmailTrimsAndLowercases() {
        assertThat(AuthService.normalizeEmail("  MiXeD.Case+Tag@Example.COM  ")).isEqualTo("mixed.case+tag@example.com");
        assertThat(AuthService.normalizeEmail("already@lower.test")).isEqualTo("already@lower.test");
    }

    private static User user(Long id, String name, String email, String hash, Role role) {
        User user = new User(name, email, hash, role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
