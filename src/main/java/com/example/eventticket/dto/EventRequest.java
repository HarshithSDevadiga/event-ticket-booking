package com.example.eventticket.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record EventRequest(
        String title,
        String description,
        String venue,
        LocalDateTime dateTime,
        Integer totalSeats,
        BigDecimal price
) {
}
