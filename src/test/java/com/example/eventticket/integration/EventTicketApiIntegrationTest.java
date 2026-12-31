package com.example.eventticket.integration;

import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import com.example.eventticket.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end API tests against the real Spring context, security filter chain and PostgreSQL database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EventTicketApiIntegrationTest {

    private static final String ADMIN_PASSWORD = "AdminPass123!";
    private static final String USER_PASSWORD = "UserPass123!";
    private static final String CSP_META = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'self'; "
            + "script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; object-src 'none'; "
            + "base-uri 'none'; form-action 'self'\">";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Value("${app.jwt.issuer}")
    private String issuer;

    @Value("${app.jwt.expiration-ms}")
    private long expirationMs;

    private final String prefix = "it-flow-" + System.nanoTime();

    private String adminEmail;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        adminEmail = prefix + "-admin@example.test";
        userRepository.save(new User("IT Admin", adminEmail, passwordEncoder.encode(ADMIN_PASSWORD), Role.ADMIN));
        adminToken = login(adminEmail, ADMIN_PASSWORD);
    }

    @AfterEach
    void cleanUp() {
        String pattern = prefix + "%";
        jdbcTemplate.update(
                "delete from bookings where event_id in (select id from events where title like ?) "
                        + "or user_id in (select id from users where email like ?)",
                pattern, pattern);
        jdbcTemplate.update("delete from events where title like ?", pattern);
        jdbcTemplate.update("delete from users where email like ?", pattern);
    }

    // ----- helpers -----

    private record RegisteredUser(long id, String email, String token) {
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String eventJson(String title, String description, String venue, LocalDateTime dateTime,
                                    int totalSeats, String price) {
        return """
                {"title":"%s","description":"%s","venue":"%s","dateTime":"%s","totalSeats":%d,"price":%s}
                """.formatted(title, description, venue, dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                totalSeats, price);
    }

    private String login(String email, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private RegisteredUser register(String name, String email, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","email":"%s","password":"%s","role":"ADMIN"}
                                """.formatted(name, email, password)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        return new RegisteredUser(id, email.toLowerCase(Locale.ROOT), login(email, password));
    }

    private long createEvent(String title, String description, String venue, LocalDateTime dateTime,
                             int totalSeats, String price) throws Exception {
        String body = mockMvc.perform(post("/api/events")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventJson(title, description, venue, dateTime, totalSeats, price)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private int availableSeats(long eventId) {
        Integer seats = jdbcTemplate.queryForObject(
                "select available_seats from events where id = ?", Integer.class, eventId);
        return seats == null ? -1 : seats;
    }

    private int bookingCount(long eventId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from bookings where event_id = ?", Integer.class, eventId);
        return count == null ? -1 : count;
    }

    private String bookingStatus(long bookingId) {
        return jdbcTemplate.queryForObject("select status from bookings where id = ?", String.class, bookingId);
    }

    private void expectUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    private void expectForbidden(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("You do not have permission to access this resource"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    private void expectInvalidToken(String token) throws Exception {
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\""))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"))
                .andExpect(jsonPath("$.path").value("/api/auth/me"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    private String signedWithRealKey(String tokenIssuer, String subject, Instant issuedAt, Instant expiresAt) {
        return encode(jwtEncoder, tokenIssuer, subject, issuedAt, expiresAt);
    }

    private static String encode(JwtEncoder encoder, String tokenIssuer, String subject,
                                 Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(tokenIssuer)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(subject)
                .claim("uid", 999L)
                .claim("name", "Token Test")
                .claim("role", "USER")
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    // ----- tests -----

    @Test
    void registerLoginAndProfileFlow() throws Exception {
        String rawEmail = prefix + "-Profile.User@Example.TEST";
        String normalizedEmail = rawEmail.toLowerCase(Locale.ROOT);

        String registerBody = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"  Asha Rao  ","email":"%s","password":"%s","role":"ADMIN"}
                                """.formatted(rawEmail, USER_PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.email").value(normalizedEmail))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long userId = ((Number) JsonPath.read(registerBody, "$.id")).longValue();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select name, email, password_hash, role from users where id = ?", userId);
        assertThat(row.get("name")).isEqualTo("Asha Rao");
        assertThat(row.get("email")).isEqualTo(normalizedEmail);
        assertThat(row.get("role")).isEqualTo("USER");
        assertThat((String) row.get("password_hash")).startsWith("$2").isNotEqualTo(USER_PASSWORD);

        // A second registration with the same email in different case is rejected.
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Another Person","email":"%s","password":"%s"}
                                """.formatted(normalizedEmail, USER_PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Email is already registered"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"email\":\"bad\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(3))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Email must be valid"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("name"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Name is required"))
                .andExpect(jsonPath("$.fieldErrors[2].field").value("password"))
                .andExpect(jsonPath("$.fieldErrors[2].message").value("Password must be between 8 and 72 characters"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));

        // Wrong password and unknown email get the same 401 response.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"WrongPass123!"}
                                """.formatted(normalizedEmail)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(prefix + "-nobody@example.test", USER_PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));

        String loginBody = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(rawEmail, USER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value((int) (expirationMs / 1000)))
                .andExpect(jsonPath("$.user.id").value((int) userId))
                .andExpect(jsonPath("$.user.name").value("Asha Rao"))
                .andExpect(jsonPath("$.user.email").value(normalizedEmail))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(loginBody, "$.token");
        assertThat(token).isNotBlank();

        Jwt jwt = jwtDecoder.decode(token);
        assertThat(jwt.getSubject()).isEqualTo(normalizedEmail);
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(issuer);
        assertThat(jwt.getClaimAsString("role")).isEqualTo("USER");
        assertThat(jwt.getClaimAsString("name")).isEqualTo("Asha Rao");
        assertThat(((Number) jwt.getClaim("uid")).longValue()).isEqualTo(userId);
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()).toSeconds())
                .isEqualTo(expirationMs / 1000);

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value((int) userId))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.email").value(normalizedEmail))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"));
    }

    @Test
    void bookingLifecycleFromCreateToCancel() throws Exception {
        LocalDateTime eventTime = LocalDateTime.now().plusDays(30).withNano(0);
        String title = prefix + " Jazz Night";
        long eventId = createEvent(title, "Live jazz quartet", "Town Hall", eventTime, 5, "250.50");

        RegisteredUser user1 = register("Asha Rao", prefix + "-user1@example.test", USER_PASSWORD);
        RegisteredUser user2 = register("Ravi Kumar", prefix + "-user2@example.test", USER_PASSWORD);

        // Public search and details.
        mockMvc.perform(get("/api/events").param("search", prefix).param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) eventId))
                .andExpect(jsonPath("$.content[0].title").value(title))
                .andExpect(jsonPath("$.content[0].availableSeats").value(5))
                .andExpect(jsonPath("$.content[0].totalSeats").value(5))
                .andExpect(jsonPath("$.content[0].price").value(250.50));

        mockMvc.perform(get("/api/events/{id}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value((int) eventId))
                .andExpect(jsonPath("$.description").value("Live jazz quartet"))
                .andExpect(jsonPath("$.venue").value("Town Hall"))
                .andExpect(jsonPath("$.dateTime").value(eventTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)))
                .andExpect(jsonPath("$.availableSeats").value(5));

        // User 1 books 3 of the 5 seats.
        String booking1Body = mockMvc.perform(post("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user1.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":%d,\"seats\":3}".formatted(eventId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.event.id").value((int) eventId))
                .andExpect(jsonPath("$.event.title").value(title))
                .andExpect(jsonPath("$.event.venue").value("Town Hall"))
                .andExpect(jsonPath("$.event.price").value(250.50))
                .andExpect(jsonPath("$.user.id").value((int) user1.id()))
                .andExpect(jsonPath("$.user.name").value("Asha Rao"))
                .andExpect(jsonPath("$.user.email").value(user1.email()))
                .andExpect(jsonPath("$.seats").value(3))
                .andExpect(jsonPath("$.totalPrice").value(751.50))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andReturn().getResponse().getContentAsString();
        long booking1Id = ((Number) JsonPath.read(booking1Body, "$.id")).longValue();
        assertThat(availableSeats(eventId)).isEqualTo(2);

        // User 2 asks for 3 seats while only 2 remain.
        mockMvc.perform(post("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user2.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":%d,\"seats\":3}".formatted(eventId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Not enough seats available: 2 remaining"));
        assertThat(availableSeats(eventId)).isEqualTo(2);
        assertThat(bookingCount(eventId)).isEqualTo(1);

        // User 2 books the remaining 2 seats.
        String booking2Body = mockMvc.perform(post("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user2.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":%d,\"seats\":2}".formatted(eventId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.id").value((int) user2.id()))
                .andExpect(jsonPath("$.seats").value(2))
                .andExpect(jsonPath("$.totalPrice").value(501.00))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andReturn().getResponse().getContentAsString();
        long booking2Id = ((Number) JsonPath.read(booking2Body, "$.id")).longValue();
        assertThat(availableSeats(eventId)).isZero();

        mockMvc.perform(post("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user2.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":%d,\"seats\":1}".formatted(eventId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Not enough seats available: 0 remaining"));
        assertThat(availableSeats(eventId)).isZero();
        assertThat(bookingCount(eventId)).isEqualTo(2);

        // Each user only sees their own bookings.
        mockMvc.perform(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(user1.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) booking1Id))
                .andExpect(jsonPath("$.content[0].status").value("CONFIRMED"));

        mockMvc.perform(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(user2.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) booking2Id));

        // Admin sees all bookings for the event, newest first.
        mockMvc.perform(get("/api/events/{id}/bookings", eventId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value((int) booking2Id))
                .andExpect(jsonPath("$.content[0].user.email").value(user2.email()))
                .andExpect(jsonPath("$.content[0].seats").value(2))
                .andExpect(jsonPath("$.content[1].id").value((int) booking1Id))
                .andExpect(jsonPath("$.content[1].user.email").value(user1.email()))
                .andExpect(jsonPath("$.content[1].seats").value(3));

        // An event with bookings cannot be deleted.
        mockMvc.perform(delete("/api/events/{id}", eventId).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Cannot delete an event that has bookings"));

        // Total seats cannot drop below the 5 seats already booked.
        mockMvc.perform(put("/api/events/{id}", eventId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventJson(title, "Live jazz quartet", "Town Hall", eventTime, 2, "250.50")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Total seats cannot be less than the 5 seats already booked"));
        mockMvc.perform(get("/api/events/{id}", eventId))
                .andExpect(jsonPath("$.totalSeats").value(5))
                .andExpect(jsonPath("$.availableSeats").value(0));

        // Raising the capacity to 8 seats makes 3 available at the new price.
        LocalDateTime updatedTime = LocalDateTime.now().plusDays(31).withNano(0);
        mockMvc.perform(put("/api/events/{id}", eventId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventJson(title, "Updated description", "Grand Hall", updatedTime, 8, "300.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value((int) eventId))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.description").value("Updated description"))
                .andExpect(jsonPath("$.venue").value("Grand Hall"))
                .andExpect(jsonPath("$.dateTime").value(updatedTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)))
                .andExpect(jsonPath("$.totalSeats").value(8))
                .andExpect(jsonPath("$.availableSeats").value(3))
                .andExpect(jsonPath("$.price").value(300.00));
        assertThat(availableSeats(eventId)).isEqualTo(3);

        String booking3Body = mockMvc.perform(post("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user1.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":%d,\"seats\":1}".formatted(eventId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalPrice").value(300.00))
                .andExpect(jsonPath("$.seats").value(1))
                .andReturn().getResponse().getContentAsString();
        long booking3Id = ((Number) JsonPath.read(booking3Body, "$.id")).longValue();
        assertThat(availableSeats(eventId)).isEqualTo(2);

        // User 1's own bookings are paginated newest first.
        mockMvc.perform(get("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user1.token()))
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) booking3Id))
                .andExpect(jsonPath("$.content[0].status").value("CONFIRMED"));

        mockMvc.perform(get("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user1.token()))
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value((int) booking1Id));

        // User 2 cannot cancel user 1's booking.
        mockMvc.perform(delete("/api/bookings/{id}", booking1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(user2.token())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Booking not found"));
        assertThat(availableSeats(eventId)).isEqualTo(2);
        assertThat(bookingStatus(booking1Id)).isEqualTo("CONFIRMED");

        // User 1 cancels their 3-seat booking; the seats are restored once.
        mockMvc.perform(delete("/api/bookings/{id}", booking1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(user1.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value((int) booking1Id))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.seats").value(3))
                .andExpect(jsonPath("$.totalPrice").value(900.00))
                .andExpect(jsonPath("$.event.id").value((int) eventId))
                .andExpect(jsonPath("$.user.id").value((int) user1.id()));
        assertThat(availableSeats(eventId)).isEqualTo(5);
        assertThat(bookingStatus(booking1Id)).isEqualTo("CANCELLED");

        mockMvc.perform(delete("/api/bookings/{id}", booking1Id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(user1.token())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Booking is already cancelled"));
        assertThat(availableSeats(eventId)).isEqualTo(5);

        // Cancelled bookings stay in both lists.
        mockMvc.perform(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(user1.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value((int) booking3Id))
                .andExpect(jsonPath("$.content[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.content[1].id").value((int) booking1Id))
                .andExpect(jsonPath("$.content[1].status").value("CANCELLED"));

        mockMvc.perform(get("/api/events/{id}/bookings", eventId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.content[0].id").value((int) booking3Id))
                .andExpect(jsonPath("$.content[1].id").value((int) booking2Id))
                .andExpect(jsonPath("$.content[2].id").value((int) booking1Id))
                .andExpect(jsonPath("$.content[2].status").value("CANCELLED"));

        // Booking rows, even cancelled ones, still block deletion.
        mockMvc.perform(delete("/api/events/{id}", eventId).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cannot delete an event that has bookings"));

        // An event without bookings can be deleted.
        long emptyEventId = createEvent(prefix + " Empty Event", "Nothing booked", "Side Room",
                LocalDateTime.now().plusDays(20).withNano(0), 10, "50.00");
        mockMvc.perform(delete("/api/events/{id}", emptyEventId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/events/{id}", emptyEventId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"));
    }

    @Test
    void cannotBookAnEventThatHasAlreadyStarted() throws Exception {
        long pastEventId = createEvent(prefix + " Past Event", "Already started", "Old Hall",
                LocalDateTime.now().minusDays(1).withNano(0), 20, "100.00");
        RegisteredUser user = register("Asha Rao", prefix + "-past-user@example.test", USER_PASSWORD);

        mockMvc.perform(post("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":%d,\"seats\":2}".formatted(pastEventId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Cannot book an event that has already started"));

        assertThat(availableSeats(pastEventId)).isEqualTo(20);
        assertThat(bookingCount(pastEventId)).isZero();

        mockMvc.perform(delete("/api/events/{id}", pastEventId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNoContent());
    }

    @Test
    void roleBasedAccessMatrix() throws Exception {
        RegisteredUser user = register("Asha Rao", prefix + "-matrix-user@example.test", USER_PASSWORD);
        String eventBody = eventJson(prefix + " Matrix Event", "Matrix", "Matrix Hall",
                LocalDateTime.now().plusDays(10).withNano(0), 10, "10.00");

        // Anonymous requests.
        expectUnauthorized(get("/api/auth/me"));
        expectUnauthorized(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(eventBody));
        expectUnauthorized(put("/api/events/1").contentType(MediaType.APPLICATION_JSON).content(eventBody));
        expectUnauthorized(delete("/api/events/1"));
        expectUnauthorized(get("/api/events/1/bookings"));
        expectUnauthorized(get("/api/bookings"));
        expectUnauthorized(post("/api/bookings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":1,\"seats\":1}"));
        expectUnauthorized(delete("/api/bookings/1"));
        expectUnauthorized(get("/api/does-not-exist"));

        // Authenticated USER.
        expectForbidden(post("/api/events").header(HttpHeaders.AUTHORIZATION, bearer(user.token()))
                .contentType(MediaType.APPLICATION_JSON).content(eventBody));
        expectForbidden(put("/api/events/1").header(HttpHeaders.AUTHORIZATION, bearer(user.token()))
                .contentType(MediaType.APPLICATION_JSON).content(eventBody));
        expectForbidden(delete("/api/events/1").header(HttpHeaders.AUTHORIZATION, bearer(user.token())));
        expectForbidden(get("/api/events/1/bookings").header(HttpHeaders.AUTHORIZATION, bearer(user.token())));

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(user.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"));
        mockMvc.perform(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(user.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/events/999999999").header(HttpHeaders.AUTHORIZATION, bearer(user.token())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"));

        // Authenticated ADMIN.
        expectForbidden(get("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(adminToken)));
        expectForbidden(post("/api/bookings").header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content("{\"eventId\":1,\"seats\":1}"));
        expectForbidden(delete("/api/bookings/1").header(HttpHeaders.AUTHORIZATION, bearer(adminToken)));

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(adminEmail))
                .andExpect(jsonPath("$.role").value("ADMIN"));
        mockMvc.perform(get("/api/events/999999999/bookings").header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"));
        mockMvc.perform(get("/missing-page.html").header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Resource not found"))
                .andExpect(jsonPath("$.path").value("/missing-page.html"));

        // Public API endpoints.
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database").value("UP"));
        mockMvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.content").isArray());
        mockMvc.perform(get("/api/events/999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"));
    }

    @Test
    void rejectsExpiredWrongIssuerWrongSignatureAndTamperedTokens() throws Exception {
        RegisteredUser user = register("Asha Rao", prefix + "-token-user@example.test", USER_PASSWORD);
        String validToken = user.token();

        // Sanity check: the real token works.
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(validToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(user.email()));

        Instant now = Instant.now();

        // Expired token signed with the real key.
        expectInvalidToken(signedWithRealKey(issuer, user.email(), now.minusSeconds(7200), now.minusSeconds(3600)));

        // Valid signature but wrong issuer.
        expectInvalidToken(signedWithRealKey("some-other-issuer", user.email(), now, now.plusSeconds(3600)));

        // Correct issuer and expiry but signed with a different key.
        NimbusJwtEncoder otherKeyEncoder = NimbusJwtEncoder
                .withSecretKey(new SecretKeySpec(
                        "another-secret-that-is-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8),
                        "HmacSHA256"))
                .algorithm(MacAlgorithm.HS256)
                .build();
        expectInvalidToken(encode(otherKeyEncoder, issuer, user.email(), now, now.plusSeconds(3600)));

        // Tampered signature of an otherwise valid token.
        int signatureStart = validToken.lastIndexOf('.') + 1;
        int tamperIndex = signatureStart + 4;
        char original = validToken.charAt(tamperIndex);
        char replacement = original == 'A' ? 'B' : 'A';
        String tampered = validToken.substring(0, tamperIndex) + replacement + validToken.substring(tamperIndex + 1);
        expectInvalidToken(tampered);

        // Malformed token.
        expectInvalidToken("not.a.valid.jwt");

        // Invalid tokens are also rejected on role-protected endpoints.
        mockMvc.perform(get("/api/bookings")
                        .header(HttpHeaders.AUTHORIZATION, bearer(signedWithRealKey(
                                issuer, user.email(), now.minusSeconds(7200), now.minusSeconds(3600)))))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid or expired access token"));
    }

    @Test
    void staticFrontendOpenApiAndHealthArePublic() throws Exception {
        List<String> pages = List.of(
                "/index.html", "/event.html", "/login.html", "/register.html", "/bookings.html", "/admin.html");
        Pattern scriptTag = Pattern.compile("<script\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
        Pattern inlineEventHandler = Pattern.compile("\\son[a-z]+\\s*=", Pattern.CASE_INSENSITIVE);

        // The root URL forwards to the home page instead of serving content directly.
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"));

        for (String page : pages) {
            String html = mockMvc.perform(get(page))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                    .andReturn().getResponse().getContentAsString();

            assertThat(html).as("CSP meta tag on %s", page).contains(CSP_META);
            assertThat(html).as("no style elements on %s", page).doesNotContain("<style");
            assertThat(html).as("no style attributes on %s", page).doesNotContain(" style=");
            assertThat(inlineEventHandler.matcher(html).find())
                    .as("no inline event handlers on %s", page)
                    .isFalse();

            Matcher scripts = scriptTag.matcher(html);
            int scriptCount = 0;
            while (scripts.find()) {
                scriptCount++;
                assertThat(scripts.group(1)).as("external script only on %s", page).contains("src=");
            }
            assertThat(scriptCount).as("script tags on %s", page).isPositive();
        }

        mockMvc.perform(get("/css/styles.css"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("text/css")))
                .andExpect(content().string(not(emptyOrNullString())));

        Pattern moduleSyntax = Pattern.compile("(?m)^\\s*(?:import|export)\\b");
        for (String script : List.of("/js/core.js", "/js/ui.js", "/js/events.js", "/js/event-detail.js",
                "/js/login.js", "/js/register.js", "/js/bookings.js", "/js/admin.js")) {
            String js = mockMvc.perform(get(script))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("javascript")))
                    .andReturn().getResponse().getContentAsString();
            assertThat(moduleSyntax.matcher(js).find())
                    .as("ES module syntax in %s", script)
                    .isTrue();
        }

        mockMvc.perform(get("/favicon.svg"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("image/svg+xml")));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.info.title").value("Event Ticket Booking API"))
                .andExpect(jsonPath("$.paths['/api/bookings'].post").exists())
                .andExpect(jsonPath("$.paths['/api/bookings'].get").exists())
                .andExpect(jsonPath("$.paths['/api/events'].get").exists())
                .andExpect(jsonPath("$.paths['/api/events/{id}'].put").exists())
                .andExpect(jsonPath("$.paths['/api/events/{id}/bookings'].get").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"));

        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/swagger-ui/index.html")));

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database").value("UP"));
    }
}
