package com.example.eventticket.dto;

import com.example.eventticket.entity.Role;

public record UserResponse(
        Long id,
        String name,
        String email,
        Role role
) {
}
