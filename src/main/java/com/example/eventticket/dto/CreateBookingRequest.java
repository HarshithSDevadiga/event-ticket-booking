package com.example.eventticket.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateBookingRequest(
        @NotNull(message = "Event id is required")
        @Positive(message = "Event id must be positive")
        Long eventId,

        @NotNull(message = "Number of seats is required")
        @Min(value = 1, message = "Seats must be at least 1")
        Integer seats
) {
}
