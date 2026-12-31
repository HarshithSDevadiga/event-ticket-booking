package com.example.eventticket.dto;

import com.example.eventticket.entity.BookingStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record BookingResponse(
        Long id,
        BookingEventResponse event,
        BookingUserResponse user,
        int seats,
        BigDecimal totalPrice,
        BookingStatus status,
        Instant createdAt
) {
}
