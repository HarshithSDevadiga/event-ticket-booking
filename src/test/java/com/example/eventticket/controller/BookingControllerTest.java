package com.example.eventticket.controller;

import com.example.eventticket.config.SecurityConfig;
import com.example.eventticket.dto.BookingEventResponse;
import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.BookingUserResponse;
import com.example.eventticket.dto.CreateBookingRequest;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.entity.BookingStatus;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.security.RestAccessDeniedHandler;
import com.example.eventticket.security.RestAuthenticationEntryPoint;
import com.example.eventticket.service.BookingService;
import com.example.eventticket.support.TestJwtConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BookingController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, TestJwtConfig.class})
class BookingControllerTest {

    private static final LocalDateTime EVENT_TIME = LocalDateTime.of(2035, 6, 15, 18, 30);
    private static final Instant CREATED_AT = Instant.parse("2035-01-01T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BookingService bookingService;

    private static JwtRequestPostProcessor userToken() {
        return jwt()
                .jwt(j -> j.subject("asha@example.com")
                        .claim("uid", 7L)
                        .claim("name", "Asha Rao")
                        .claim("role", "USER"))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    private static JwtRequestPostProcessor adminToken() {
        return jwt()
                .jwt(j -> j.subject("admin@example.com")
                        .claim("uid", 1L)
                        .claim("name", "Event Admin")
                        .claim("role", "ADMIN"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static BookingResponse sampleBooking(BookingStatus status) {
        return new BookingResponse(
                9L,
                new BookingEventResponse(5L, "Jazz Night", "Town Hall", EVENT_TIME, new BigDecimal("250.50")),
                new BookingUserResponse(7L, "Asha Rao", "asha@example.com"),
                2,
                new BigDecimal("501.00"),
                status,
                CREATED_AT);
    }

    // ----- authentication and role gates -----

    @Test
    void anonymousUsersCannotUseBookingEndpoints() throws Exception {
        ResultActions create = mockMvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":5,\"seats\":2}"));
        ResultActions list = mockMvc.perform(get("/api/bookings"));
        ResultActions cancel = mockMvc.perform(delete("/api/bookings/9"));

        for (ResultActions result : List.of(create, list, cancel)) {
            result.andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", "Bearer"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                    .andExpect(jsonPath("$.message").value("Authentication is required"))
                    .andExpect(jsonPath("$.fieldErrors.length()").value(0));
        }

        verifyNoInteractions(bookingService);
    }

    @Test
    void adminRoleCannotUseUserBookingEndpoints() throws Exception {
        ResultActions create = mockMvc.perform(post("/api/bookings")
                .with(adminToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":5,\"seats\":2}"));
        ResultActions list = mockMvc.perform(get("/api/bookings").with(adminToken()));
        ResultActions cancel = mockMvc.perform(delete("/api/bookings/9").with(adminToken()));

        for (ResultActions result : List.of(create, list, cancel)) {
            result.andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.message").value("You do not have permission to access this resource"))
                    .andExpect(jsonPath("$.fieldErrors.length()").value(0));
        }

        verifyNoInteractions(bookingService);
    }

    // ----- create -----

    @Test
    void userCreatesBookingForThemselves() throws Exception {
        when(bookingService.create("asha@example.com", new CreateBookingRequest(5L, 2)))
                .thenReturn(sampleBooking(BookingStatus.CONFIRMED));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":5,\"seats\":2}"))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.event.id").value(5))
                .andExpect(jsonPath("$.event.title").value("Jazz Night"))
                .andExpect(jsonPath("$.event.venue").value("Town Hall"))
                .andExpect(jsonPath("$.event.dateTime").value("2035-06-15T18:30:00"))
                .andExpect(jsonPath("$.event.price").value(250.50))
                .andExpect(jsonPath("$.user.id").value(7))
                .andExpect(jsonPath("$.user.name").value("Asha Rao"))
                .andExpect(jsonPath("$.user.email").value("asha@example.com"))
                .andExpect(jsonPath("$.seats").value(2))
                .andExpect(jsonPath("$.totalPrice").value(501.00))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.createdAt").value("2035-01-01T10:00:00Z"));

        verify(bookingService).create("asha@example.com", new CreateBookingRequest(5L, 2));
    }

    @Test
    void userCreateRejectsInvalidBookingRequest() throws Exception {
        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":null,\"seats\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.path").value("/api/bookings"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("eventId"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Event id is required"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("seats"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Seats must be at least 1"));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":-1,\"seats\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("eventId"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Event id must be positive"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("seats"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Number of seats is required"));

        verifyNoInteractions(bookingService);
    }

    @Test
    void userCreateRejectsMalformedOrMissingBody() throws Exception {
        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));

        verifyNoInteractions(bookingService);
    }

    @Test
    void userCreateReturns404WhenEventIsMissing() throws Exception {
        when(bookingService.create(anyString(), any(CreateBookingRequest.class)))
                .thenThrow(new ResourceNotFoundException("Event not found"));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":99,\"seats\":2}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Event not found"));
    }

    @Test
    void userCreateReturns409WhenSeatsAreNotAvailable() throws Exception {
        when(bookingService.create(anyString(), any(CreateBookingRequest.class)))
                .thenThrow(new ConflictException("Not enough seats available: 2 remaining"));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":5,\"seats\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Not enough seats available: 2 remaining"));
    }

    @Test
    void userCreateReturns409WhenEventHasAlreadyStarted() throws Exception {
        when(bookingService.create(anyString(), any(CreateBookingRequest.class)))
                .thenThrow(new ConflictException("Cannot book an event that has already started"));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":5,\"seats\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Cannot book an event that has already started"));
    }

    @Test
    void userCreateReturns409ConcurrencyConflictOnOptimisticLockFailure() throws Exception {
        when(bookingService.create(anyString(), any(CreateBookingRequest.class)))
                .thenThrow(new OptimisticLockingFailureException("stale version"));

        mockMvc.perform(post("/api/bookings")
                        .with(userToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":5,\"seats\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONCURRENCY_CONFLICT"))
                .andExpect(jsonPath("$.message")
                        .value("The resource was modified by another request. Please try again."));
    }

    // ----- list own bookings -----

    @Test
    void userListsOwnBookingsWithDefaultPaging() throws Exception {
        when(bookingService.listMine("asha@example.com", 0, 10))
                .thenReturn(new PageResponse<>(List.of(sampleBooking(BookingStatus.CONFIRMED)), 0, 10, 1, 1, true, true));

        mockMvc.perform(get("/api/bookings").with(userToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(9))
                .andExpect(jsonPath("$.content[0].event.id").value(5))
                .andExpect(jsonPath("$.content[0].event.title").value("Jazz Night"))
                .andExpect(jsonPath("$.content[0].event.venue").value("Town Hall"))
                .andExpect(jsonPath("$.content[0].event.dateTime").value("2035-06-15T18:30:00"))
                .andExpect(jsonPath("$.content[0].event.price").value(250.50))
                .andExpect(jsonPath("$.content[0].user.id").value(7))
                .andExpect(jsonPath("$.content[0].user.name").value("Asha Rao"))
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

        verify(bookingService).listMine("asha@example.com", 0, 10);
    }

    @Test
    void userListsOwnBookingsWithExplicitPaging() throws Exception {
        when(bookingService.listMine("asha@example.com", 2, 5))
                .thenReturn(new PageResponse<>(List.of(), 2, 5, 12, 3, false, false));

        mockMvc.perform(get("/api/bookings").with(userToken()).param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(12))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(false));

        verify(bookingService).listMine("asha@example.com", 2, 5);
    }

    @Test
    void userListBookingsRejectsInvalidPaging() throws Exception {
        mockMvc.perform(get("/api/bookings")
                        .with(userToken())
                        .param("page", "-1")
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.path").value("/api/bookings"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Page must be at least 0"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("size"))
                .andExpect(jsonPath("$.fieldErrors[1].message").value("Size must be at most 100"));

        mockMvc.perform(get("/api/bookings").with(userToken()).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'page'"));

        verifyNoInteractions(bookingService);
    }

    // ----- cancel -----

    @Test
    void userCancelsOwnBooking() throws Exception {
        when(bookingService.cancel("asha@example.com", 9L)).thenReturn(sampleBooking(BookingStatus.CANCELLED));

        mockMvc.perform(delete("/api/bookings/9").with(userToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.seats").value(2))
                .andExpect(jsonPath("$.totalPrice").value(501.00))
                .andExpect(jsonPath("$.event.id").value(5))
                .andExpect(jsonPath("$.user.id").value(7));

        verify(bookingService).cancel("asha@example.com", 9L);
    }

    @Test
    void userCancelReturns404WhenBookingIsMissingOrNotOwned() throws Exception {
        when(bookingService.cancel("asha@example.com", 99L))
                .thenThrow(new ResourceNotFoundException("Booking not found"));

        mockMvc.perform(delete("/api/bookings/99").with(userToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Booking not found"))
                .andExpect(jsonPath("$.path").value("/api/bookings/99"));
    }

    @Test
    void userCancelReturns409WhenBookingIsAlreadyCancelled() throws Exception {
        when(bookingService.cancel("asha@example.com", 9L))
                .thenThrow(new ConflictException("Booking is already cancelled"));

        mockMvc.perform(delete("/api/bookings/9").with(userToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Booking is already cancelled"));
    }

    @Test
    void userCancelReturns409ConcurrencyConflictOnOptimisticLockFailure() throws Exception {
        when(bookingService.cancel("asha@example.com", 9L))
                .thenThrow(new OptimisticLockingFailureException("stale version"));

        mockMvc.perform(delete("/api/bookings/9").with(userToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENCY_CONFLICT"))
                .andExpect(jsonPath("$.message")
                        .value("The resource was modified by another request. Please try again."));
    }

    @Test
    void userCancelRejectsMalformedOrNonPositiveId() throws Exception {
        mockMvc.perform(delete("/api/bookings/abc").with(userToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'id'"));

        mockMvc.perform(delete("/api/bookings/0").with(userToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("id"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Booking id must be positive"));

        verifyNoInteractions(bookingService);
    }
}
