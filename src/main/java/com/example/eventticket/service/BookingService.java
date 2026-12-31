package com.example.eventticket.service;

import com.example.eventticket.dto.BookingEventResponse;
import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.BookingUserResponse;
import com.example.eventticket.dto.CreateBookingRequest;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.entity.Booking;
import com.example.eventticket.entity.BookingStatus;
import com.example.eventticket.entity.Event;
import com.example.eventticket.entity.User;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.exception.UnauthorizedException;
import com.example.eventticket.repository.BookingRepository;
import com.example.eventticket.repository.EventRepository;
import com.example.eventticket.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

@Service
public class BookingService {

    private static final int MAX_PAGE_SIZE = 100;

    private final BookingRepository bookingRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;

    public BookingService(BookingRepository bookingRepository,
                          EventRepository eventRepository,
                          UserRepository userRepository) {
        this.bookingRepository = bookingRepository;
        this.eventRepository = eventRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public BookingResponse create(String userEmail, CreateBookingRequest request) {
        User user = findUser(userEmail);
        Event event = eventRepository.findById(request.eventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));

        if (!event.getDateTime().isAfter(LocalDateTime.now())) {
            throw new ConflictException("Cannot book an event that has already started");
        }

        int availableSeats = event.getAvailableSeats();
        int requestedSeats = request.seats();
        if (requestedSeats > availableSeats) {
            throw new ConflictException("Not enough seats available: " + availableSeats + " remaining");
        }

        event.setAvailableSeats(availableSeats - requestedSeats);
        // Flushing here checks the @Version column immediately so concurrent bookings cannot overbook.
        eventRepository.saveAndFlush(event);

        Booking booking = new Booking(user, event, requestedSeats);
        Booking saved = bookingRepository.saveAndFlush(booking);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<BookingResponse> listMine(String userEmail, int page, int size) {
        User user = findUser(userEmail);
        Pageable pageable = newestFirst(page, size);
        return PageResponse.from(bookingRepository.findByUserId(user.getId(), pageable).map(this::toResponse));
    }

    @Transactional(readOnly = true)
    public PageResponse<BookingResponse> listByEvent(Long eventId, int page, int size) {
        if (!eventRepository.existsById(eventId)) {
            throw new ResourceNotFoundException("Event not found");
        }
        Pageable pageable = newestFirst(page, size);
        return PageResponse.from(bookingRepository.findByEventId(eventId, pageable).map(this::toResponse));
    }

    @Transactional
    public BookingResponse cancel(String userEmail, Long bookingId) {
        User user = findUser(userEmail);
        // The write lock makes repeated/parallel cancels of the same booking restore seats only once.
        Booking booking = bookingRepository.findOwnedForUpdate(bookingId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new ConflictException("Booking is already cancelled");
        }

        Event event = booking.getEvent();
        event.setAvailableSeats(event.getAvailableSeats() + booking.getSeats());
        eventRepository.saveAndFlush(event);

        booking.cancel();
        Booking saved = bookingRepository.saveAndFlush(booking);
        return toResponse(saved);
    }

    private User findUser(String email) {
        if (email == null || email.isBlank()) {
            throw new UnauthorizedException("Invalid access token");
        }
        return userRepository.findByEmail(AuthService.normalizeEmail(email))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private Pageable newestFirst(int page, int size) {
        return PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
    }

    private BookingResponse toResponse(Booking booking) {
        Event event = booking.getEvent();
        User user = booking.getUser();
        BigDecimal totalPrice = event.getPrice()
                .multiply(BigDecimal.valueOf(booking.getSeats()))
                .setScale(2, RoundingMode.HALF_UP);

        return new BookingResponse(
                booking.getId(),
                new BookingEventResponse(
                        event.getId(),
                        event.getTitle(),
                        event.getVenue(),
                        event.getDateTime(),
                        event.getPrice()
                ),
                new BookingUserResponse(user.getId(), user.getName(), user.getEmail()),
                booking.getSeats(),
                totalPrice,
                booking.getStatus(),
                booking.getCreatedAt()
        );
    }
}
