package com.example.eventticket.controller;

import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.CreateBookingRequest;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.service.BookingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bookings")
@Tag(name = "Bookings", description = "Book seats and manage your own bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Book seats for an event")
    public BookingResponse create(@AuthenticationPrincipal Jwt jwt,
                                  @Valid @RequestBody CreateBookingRequest request) {
        return bookingService.create(jwt.getSubject(), request);
    }

    @GetMapping
    @Operation(summary = "List the current user's bookings, newest first")
    public PageResponse<BookingResponse> listMine(
            @AuthenticationPrincipal Jwt jwt,

            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page must be at least 0")
            int page,

            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "Size must be at least 1")
            @Max(value = 100, message = "Size must be at most 100")
            int size
    ) {
        return bookingService.listMine(jwt.getSubject(), page, size);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Cancel one of the current user's bookings")
    public BookingResponse cancel(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable @Positive(message = "Booking id must be positive") Long id) {
        return bookingService.cancel(jwt.getSubject(), id);
    }
}
