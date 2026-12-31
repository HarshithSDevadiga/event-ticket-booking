package com.example.eventticket.controller;

import com.example.eventticket.config.SecurityConfig;
import com.example.eventticket.dto.BookingEventResponse;
import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.BookingUserResponse;
import com.example.eventticket.dto.EventRequest;
import com.example.eventticket.dto.EventResponse;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.entity.BookingStatus;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.security.RestAccessDeniedHandler;
import com.example.eventticket.security.RestAuthenticationEntryPoint;
import com.example.eventticket.service.BookingService;
import com.example.eventticket.service.EventService;
import com.example.eventticket.support.TestJwtConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, TestJwtConfig.class})
class EventControllerTest {

    private static final LocalDateTime EVENT_TIME = LocalDateTime.of(2035, 6, 15, 18, 30);
    private static final String EVENT_BODY = """
            {"title":"Jazz Night","description":"Live jazz quartet","venue":"Town Hall",
             "dateTime":"2035-06-15T18:30:00","totalSeats":50,"price":250.50}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EventService eventService;

    @MockitoBean
    private BookingService bookingService;

    private static JwtRequestPostProcessor adminToken() {
        return jwt()
                .jwt(j -> j.subject("admin@example.com")
                        .claim("uid", 1L)
                        .claim("name", "Event Admin")
                        .claim("role", "ADMIN"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static JwtRequestPostProcessor userToken() {
        return jwt()
                .jwt(j -> j.subject("asha@example.com")
                        .claim("uid", 7L)
                        .claim("name", "Asha Rao")
                        .claim("role", "USER"))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private static EventResponse sampleEvent() {
        return new EventResponse(5L, "Jazz Night", "Live jazz quartet", "Town Hall", EVENT_TIME, 50, 50,
                new BigDecimal("250.50"));
    }

    private static BookingResponse sampleBooking() {
        return new BookingResponse(
                9L,
                new BookingEventResponse(5L, "Jazz Night", "Town Hall", EVENT_TIME, new BigDecimal("250.50")),
                new BookingUserResponse(7L, "Asha Rao", "asha@example.com"),
                2,
                new BigDecimal("501.00"),
                BookingStatus.CONFIRMED,
                Instant.parse("2035-01-01T10:00:00Z"));
    }

    // ----- public reads -----

    @Test
    void listReturnsFirstPageWithDefaultPaging() throws Exception {
        when(eventService.list(0, 10, null))
                .thenReturn(new PageResponse<>(List.of(sampleEvent()), 0, 10, 1, 1, true, true));

        mockMvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].title").value("Jazz Night"))
                .andExpect(jsonPath("$.content[0].description").value("Live jazz quartet"))
                .andExpect(jsonPath("$.content[0].venue").value("Town Hall"))
                .andExpect(jsonPath("$.content[0].dateTime").value("2035-06-15T18:30:00"))
                .andExpect(jsonPath("$.content[0].totalSeats").value(50))
                .andExpect(jsonPath("$.content[0].availableSeats").value(50))
                .andExpect(jsonPath("$.content[0].price").value(250.50))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(true));

        verify(eventService).list(0, 10, null);
        verifyNoInteractions(bookingService);
    }

    @Test
    void listPassesPagingAndSearchParameters() throws Exception {
        when(eventService.list(2, 5, "music"))
                .thenReturn(new PageResponse<>(List.of(), 2, 5, 0, 0, false, true));

        mockMvc.perform(get("/api/events").param("page", "2").param("size", "5").param("search", "music"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true));

        verify(eventService).list(2, 5, "music");
    }

    @Test
    void listRejectsInvalidPagingAndSearchParameters() throws Exception {
        mockMvc.perform(get("/api/events")
                        .param("page", "-1")
                        .param("size", "500")
                        .param("search", "x".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.path").value("/api/events"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(3))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Page must be at least 0"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("search"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Search must be at most 200 characters"))
                .andExpect(jsonPath("$.fieldErrors[2].field").value("size"))
                .andExpect(jsonPath("$.fieldErrors[2].message").value("Size must be at most 100"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void listRejectsNonNumericPagingParameter() throws Exception {
        mockMvc.perform(get("/api/events").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'page'"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void getByIdReturnsEvent() throws Exception {
        when(eventService.getById(5L)).thenReturn(sampleEvent());

        mockMvc.perform(get("/api/events/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.title").value("Jazz Night"))
                .andExpect(jsonPath("$.description").value("Live jazz quartet"))
                .andExpect(jsonPath("$.venue").value("Town Hall"))
                .andExpect(jsonPath("$.dateTime").value("2035-06-15T18:30:00"))
                .andExpect(jsonPath("$.totalSeats").value(50))
                .andExpect(jsonPath("$.availableSeats").value(50))
                .andExpect(jsonPath("$.price").value(250.50));

        verify(eventService).getById(5L);
    }

    @Test
    void getByIdReturns404WhenEventIsMissing() throws Exception {
        when(eventService.getById(99L)).thenThrow(new ResourceNotFoundException("Event not found"));

        mockMvc.perform(get("/api/events/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"))
                .andExpect(jsonPath("$.path").value("/api/events/99"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void getByIdRejectsMalformedOrNonPositiveId() throws Exception {
        mockMvc.perform(get("/api/events/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'id'"));

        mockMvc.perform(get("/api/events/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("id"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Event id must be positive"));

        verifyNoInteractions(eventService, bookingService);
    }

    // ----- authentication and role gates -----

    @Test
    void anonymousUsersCannotWriteOrListEventBookings() throws Exception {
        mockMvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        mockMvc.perform(put("/api/events/5").contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        mockMvc.perform(delete("/api/events/5"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/events/5/bookings"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void userRoleCannotWriteOrListEventBookings() throws Exception {
        ResultActions create = mockMvc.perform(post("/api/events")
                .with(userToken()).contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY));
        ResultActions update = mockMvc.perform(put("/api/events/5")
                .with(userToken()).contentType(MediaType.APPLICATION_JSON).content(EVENT_BODY));
        ResultActions remove = mockMvc.perform(delete("/api/events/5").with(userToken()));
        ResultActions listBookings = mockMvc.perform(get("/api/events/5/bookings").with(userToken()));

        for (ResultActions result : List.of(create, update, remove, listBookings)) {
            result.andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.message").value("You do not have permission to access this resource"))
                    .andExpect(jsonPath("$.fieldErrors.length()").value(0));
        }

        verifyNoInteractions(eventService, bookingService);
    }

    // ----- admin writes -----

    @Test
    void adminCreatesEventAndReceivesLocationHeader() throws Exception {
        when(eventService.create(any(EventRequest.class))).thenReturn(sampleEvent());

        mockMvc.perform(post("/api/events")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/events/5"))
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.title").value("Jazz Night"))
                .andExpect(jsonPath("$.description").value("Live jazz quartet"))
                .andExpect(jsonPath("$.venue").value("Town Hall"))
                .andExpect(jsonPath("$.dateTime").value("2035-06-15T18:30:00"))
                .andExpect(jsonPath("$.totalSeats").value(50))
                .andExpect(jsonPath("$.availableSeats").value(50))
                .andExpect(jsonPath("$.price").value(250.50));

        ArgumentCaptor<EventRequest> captor = ArgumentCaptor.forClass(EventRequest.class);
        verify(eventService).create(captor.capture());
        EventRequest request = captor.getValue();
        assertThat(request.title()).isEqualTo("Jazz Night");
        assertThat(request.description()).isEqualTo("Live jazz quartet");
        assertThat(request.venue()).isEqualTo("Town Hall");
        assertThat(request.dateTime()).isEqualTo(EVENT_TIME);
        assertThat(request.totalSeats()).isEqualTo(50);
        assertThat(request.price()).isEqualByComparingTo("250.50");
    }

    @Test
    void adminCreateRejectsInvalidEventBody() throws Exception {
        mockMvc.perform(post("/api/events")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"","description":"","venue":"","totalSeats":0,"price":-1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.path").value("/api/events"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(6))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("dateTime"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Date and time is required"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("description"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Description is required"))
                .andExpect(jsonPath("$.fieldErrors[2].field").value("price"))
                .andExpect(jsonPath("$.fieldErrors[2].message").value("Price must not be negative"))
                .andExpect(jsonPath("$.fieldErrors[3].field").value("title"))
                .andExpect(jsonPath("$.fieldErrors[3].message").value("Title is required"))
                .andExpect(jsonPath("$.fieldErrors[4].field").value("totalSeats"))
                .andExpect(jsonPath("$.fieldErrors[4].message").value("Total seats must be at least 1"))
                .andExpect(jsonPath("$.fieldErrors[5].field").value("venue"))
                .andExpect(jsonPath("$.fieldErrors[5].message").value("Venue is required"));

        mockMvc.perform(post("/api/events")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"%s","description":"d","venue":"v",
                                 "dateTime":"2035-06-15T18:30:00","totalSeats":1,"price":12345678901.00}
                                """.formatted("x".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("price"))
                .andExpect(jsonPath("$.fieldErrors[0].message")
                        .value("Price must have at most 10 integer digits and 2 decimal places"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("title"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Title must be at most 200 characters"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void adminCreateRejectsUnsupportedMediaType() throws Exception {
        mockMvc.perform(post("/api/events")
                        .with(adminToken())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(EVENT_BODY))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.message").value("Content type is not supported. Use application/json"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void adminUpdatesEvent() throws Exception {
        EventResponse updated = new EventResponse(5L, "Jazz Night 2035", "Updated description", "Grand Hall",
                EVENT_TIME.plusDays(1), 12, 9, new BigDecimal("300.00"));
        when(eventService.update(eq(5L), any(EventRequest.class))).thenReturn(updated);

        mockMvc.perform(put("/api/events/5")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Jazz Night 2035","description":"Updated description","venue":"Grand Hall",
                                 "dateTime":"2035-06-16T18:30:00","totalSeats":12,"price":300.00}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.title").value("Jazz Night 2035"))
                .andExpect(jsonPath("$.description").value("Updated description"))
                .andExpect(jsonPath("$.venue").value("Grand Hall"))
                .andExpect(jsonPath("$.dateTime").value("2035-06-16T18:30:00"))
                .andExpect(jsonPath("$.totalSeats").value(12))
                .andExpect(jsonPath("$.availableSeats").value(9))
                .andExpect(jsonPath("$.price").value(300.00));

        ArgumentCaptor<EventRequest> captor = ArgumentCaptor.forClass(EventRequest.class);
        verify(eventService).update(eq(5L), captor.capture());
        EventRequest request = captor.getValue();
        assertThat(request.title()).isEqualTo("Jazz Night 2035");
        assertThat(request.description()).isEqualTo("Updated description");
        assertThat(request.venue()).isEqualTo("Grand Hall");
        assertThat(request.dateTime()).isEqualTo(EVENT_TIME.plusDays(1));
        assertThat(request.totalSeats()).isEqualTo(12);
        assertThat(request.price()).isEqualByComparingTo("300.00");
    }

    @Test
    void adminUpdateRejectsInvalidEventBody() throws Exception {
        mockMvc.perform(put("/api/events/5")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.path").value("/api/events/5"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(6))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("dateTime"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Date and time is required"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("description"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Description is required"))
                .andExpect(jsonPath("$.fieldErrors[2].field").value("price"))
                .andExpect(jsonPath("$.fieldErrors[2].message").value("Price is required"))
                .andExpect(jsonPath("$.fieldErrors[3].field").value("title"))
                .andExpect(jsonPath("$.fieldErrors[3].message").value("Title is required"))
                .andExpect(jsonPath("$.fieldErrors[4].field").value("totalSeats"))
                .andExpect(jsonPath("$.fieldErrors[4].message").value("Total seats is required"))
                .andExpect(jsonPath("$.fieldErrors[5].field").value("venue"))
                .andExpect(jsonPath("$.fieldErrors[5].message").value("Venue is required"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void adminUpdateRejectsNonPositiveId() throws Exception {
        mockMvc.perform(put("/api/events/0")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("id"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Event id must be positive"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void adminUpdateReturns404ForMissingEvent() throws Exception {
        when(eventService.update(eq(99L), any(EventRequest.class)))
                .thenThrow(new ResourceNotFoundException("Event not found"));

        mockMvc.perform(put("/api/events/99")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"))
                .andExpect(jsonPath("$.path").value("/api/events/99"));
    }

    @Test
    void adminUpdateReturns409WhenTotalSeatsAreBelowBookedSeats() throws Exception {
        when(eventService.update(eq(5L), any(EventRequest.class)))
                .thenThrow(new ConflictException("Total seats cannot be less than the 5 seats already booked"));

        mockMvc.perform(put("/api/events/5")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Total seats cannot be less than the 5 seats already booked"));
    }

    @Test
    void adminUpdateReturns409ConcurrencyConflictOnOptimisticLockFailure() throws Exception {
        when(eventService.update(eq(5L), any(EventRequest.class)))
                .thenThrow(new OptimisticLockingFailureException("stale version"));

        mockMvc.perform(put("/api/events/5")
                        .with(adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EVENT_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENCY_CONFLICT"))
                .andExpect(jsonPath("$.message")
                        .value("The resource was modified by another request. Please try again."));
    }

    @Test
    void adminDeleteReturns204() throws Exception {
        mockMvc.perform(delete("/api/events/5").with(adminToken()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(eventService).delete(5L);
    }

    @Test
    void adminDeleteReturns404ForMissingEvent() throws Exception {
        doThrow(new ResourceNotFoundException("Event not found")).when(eventService).delete(99L);

        mockMvc.perform(delete("/api/events/99").with(adminToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"));
    }

    @Test
    void adminDeleteReturns409WhenEventHasBookings() throws Exception {
        doThrow(new ConflictException("Cannot delete an event that has bookings")).when(eventService).delete(5L);

        mockMvc.perform(delete("/api/events/5").with(adminToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Cannot delete an event that has bookings"));
    }

    @Test
    void adminDeleteReturns409WhenDataIntegrityViolationOccurs() throws Exception {
        doThrow(new DataIntegrityViolationException("fk_bookings_event")).when(eventService).delete(5L);

        mockMvc.perform(delete("/api/events/5").with(adminToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("The request conflicts with existing data"))
                .andExpect(content().string(not(containsString("fk_bookings_event"))));
    }

    @Test
    void adminDeleteRejectsNonPositiveId() throws Exception {
        mockMvc.perform(delete("/api/events/0").with(adminToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("id"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Event id must be positive"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void methodNotSupportedReturns405() throws Exception {
        mockMvc.perform(patch("/api/events/5").with(adminToken()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.message").value("HTTP method 'PATCH' is not supported for this endpoint"))
                .andExpect(jsonPath("$.path").value("/api/events/5"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void unexpectedFailureReturnsGeneric500WithoutLeakingDetails() throws Exception {
        when(eventService.list(0, 10, null)).thenThrow(new IllegalStateException("jdbc:postgresql://secret-host"));

        mockMvc.perform(get("/api/events"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.path").value("/api/events"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0))
                .andExpect(content().string(not(containsString("secret-host"))));
    }

    // ----- admin per-event bookings -----

    @Test
    void adminListsBookingsForEventWithDefaultPaging() throws Exception {
        when(bookingService.listByEvent(5L, 0, 10))
                .thenReturn(new PageResponse<>(List.of(sampleBooking()), 0, 10, 1, 1, true, true));

        mockMvc.perform(get("/api/events/5/bookings").with(adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(9))
                .andExpect(jsonPath("$.content[0].event.id").value(5))
                .andExpect(jsonPath("$.content[0].event.title").value("Jazz Night"))
                .andExpect(jsonPath("$.content[0].user.id").value(7))
                .andExpect(jsonPath("$.content[0].user.email").value("asha@example.com"))
                .andExpect(jsonPath("$.content[0].seats").value(2))
                .andExpect(jsonPath("$.content[0].totalPrice").value(501.00))
                .andExpect(jsonPath("$.content[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.content[0].createdAt").value("2035-01-01T10:00:00Z"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(true));

        verify(bookingService).listByEvent(5L, 0, 10);
        verifyNoInteractions(eventService);
    }

    @Test
    void adminListsBookingsForEventWithExplicitPaging() throws Exception {
        when(bookingService.listByEvent(5L, 1, 2))
                .thenReturn(new PageResponse<>(List.of(), 1, 2, 3, 2, false, true));

        mockMvc.perform(get("/api/events/5/bookings").with(adminToken()).param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true));

        verify(bookingService).listByEvent(5L, 1, 2);
    }

    @Test
    void adminListEventBookingsRejectsInvalidPaging() throws Exception {
        mockMvc.perform(get("/api/events/5/bookings")
                        .with(adminToken())
                        .param("page", "-1")
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Page must be at least 0"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("size"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Size must be at least 1"));

        verifyNoInteractions(eventService, bookingService);
    }

    @Test
    void adminListEventBookingsReturns404ForMissingEvent() throws Exception {
        when(bookingService.listByEvent(99L, 0, 10)).thenThrow(new ResourceNotFoundException("Event not found"));

        mockMvc.perform(get("/api/events/99/bookings").with(adminToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"))
                .andExpect(jsonPath("$.path").value("/api/events/99/bookings"));
    }
}
