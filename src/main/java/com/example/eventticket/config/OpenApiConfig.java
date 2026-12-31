package com.example.eventticket.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI eventTicketOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Event Ticket Booking API")
                .description("Browse events, book seats, and manage events.")
                .version("v1"));
    }
}
