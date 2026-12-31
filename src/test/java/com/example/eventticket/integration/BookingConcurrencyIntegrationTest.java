package com.example.eventticket.integration;

import com.example.eventticket.dto.BookingResponse;
import com.example.eventticket.dto.CreateBookingRequest;
import com.example.eventticket.entity.BookingStatus;
import com.example.eventticket.entity.Event;
import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.repository.EventRepository;
import com.example.eventticket.repository.UserRepository;
import com.example.eventticket.service.BookingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the real PostgreSQL transaction and locking behaviour under concurrency.
 */
@SpringBootTest
class BookingConcurrencyIntegrationTest {

    @Autowired
    private BookingService bookingService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String prefix = "it-conc-" + System.nanoTime();

    @AfterEach
    void cleanUp() {
        String pattern = prefix + "%";
        jdbcTemplate.update(
                "delete from bookings where event_id in (select id from events where title like ?) "
                        + "or user_id in (select id from users where email like ?)",
                pattern, pattern);
        jdbcTemplate.update("delete from events where title like ?", pattern);
        jdbcTemplate.update("delete from users where email like ?", pattern);
    }

    @Test
    void concurrentBookingsNeverOverbookASmallEvent() throws Exception {
        int threads = 10;
        int totalSeats = 10;
        int seatsPerBooking = 2;

        Event event = eventRepository.save(new Event(
                prefix + " Concert",
                "Concurrency test event",
                "Test Hall",
                LocalDateTime.now().plusDays(30).withNano(0),
                totalSeats,
                new BigDecimal("100.00")));
        Long eventId = event.getId();

        List<String> emails = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String email = prefix + "-user-" + i + "@example.test";
            emails.add(email);
            userRepository.save(new User("Concurrency User " + i, email, "not-used", Role.USER));
        }

        List<Future<Throwable>> futures = new ArrayList<>();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            for (String email : emails) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            return new IllegalStateException("Start gate timed out");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return ex;
                    }
                    try {
                        bookingService.create(email, new CreateBookingRequest(eventId, seatsPerBooking));
                        return null;
                    } catch (Throwable failure) {
                        return failure;
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int successes = 0;
            List<Throwable> failures = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                Throwable outcome = future.get(30, TimeUnit.SECONDS);
                if (outcome == null) {
                    successes++;
                } else {
                    failures.add(outcome);
                }
            }

            assertThat(successes)
                    .as("At least one booking must succeed and successful bookings must fit in the event")
                    .isBetween(1, totalSeats / seatsPerBooking);
            assertThat(successes + failures.size()).isEqualTo(threads);
            for (Throwable failure : failures) {
                assertThat(failure instanceof ConflictException || failure instanceof OptimisticLockingFailureException)
                        .as("Unexpected failure type: %s: %s", failure.getClass().getName(), failure.getMessage())
                        .isTrue();
            }

            Integer availableSeats = jdbcTemplate.queryForObject(
                    "select available_seats from events where id = ?", Integer.class, eventId);
            Integer storedTotalSeats = jdbcTemplate.queryForObject(
                    "select total_seats from events where id = ?", Integer.class, eventId);
            Integer confirmedBookings = jdbcTemplate.queryForObject(
                    "select count(*) from bookings where event_id = ? and status = 'CONFIRMED'", Integer.class, eventId);
            Integer bookedSeats = jdbcTemplate.queryForObject(
                    "select coalesce(sum(seats), 0) from bookings where event_id = ? and status = 'CONFIRMED'",
                    Integer.class, eventId);

            assertThat(storedTotalSeats).isEqualTo(totalSeats);
            assertThat(successes).isEqualTo(confirmedBookings);
            assertThat(bookedSeats).isEqualTo(successes * seatsPerBooking);
            assertThat(availableSeats).isEqualTo(totalSeats - bookedSeats);
            assertThat(availableSeats).isNotNegative();
        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void parallelCancelsRestoreSeatsOnlyOnce() throws Exception {
        int totalSeats = 5;
        int threads = 4;

        Event event = eventRepository.save(new Event(
                prefix + " Cancel Test",
                "Parallel cancel test event",
                "Test Hall",
                LocalDateTime.now().plusDays(30).withNano(0),
                totalSeats,
                new BigDecimal("75.00")));
        Long eventId = event.getId();
        String email = prefix + "-cancel-user@example.test";
        userRepository.save(new User("Cancel User", email, "not-used", Role.USER));

        BookingResponse created = bookingService.create(email, new CreateBookingRequest(eventId, 3));
        assertThat(created.status()).isEqualTo(BookingStatus.CONFIRMED);
        Long bookingId = created.id();
        assertThat(availableSeats(eventId)).isEqualTo(2);

        List<Future<Throwable>> futures = new ArrayList<>();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            return new IllegalStateException("Start gate timed out");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return ex;
                    }
                    try {
                        bookingService.cancel(email, bookingId);
                        return null;
                    } catch (Throwable failure) {
                        return failure;
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int successes = 0;
            List<Throwable> failures = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                Throwable outcome = future.get(30, TimeUnit.SECONDS);
                if (outcome == null) {
                    successes++;
                } else {
                    failures.add(outcome);
                }
            }

            assertThat(successes).isEqualTo(1);
            assertThat(failures).hasSize(threads - 1);
            for (Throwable failure : failures) {
                assertThat(failure)
                        .isInstanceOf(ConflictException.class)
                        .hasMessage("Booking is already cancelled");
            }

            assertThat(availableSeats(eventId)).isEqualTo(totalSeats);
            assertThat(jdbcTemplate.queryForObject(
                    "select status from bookings where id = ?", String.class, bookingId)).isEqualTo("CANCELLED");
            assertThat(jdbcTemplate.queryForObject(
                    "select seats from bookings where id = ?", Integer.class, bookingId)).isEqualTo(3);
            // One version bump for booking and one for cancelling; failed cancels must not touch the event.
            assertThat(jdbcTemplate.queryForObject(
                    "select version from events where id = ?", Long.class, eventId)).isEqualTo(2L);
        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private int availableSeats(Long eventId) {
        Integer seats = jdbcTemplate.queryForObject(
                "select available_seats from events where id = ?", Integer.class, eventId);
        return seats == null ? -1 : seats;
    }
}
