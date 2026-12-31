package com.example.eventticket;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class EventTicketBookingApplication {

    public static void main(String[] args) {
        SpringApplication.run(EventTicketBookingApplication.class, args);
    }
}
