package com.example.eventticket.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record EventResponse(
        Long id,
        String title,
        String description,
        String venue,
        LocalDateTime dateTime,
        int totalSeats,
        int availableSeats,
        BigDecimal price
) {
}
