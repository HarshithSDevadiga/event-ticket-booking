package com.example.eventticket.config;

import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import com.example.eventticket.repository.UserRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminInitializerTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    private AdminInitializer initializer(String name, String email, String password) {
        return new AdminInitializer(new AdminProperties(name, email, password), userRepository, passwordEncoder, validator);
    }

    @Test
    void doesNothingWhenBootstrapIsUnsetAndNoAdminExists() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(false);

        assertThatCode(() -> initializer(null, null, null).run(null)).doesNotThrowAnyException();

        verify(userRepository).existsByRole(Role.ADMIN);
        verifyNoMoreInteractions(userRepository);
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void treatsBlankBootstrapValuesAsUnset() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(true);

        assertThatCode(() -> initializer("   ", "  ", "").run(null)).doesNotThrowAnyException();

        verify(userRepository).existsByRole(Role.ADMIN);
        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void skipsBootstrapWhenAnAdminAlreadyExists() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(true);

        assertThatCode(() -> initializer("Event Admin", "admin@example.com", "StrongPass1!").run(null))
                .doesNotThrowAnyException();

        verify(userRepository).existsByRole(Role.ADMIN);
        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void rejectsPartiallyConfiguredBootstrapValues() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(false);
        String expected = "ADMIN_NAME, ADMIN_EMAIL and ADMIN_PASSWORD must all be set to create the first admin";

        assertThatThrownBy(() -> initializer("Event Admin", "admin@example.com", null).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(expected);
        assertThatThrownBy(() -> initializer("Event Admin", "", "StrongPass1!").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(expected);
        assertThatThrownBy(() -> initializer("  ", "admin@example.com", "StrongPass1!").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(expected);
        assertThatThrownBy(() -> initializer(null, "admin@example.com", " ").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(expected);

        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void rejectsPartialBootstrapEvenWhenAnAdminAlreadyExists() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(true);

        assertThatThrownBy(() -> initializer("Event Admin", null, "StrongPass1!").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ADMIN_NAME, ADMIN_EMAIL and ADMIN_PASSWORD must all be set to create the first admin");

        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void createsFirstAdminWhenBootstrapIsValid() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(false);
        when(userRepository.existsByEmail("admin@example.com")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass1!")).thenReturn("encoded-admin");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        initializer("  Event Admin  ", "  Admin@Example.COM ", "StrongPass1!").run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).existsByRole(Role.ADMIN);
        verify(userRepository).existsByEmail("admin@example.com");
        verify(userRepository).save(captor.capture());
        verifyNoMoreInteractions(userRepository);

        User saved = captor.getValue();
        assertThat(saved.getName()).isEqualTo("Event Admin");
        assertThat(saved.getEmail()).isEqualTo("admin@example.com");
        assertThat(saved.getPasswordHash()).isEqualTo("encoded-admin");
        assertThat(saved.getRole()).isEqualTo(Role.ADMIN);
        verify(passwordEncoder).encode("StrongPass1!");
    }

    @Test
    void rejectsInvalidBootstrapValuesBeforeTouchingTheDatabase() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(false);

        assertThatThrownBy(() -> initializer("Event Admin", "not-an-email", "short").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Invalid admin bootstrap configuration: email: Email must be valid; "
                        + "password: Password must be between 8 and 72 characters");

        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void rejectsBootstrapEmailAlreadyRegisteredAsNonAdmin() {
        when(userRepository.existsByRole(Role.ADMIN)).thenReturn(false);
        when(userRepository.existsByEmail("admin@example.com")).thenReturn(true);

        assertThatThrownBy(() -> initializer("Event Admin", "admin@example.com", "StrongPass1!").run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Cannot create the first admin: admin@example.com is already registered as a non-admin user");

        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }
}
