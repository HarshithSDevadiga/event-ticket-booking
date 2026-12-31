package com.example.eventticket.config;

import com.example.eventticket.dto.RegisterRequest;
import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import com.example.eventticket.repository.UserRepository;
import com.example.eventticket.service.AuthService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminInitializer.class);

    private final AdminProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;

    public AdminInitializer(AdminProperties properties, UserRepository userRepository,
                            PasswordEncoder passwordEncoder, Validator validator) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
    }

    @Override
    public void run(ApplicationArguments args) {
        String name = properties.name() == null ? "" : properties.name().trim();
        String email = properties.email() == null ? "" : AuthService.normalizeEmail(properties.email());
        String password = properties.password() == null ? "" : properties.password();
        boolean anyConfigured = !name.isEmpty() || !email.isEmpty() || !password.isEmpty();
        boolean adminExists = userRepository.existsByRole(Role.ADMIN);

        if (!anyConfigured) {
            if (adminExists) {
                log.info("Admin account already exists; bootstrap variables are not needed");
            } else {
                log.warn("No ADMIN account exists and ADMIN_NAME, ADMIN_EMAIL and ADMIN_PASSWORD are not set");
            }
            return;
        }

        if (name.isEmpty() || email.isEmpty() || password.isEmpty()) {
            throw new IllegalStateException(
                    "ADMIN_NAME, ADMIN_EMAIL and ADMIN_PASSWORD must all be set to create the first admin");
        }

        if (adminExists) {
            log.info("Admin account already exists; skipping admin bootstrap");
            return;
        }

        RegisterRequest candidate = new RegisterRequest(name, email, password);
        Set<ConstraintViolation<RegisterRequest>> violations = validator.validate(candidate);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            throw new IllegalStateException("Invalid admin bootstrap configuration: " + details);
        }

        if (userRepository.existsByEmail(email)) {
            throw new IllegalStateException(
                    "Cannot create the first admin: " + email + " is already registered as a non-admin user");
        }

        userRepository.save(new User(name, email, passwordEncoder.encode(password), Role.ADMIN));
        log.info("Created initial admin account {}", email);
    }
}
