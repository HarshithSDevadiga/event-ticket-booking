package com.example.eventticket.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record BookingEventResponse(
        Long id,
        String title,
        String venue,
        LocalDateTime dateTime,
        BigDecimal price
) {
}
