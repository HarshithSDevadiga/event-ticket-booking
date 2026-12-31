package com.example.eventticket.service;

import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.CreateBookingRequest;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.entity.Booking;
import com.example.eventticket.entity.BookingStatus;
import com.example.eventticket.entity.Event;
import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.exception.UnauthorizedException;
import com.example.eventticket.repository.BookingRepository;
import com.example.eventticket.repository.EventRepository;
import com.example.eventticket.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final String EMAIL = "asha@example.com";
    private static final Long USER_ID = 7L;
    private static final Long EVENT_ID = 5L;
    private static final Long BOOKING_ID = 100L;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private BookingService bookingService;

    private User user;
    private Event event;

    @BeforeEach
    void setUp() {
        user = new User("Asha Rao", EMAIL, "hash", Role.USER);
        ReflectionTestUtils.setField(user, "id", USER_ID);
        event = new Event("Jazz Night", "Live jazz quartet", "Town Hall",
                LocalDateTime.now().plusDays(10), 10, new BigDecimal("250.50"));
        ReflectionTestUtils.setField(event, "id", EVENT_ID);
    }

    // ----- create -----

    @Test
    void createDecrementsAvailableSeatsAndReturnsBookingDetails() {
        event.setAvailableSeats(5);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(eventRepository.saveAndFlush(event)).thenReturn(event);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(invocation -> {
            Booking booking = invocation.getArgument(0);
            ReflectionTestUtils.setField(booking, "id", BOOKING_ID);
            return booking;
        });

        BookingResponse response = bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 2));

        assertThat(response.id()).isEqualTo(BOOKING_ID);
        assertThat(response.seats()).isEqualTo(2);
        assertThat(response.totalPrice()).isEqualTo(new BigDecimal("501.00"));
        assertThat(response.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(response.createdAt()).isNotNull();
        assertThat(response.event().id()).isEqualTo(EVENT_ID);
        assertThat(response.event().title()).isEqualTo("Jazz Night");
        assertThat(response.event().venue()).isEqualTo("Town Hall");
        assertThat(response.event().dateTime()).isEqualTo(event.getDateTime());
        assertThat(response.event().price()).isEqualTo(new BigDecimal("250.50"));
        assertThat(response.user().id()).isEqualTo(USER_ID);
        assertThat(response.user().name()).isEqualTo("Asha Rao");
        assertThat(response.user().email()).isEqualTo(EMAIL);
        assertThat(event.getAvailableSeats()).isEqualTo(3);

        ArgumentCaptor<Booking> bookingCaptor = ArgumentCaptor.forClass(Booking.class);
        InOrder order = inOrder(eventRepository, bookingRepository);
        order.verify(eventRepository).saveAndFlush(event);
        order.verify(bookingRepository).saveAndFlush(bookingCaptor.capture());
        Booking saved = bookingCaptor.getValue();
        assertThat(saved.getUser()).isSameAs(user);
        assertThat(saved.getEvent()).isSameAs(event);
        assertThat(saved.getSeats()).isEqualTo(2);
        assertThat(saved.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void createAllowsBookingEveryRemainingSeat() {
        event.setAvailableSeats(3);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(eventRepository.saveAndFlush(event)).thenReturn(event);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(invocation -> {
            Booking booking = invocation.getArgument(0);
            ReflectionTestUtils.setField(booking, "id", BOOKING_ID);
            return booking;
        });

        BookingResponse response = bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 3));

        assertThat(response.seats()).isEqualTo(3);
        assertThat(response.totalPrice()).isEqualTo(new BigDecimal("751.50"));
        assertThat(event.getAvailableSeats()).isZero();
    }

    @Test
    void createRoundsTotalPriceToTwoDecimals() {
        event.setPrice(new BigDecimal("19.99"));
        event.setAvailableSeats(10);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(eventRepository.saveAndFlush(event)).thenReturn(event);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BookingResponse response = bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 3));

        assertThat(response.totalPrice()).isEqualTo(new BigDecimal("59.97"));
    }

    @Test
    void createRejectsRequestForMoreSeatsThanAvailable() {
        event.setAvailableSeats(2);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 3)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Not enough seats available: 2 remaining");

        assertThat(event.getAvailableSeats()).isEqualTo(2);
        verify(eventRepository, never()).saveAndFlush(any(Event.class));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void createRejectsBookingForPastEvent() {
        event.setDateTime(LocalDateTime.now().minusMinutes(1));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 1)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot book an event that has already started");

        assertThat(event.getAvailableSeats()).isEqualTo(10);
        verify(eventRepository, never()).saveAndFlush(any(Event.class));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void createRejectsUnknownEvent() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bookingService.create(EMAIL, new CreateBookingRequest(99L, 1)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Event not found");

        verify(eventRepository, never()).saveAndFlush(any(Event.class));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void createRejectsUnknownUser() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 1)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");

        verifyNoInteractions(eventRepository, bookingRepository);
    }

    @Test
    void createRejectsBlankUserEmailWithoutTouchingRepositories() {
        assertThatThrownBy(() -> bookingService.create(null, new CreateBookingRequest(EVENT_ID, 1)))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid access token");
        assertThatThrownBy(() -> bookingService.create("   ", new CreateBookingRequest(EVENT_ID, 1)))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid access token");

        verifyNoInteractions(userRepository, eventRepository, bookingRepository);
    }

    @Test
    void createLooksUpUserByNormalizedEmail() {
        event.setAvailableSeats(5);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(eventRepository.saveAndFlush(event)).thenReturn(event);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(invocation -> invocation.getArgument(0));

        bookingService.create("  Asha@Example.COM ", new CreateBookingRequest(EVENT_ID, 1));

        verify(userRepository).findByEmail(EMAIL);
        assertThat(event.getAvailableSeats()).isEqualTo(4);
    }

    @Test
    void createFailsWithoutSavingBookingWhenVersionCheckFails() {
        event.setAvailableSeats(5);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(eventRepository.saveAndFlush(event)).thenThrow(new OptimisticLockingFailureException("stale version"));

        assertThatThrownBy(() -> bookingService.create(EMAIL, new CreateBookingRequest(EVENT_ID, 2)))
                .isInstanceOf(OptimisticLockingFailureException.class)
                .hasMessage("stale version");

        verify(bookingRepository, never()).saveAndFlush(any(Booking.class));
    }

    // ----- listMine -----

    @Test
    void listMineReturnsNewestFirstPageAndMapsBookings() {
        Instant createdAt = Instant.parse("2035-01-02T10:15:30Z");
        Booking booking = booking(BOOKING_ID, user, event, 2, createdAt);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(bookingRepository.findByUserId(eq(USER_ID), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(booking), PageRequest.of(1, 5), 12));
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);

        PageResponse<BookingResponse> page = bookingService.listMine("  Asha@Example.COM ", 1, 5);

        verify(bookingRepository).findByUserId(eq(USER_ID), pageableCaptor.capture());
        Pageable pageable = pageableCaptor.getValue();
        assertThat(pageable.getPageNumber()).isEqualTo(1);
        assertThat(pageable.getPageSize()).isEqualTo(5);
        assertThat(pageable.getSort().toList())
                .containsExactly(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(5);
        assertThat(page.totalElements()).isEqualTo(12);
        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.first()).isFalse();
        assertThat(page.last()).isFalse();
        assertThat(page.content()).hasSize(1);
        BookingResponse response = page.content().get(0);
        assertThat(response.id()).isEqualTo(BOOKING_ID);
        assertThat(response.seats()).isEqualTo(2);
        assertThat(response.totalPrice()).isEqualTo(new BigDecimal("501.00"));
        assertThat(response.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(response.createdAt()).isEqualTo(createdAt);
        assertThat(response.event().id()).isEqualTo(EVENT_ID);
        assertThat(response.event().title()).isEqualTo("Jazz Night");
        assertThat(response.user().id()).isEqualTo(USER_ID);
        assertThat(response.user().email()).isEqualTo(EMAIL);
    }

    @Test
    void listMineClampsNegativePageAndOversizedPageSize() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(bookingRepository.findByUserId(eq(USER_ID), any(Pageable.class)))
                .thenAnswer(invocation -> new PageImpl<Booking>(List.of(), invocation.getArgument(1), 0));
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);

        PageResponse<BookingResponse> page = bookingService.listMine(EMAIL, -3, 500);

        verify(bookingRepository).findByUserId(eq(USER_ID), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageNumber()).isZero();
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(100);
        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(100);
        assertThat(page.totalElements()).isZero();
        assertThat(page.totalPages()).isZero();
        assertThat(page.first()).isTrue();
        assertThat(page.last()).isTrue();
        assertThat(page.content()).isEmpty();
    }

    @Test
    void listMineClampsNonPositivePageSizeToOne() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(bookingRepository.findByUserId(eq(USER_ID), any(Pageable.class)))
                .thenAnswer(invocation -> new PageImpl<Booking>(List.of(), invocation.getArgument(1), 0));
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);

        bookingService.listMine(EMAIL, 0, 0);

        verify(bookingRepository).findByUserId(eq(USER_ID), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageNumber()).isZero();
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(1);
    }

    @Test
    void listMineRejectsUnknownUser() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bookingService.listMine(EMAIL, 0, 10))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");

        verifyNoInteractions(bookingRepository);
    }

    @Test
    void listMineRejectsBlankUserEmail() {
        assertThatThrownBy(() -> bookingService.listMine(" ", 0, 10))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid access token");

        verifyNoInteractions(userRepository, bookingRepository);
    }

    // ----- listByEvent -----

    @Test
    void listByEventReturnsNewestFirstPageWhenEventExists() {
        Instant createdAt = Instant.parse("2035-01-03T08:00:00Z");
        Booking booking = booking(BOOKING_ID, user, event, 1, createdAt);
        when(eventRepository.existsById(EVENT_ID)).thenReturn(true);
        when(bookingRepository.findByEventId(eq(EVENT_ID), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(booking), PageRequest.of(0, 10), 1));
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);

        PageResponse<BookingResponse> page = bookingService.listByEvent(EVENT_ID, 0, 10);

        verify(bookingRepository).findByEventId(eq(EVENT_ID), pageableCaptor.capture());
        Pageable pageable = pageableCaptor.getValue();
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(10);
        assertThat(pageable.getSort().toList())
                .containsExactly(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
        assertThat(page.first()).isTrue();
        assertThat(page.last()).isTrue();
        assertThat(page.content()).hasSize(1);
        BookingResponse response = page.content().get(0);
        assertThat(response.id()).isEqualTo(BOOKING_ID);
        assertThat(response.seats()).isEqualTo(1);
        assertThat(response.totalPrice()).isEqualTo(new BigDecimal("250.50"));
        assertThat(response.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(response.createdAt()).isEqualTo(createdAt);
        assertThat(response.user().id()).isEqualTo(USER_ID);
        assertThat(response.event().id()).isEqualTo(EVENT_ID);
    }

    @Test
    void listByEventRejectsUnknownEvent() {
        when(eventRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> bookingService.listByEvent(99L, 0, 10))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Event not found");

        verifyNoInteractions(bookingRepository);
    }

    // ----- cancel -----

    @Test
    void cancelRestoresSeatsAndMarksBookingCancelled() {
        event.setAvailableSeats(3);
        Booking booking = booking(BOOKING_ID, user, event, 2, Instant.parse("2035-01-01T10:00:00Z"));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(bookingRepository.findOwnedForUpdate(BOOKING_ID, USER_ID)).thenReturn(Optional.of(booking));
        when(eventRepository.saveAndFlush(event)).thenReturn(event);
        when(bookingRepository.saveAndFlush(booking)).thenReturn(booking);

        BookingResponse response = bookingService.cancel(EMAIL, BOOKING_ID);

        assertThat(response.id()).isEqualTo(BOOKING_ID);
        assertThat(response.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(response.seats()).isEqualTo(2);
        assertThat(response.totalPrice()).isEqualTo(new BigDecimal("501.00"));
        assertThat(response.user().id()).isEqualTo(USER_ID);
        assertThat(response.event().id()).isEqualTo(EVENT_ID);
        assertThat(event.getAvailableSeats()).isEqualTo(5);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);

        InOrder order = inOrder(bookingRepository, eventRepository);
        order.verify(bookingRepository).findOwnedForUpdate(BOOKING_ID, USER_ID);
        order.verify(eventRepository).saveAndFlush(event);
        order.verify(bookingRepository).saveAndFlush(booking);
    }

    @Test
    void cancelRejectsAlreadyCancelledBookingWithoutRestoringSeatsAgain() {
        event.setAvailableSeats(5);
        Booking booking = booking(BOOKING_ID, user, event, 2, Instant.parse("2035-01-01T10:00:00Z"));
        booking.cancel();
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(bookingRepository.findOwnedForUpdate(BOOKING_ID, USER_ID)).thenReturn(Optional.of(booking));

        assertThatThrownBy(() -> bookingService.cancel(EMAIL, BOOKING_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Booking is already cancelled");

        assertThat(event.getAvailableSeats()).isEqualTo(5);
        verify(eventRepository, never()).saveAndFlush(any(Event.class));
        verify(bookingRepository, never()).saveAndFlush(any(Booking.class));
    }

    @Test
    void cancelRejectsMissingOrNotOwnedBooking() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(bookingRepository.findOwnedForUpdate(999L, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bookingService.cancel(EMAIL, 999L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Booking not found");

        verify(eventRepository, never()).saveAndFlush(any(Event.class));
        verify(bookingRepository, never()).saveAndFlush(any(Booking.class));
    }

    @Test
    void cancelRejectsBlankUserEmail() {
        assertThatThrownBy(() -> bookingService.cancel(null, BOOKING_ID))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid access token");

        verifyNoInteractions(userRepository, bookingRepository, eventRepository);
    }

    @Test
    void cancelRejectsUnknownUser() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bookingService.cancel(EMAIL, BOOKING_ID))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");

        verifyNoInteractions(bookingRepository, eventRepository);
    }

    @Test
    void createAndCancelAreTransactionalAndReadsAreReadOnly() throws NoSuchMethodException {
        assertThat(BookingService.class
                .getMethod("create", String.class, CreateBookingRequest.class)
                .getAnnotation(Transactional.class)).isNotNull();
        assertThat(BookingService.class
                .getMethod("cancel", String.class, Long.class)
                .getAnnotation(Transactional.class)).isNotNull();
        assertThat(BookingService.class
                .getMethod("listMine", String.class, int.class, int.class)
                .getAnnotation(Transactional.class).readOnly()).isTrue();
        assertThat(BookingService.class
                .getMethod("listByEvent", Long.class, int.class, int.class)
                .getAnnotation(Transactional.class).readOnly()).isTrue();
    }

    private static Booking booking(Long id, User user, Event event, int seats, Instant createdAt) {
        Booking booking = new Booking(user, event, seats);
        ReflectionTestUtils.setField(booking, "id", id);
        ReflectionTestUtils.setField(booking, "createdAt", createdAt);
        return booking;
    }
}
