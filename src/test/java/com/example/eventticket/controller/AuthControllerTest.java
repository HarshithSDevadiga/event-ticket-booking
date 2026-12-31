package com.example.eventticket.controller;

import com.example.eventticket.config.SecurityConfig;
import com.example.eventticket.dto.AuthResponse;
import com.example.eventticket.dto.RegisterRequest;
import com.example.eventticket.dto.UserResponse;
import com.example.eventticket.entity.Role;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.UnauthorizedException;
import com.example.eventticket.security.RestAccessDeniedHandler;
import com.example.eventticket.security.RestAuthenticationEntryPoint;
import com.example.eventticket.service.AuthService;
import com.example.eventticket.support.TestJwtConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, TestJwtConfig.class})
class AuthControllerTest {

    private static final String REGISTER_BODY = """
            {"name":"Asha Rao","email":"asha@example.com","password":"secret123"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    private static JwtRequestPostProcessor userToken() {
        return jwt()
                .jwt(j -> j.subject("asha@example.com")
                        .claim("uid", 7L)
                        .claim("name", "Asha Rao")
                        .claim("role", "USER"))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Test
    void registerReturns201WithoutSecretsAndAlwaysCreatesUser() throws Exception {
        UserResponse created = new UserResponse(11L, "Asha Rao", "asha@example.com", Role.USER);
        when(authService.register(new RegisterRequest("Asha Rao", "asha@example.com", "secret123")))
                .thenReturn(created);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Asha Rao","email":"asha@example.com","password":"secret123","role":"ADMIN"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.email").value("asha@example.com"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist());

        verify(authService).register(new RegisterRequest("Asha Rao", "asha@example.com", "secret123"));
    }

    @Test
    void registerRejectsInvalidFieldsWithSortedFieldErrors() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"not-an-email","password":"short"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.path").value("/api/auth/register"))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.fieldErrors.length()").value(3))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Email must be valid"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("name"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Name is required"))
                .andExpect(jsonPath("$.fieldErrors[2].field").value("password"))
                .andExpect(jsonPath("$.fieldErrors[2].message").value("Password must be between 8 and 72 characters"));

        verifyNoInteractions(authService);
    }

    @Test
    void registerRejectsMissingFields() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(3))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Email is required"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("name"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Name is required"))
                .andExpect(jsonPath("$.fieldErrors[2].field").value("password"))
                .andExpect(jsonPath("$.fieldErrors[2].message").value("Password is required"));

        verifyNoInteractions(authService);
    }

    @Test
    void registerRejectsMalformedOrMissingBody() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));

        verifyNoInteractions(authService);
    }

    @Test
    void registerRejectsUnsupportedContentType() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(REGISTER_BODY))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.message").value("Content type is not supported. Use application/json"));

        verifyNoInteractions(authService);
    }

    @Test
    void registerReturns409WhenEmailIsAlreadyRegistered() throws Exception {
        when(authService.register(any(RegisterRequest.class)))
                .thenThrow(new ConflictException("Email is already registered"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REGISTER_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Email is already registered"))
                .andExpect(jsonPath("$.path").value("/api/auth/register"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void loginReturnsTokenAndUser() throws Exception {
        AuthResponse response = new AuthResponse(
                "jwt-token",
                "Bearer",
                86400,
                new UserResponse(11L, "Asha Rao", "asha@example.com", Role.USER));
        when(authService.login(new com.example.eventticket.dto.LoginRequest("asha@example.com", "secret123")))
                .thenReturn(response);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"asha@example.com","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-token"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(86400))
                .andExpect(jsonPath("$.user.id").value(11))
                .andExpect(jsonPath("$.user.email").value("asha@example.com"))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.user.password").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void loginRejectsBlankCredentials() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"","password":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Email is required"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("password"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Password is required"));

        verifyNoInteractions(authService);
    }

    @Test
    void loginReturns401ForBadCredentials() throws Exception {
        when(authService.login(any(com.example.eventticket.dto.LoginRequest.class)))
                .thenThrow(new UnauthorizedException("Invalid email or password"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"asha@example.com","password":"wrong-password"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andExpect(jsonPath("$.path").value("/api/auth/login"));
    }

    @Test
    void meRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"))
                .andExpect(jsonPath("$.path").value("/api/auth/me"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));

        verifyNoInteractions(authService);
    }

    @Test
    void meReturnsCurrentUserForValidToken() throws Exception {
        when(authService.me("asha@example.com"))
                .thenReturn(new UserResponse(11L, "Asha Rao", "asha@example.com", Role.USER));

        mockMvc.perform(get("/api/auth/me").with(userToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.email").value("asha@example.com"))
                .andExpect(jsonPath("$.role").value("USER"));

        verify(authService).me("asha@example.com");
    }

    @Test
    void meAllowsAdminToken() throws Exception {
        when(authService.me("admin@example.com"))
                .thenReturn(new UserResponse(1L, "Admin", "admin@example.com", Role.ADMIN));

        mockMvc.perform(get("/api/auth/me").with(jwt()
                        .jwt(j -> j.subject("admin@example.com")
                                .claim("uid", 1L)
                                .claim("name", "Admin")
                                .claim("role", "ADMIN"))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        verify(authService).me("admin@example.com");
    }

    @Test
    void meRejectsMalformedToken() throws Exception {
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"))
                .andExpect(jsonPath("$.path").value("/api/auth/me"));

        verifyNoInteractions(authService);
    }

    @Test
    void meRejectsTokenSignedWithAnotherKey() throws Exception {
        NimbusJwtEncoder otherEncoder = NimbusJwtEncoder
                .withSecretKey(TestJwtConfig.secretKey("another-test-secret-that-is-also-at-least-32-bytes"))
                .algorithm(MacAlgorithm.HS256)
                .build();
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(TestJwtConfig.ISSUER)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .subject("asha@example.com")
                .claim("uid", 7L)
                .claim("name", "Asha Rao")
                .claim("role", "USER")
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        String foreignToken = otherEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + foreignToken))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"));

        verifyNoInteractions(authService);
    }

    @Test
    void meRejectsTokenFromAnotherIssuer() throws Exception {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("some-other-service")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .subject("asha@example.com")
                .claim("role", "USER")
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        NimbusJwtEncoder encoder = NimbusJwtEncoder
                .withSecretKey(TestJwtConfig.secretKey(TestJwtConfig.SECRET))
                .algorithm(MacAlgorithm.HS256)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"));

        verifyNoInteractions(authService);
    }
}
