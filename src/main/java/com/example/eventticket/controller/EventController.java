package com.example.eventticket.controller;

import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.EventRequest;
import com.example.eventticket.dto.EventResponse;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.service.BookingService;
import com.example.eventticket.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/events")
@Tag(name = "Events", description = "Browse and manage events")
public class EventController {

    private final EventService eventService;
    private final BookingService bookingService;

    public EventController(EventService eventService, BookingService bookingService) {
        this.eventService = eventService;
        this.bookingService = bookingService;
    }

    @PostMapping
    @Operation(summary = "Create an event")
    public ResponseEntity<EventResponse> create(@Valid @RequestBody EventRequest request) {
        EventResponse created = eventService.create(request);
        return ResponseEntity.created(URI.create("/api/events/" + created.id())).body(created);
    }

    @GetMapping
    @Operation(summary = "List events with pagination and optional search")
    public PageResponse<EventResponse> list(
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page must be at least 0")
            int page,

            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "Size must be at least 1")
            @Max(value = 100, message = "Size must be at most 100")
            int size,

            @RequestParam(required = false)
            @Size(max = 200, message = "Search must be at most 200 characters")
            String search
    ) {
        return eventService.list(page, size, search);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one event by id")
    public EventResponse getById(
            @PathVariable @Positive(message = "Event id must be positive") Long id) {
        return eventService.getById(id);
    }

    @GetMapping("/{id}/bookings")
    @Operation(summary = "List all bookings for an event (ADMIN)")
    public PageResponse<BookingResponse> listBookings(
            @PathVariable @Positive(message = "Event id must be positive") Long id,

            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page must be at least 0")
            int page,

            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "Size must be at least 1")
            @Max(value = 100, message = "Size must be at most 100")
            int size
    ) {
        return bookingService.listByEvent(id, page, size);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an event")
    public EventResponse update(
            @PathVariable @Positive(message = "Event id must be positive") Long id,
            @Valid @RequestBody EventRequest request) {
        return eventService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an event")
    public void delete(
            @PathVariable @Positive(message = "Event id must be positive") Long id) {
        eventService.delete(id);
    }
}
