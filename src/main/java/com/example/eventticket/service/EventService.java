package com.example.eventticket.service;

import com.example.eventticket.dto.EventRequest;
import com.example.eventticket.dto.EventResponse;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.entity.Event;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.repository.BookingRepository;
import com.example.eventticket.repository.EventRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventService {

    private static final int MAX_PAGE_SIZE = 100;

    private final EventRepository eventRepository;
    private final BookingRepository bookingRepository;

    public EventService(EventRepository eventRepository, BookingRepository bookingRepository) {
        this.eventRepository = eventRepository;
        this.bookingRepository = bookingRepository;
    }

    @Transactional
    public EventResponse create(EventRequest request) {
        Event event = new Event(
                request.title(),
                request.description(),
                request.venue(),
                request.dateTime(),
                request.totalSeats(),
                request.price()
        );
        return toResponse(eventRepository.save(event));
    }

    @Transactional(readOnly = true)
    public EventResponse getById(Long id) {
        return toResponse(findEvent(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<EventResponse> list(int page, int size, String search) {
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.ASC, "dateTime")
        );

        Page<Event> events;
        if (search == null || search.isBlank()) {
            events = eventRepository.findAll(pageable);
        } else {
            String query = search.trim();
            events = eventRepository
                    .findByTitleContainingIgnoreCaseOrVenueContainingIgnoreCaseOrDescriptionContainingIgnoreCase(
                            query, query, query, pageable);
        }
        return PageResponse.from(events.map(this::toResponse));
    }

    @Transactional
    public EventResponse update(Long id, EventRequest request) {
        Event event = findEvent(id);

        int bookedSeats = event.getTotalSeats() - event.getAvailableSeats();
        if (request.totalSeats() < bookedSeats) {
            throw new ConflictException(
                    "Total seats cannot be less than the " + bookedSeats + " seats already booked");
        }

        event.setTitle(request.title());
        event.setDescription(request.description());
        event.setVenue(request.venue());
        event.setDateTime(request.dateTime());
        event.setTotalSeats(request.totalSeats());
        event.setAvailableSeats(request.totalSeats() - bookedSeats);
        event.setPrice(request.price());

        return toResponse(event);
    }

    @Transactional
    public void delete(Long id) {
        Event event = findEvent(id);
        if (bookingRepository.existsByEventId(id)) {
            throw new ConflictException("Cannot delete an event that has bookings");
        }
        try {
            eventRepository.delete(event);
            eventRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Cannot delete an event that has bookings");
        }
    }

    private Event findEvent(Long id) {
        return eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    private EventResponse toResponse(Event event) {
        return new EventResponse(
                event.getId(),
                event.getTitle(),
                event.getDescription(),
                event.getVenue(),
                event.getDateTime(),
                event.getTotalSeats(),
                event.getAvailableSeats(),
                event.getPrice()
        );
    }
}
