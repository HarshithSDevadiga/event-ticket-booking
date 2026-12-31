package com.example.eventticket.repository;

import com.example.eventticket.entity.Event;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventRepository extends JpaRepository<Event, Long> {

    Page<Event> findByTitleContainingIgnoreCaseOrVenueContainingIgnoreCaseOrDescriptionContainingIgnoreCase(
            String title, String venue, String description, Pageable pageable);
}
