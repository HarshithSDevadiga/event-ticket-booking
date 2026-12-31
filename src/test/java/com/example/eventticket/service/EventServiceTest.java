package com.example.eventticket.service;

import com.example.eventticket.dto.EventRequest;
import com.example.eventticket.dto.EventResponse;
import com.example.eventticket.dto.PageResponse;
import com.example.eventticket.entity.Event;
import com.example.eventticket.exception.ConflictException;
import com.example.eventticket.exception.ResourceNotFoundException;
import com.example.eventticket.repository.BookingRepository;
import com.example.eventticket.repository.EventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    private static final Long EVENT_ID = 5L;
    private static final LocalDateTime FUTURE = LocalDateTime.of(2035, 6, 15, 18, 30);

    @Mock
    private EventRepository eventRepository;

    @Mock
    private BookingRepository bookingRepository;

    @InjectMocks
    private EventService eventService;

    private Event event;

    @BeforeEach
    void setUp() {
        event = new Event("Jazz Night", "Live jazz quartet", "Town Hall", FUTURE, 10, new BigDecimal("250.50"));
        ReflectionTestUtils.setField(event, "id", EVENT_ID);
    }

    private static EventRequest request(int totalSeats) {
        return new EventRequest("Jazz Night", "Live jazz quartet", "Town Hall", FUTURE, totalSeats,
                new BigDecimal("250.50"));
    }

    // ----- create -----

    @Test
    void createSavesEventWithAllSeatsAvailable() {
        when(eventRepository.save(any(Event.class))).thenAnswer(invocation -> {
            Event saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", EVENT_ID);
            return saved;
        });

        EventResponse response = eventService.create(request(10));

        assertThat(response.id()).isEqualTo(EVENT_ID);
        assertThat(response.title()).isEqualTo("Jazz Night");
        assertThat(response.description()).isEqualTo("Live jazz quartet");
        assertThat(response.venue()).isEqualTo("Town Hall");
        assertThat(response.dateTime()).isEqualTo(FUTURE);
        assertThat(response.totalSeats()).isEqualTo(10);
        assertThat(response.availableSeats()).isEqualTo(10);
        assertThat(response.price()).isEqualTo(new BigDecimal("250.50"));

        ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
        verify(eventRepository).save(captor.capture());
        Event saved = captor.getValue();
        assertThat(saved.getTitle()).isEqualTo("Jazz Night");
        assertThat(saved.getTotalSeats()).isEqualTo(10);
        assertThat(saved.getAvailableSeats()).isEqualTo(10);
        assertThat(saved.getVersion()).isZero();
    }

    // ----- getById -----

    @Test
    void getByIdReturnsMappedEvent() {
        event.setAvailableSeats(4);
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        EventResponse response = eventService.getById(EVENT_ID);

        assertThat(response.id()).isEqualTo(EVENT_ID);
        assertThat(response.title()).isEqualTo("Jazz Night");
        assertThat(response.description()).isEqualTo("Live jazz quartet");
        assertThat(response.venue()).isEqualTo("Town Hall");
        assertThat(response.dateTime()).isEqualTo(FUTURE);
        assertThat(response.totalSeats()).isEqualTo(10);
        assertThat(response.availableSeats()).isEqualTo(4);
        assertThat(response.price()).isEqualTo(new BigDecimal("250.50"));
    }

    @Test
    void getByIdRejectsUnknownEvent() {
        when(eventRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> eventService.getById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Event not found");
    }

    // ----- list -----

    @Test
    void listWithoutSearchUsesDateTimeAscendingAndMapsPage() {
        when(eventRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(event), PageRequest.of(0, 10), 1));
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);

        PageResponse<EventResponse> page = eventService.list(0, 10, null);

        verify(eventRepository).findAll(captor.capture());
        Pageable pageable = captor.getValue();
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(10);
        assertThat(pageable.getSort().toList()).containsExactly(Sort.Order.asc("dateTime"));

        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
        assertThat(page.first()).isTrue();
        assertThat(page.last()).isTrue();
        assertThat(page.content()).hasSize(1);
        EventResponse response = page.content().get(0);
        assertThat(response.id()).isEqualTo(EVENT_ID);
        assertThat(response.title()).isEqualTo("Jazz Night");
        assertThat(response.description()).isEqualTo("Live jazz quartet");
        assertThat(response.venue()).isEqualTo("Town Hall");
        assertThat(response.dateTime()).isEqualTo(FUTURE);
        assertThat(response.totalSeats()).isEqualTo(10);
        assertThat(response.availableSeats()).isEqualTo(10);
        assertThat(response.price()).isEqualTo(new BigDecimal("250.50"));
        verifyNoMoreInteractions(eventRepository);
    }

    @Test
    void listWithBlankSearchListsAllEvents() {
        when(eventRepository.findAll(any(Pageable.class)))
                .thenAnswer(invocation -> Page.empty(invocation.getArgument(0)));

        PageResponse<EventResponse> page = eventService.list(0, 10, "   ");

        assertThat(page.content()).isEmpty();
        assertThat(page.totalElements()).isZero();
        verify(eventRepository).findAll(any(Pageable.class));
        verifyNoMoreInteractions(eventRepository);
    }

    @Test
    void listWithSearchTrimsQueryAndMatchesTitleVenueOrDescription() {
        when(eventRepository
                .findByTitleContainingIgnoreCaseOrVenueContainingIgnoreCaseOrDescriptionContainingIgnoreCase(
                        eq("Jazz"), eq("Jazz"), eq("Jazz"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(event), PageRequest.of(0, 10), 1));
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);

        PageResponse<EventResponse> page = eventService.list(0, 10, "  Jazz ");

        verify(eventRepository)
                .findByTitleContainingIgnoreCaseOrVenueContainingIgnoreCaseOrDescriptionContainingIgnoreCase(
                        eq("Jazz"), eq("Jazz"), eq("Jazz"), captor.capture());
        assertThat(captor.getValue().getSort().toList()).containsExactly(Sort.Order.asc("dateTime"));
        assertThat(page.content()).hasSize(1);
        assertThat(page.content().get(0).id()).isEqualTo(EVENT_ID);
        verifyNoMoreInteractions(eventRepository);
    }

    @Test
    void listClampsNegativePageAndOversizedPageSize() {
        when(eventRepository.findAll(any(Pageable.class)))
                .thenAnswer(invocation -> Page.empty(invocation.getArgument(0)));
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);

        PageResponse<EventResponse> page = eventService.list(-2, 500, null);

        verify(eventRepository).findAll(captor.capture());
        assertThat(captor.getValue().getPageNumber()).isZero();
        assertThat(captor.getValue().getPageSize()).isEqualTo(100);
        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(100);
        assertThat(page.content()).isEmpty();
        assertThat(page.first()).isTrue();
        assertThat(page.last()).isTrue();
    }

    @Test
    void listClampsNonPositivePageSizeToOne() {
        when(eventRepository.findAll(any(Pageable.class)))
                .thenAnswer(invocation -> Page.empty(invocation.getArgument(0)));
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);

        eventService.list(0, 0, null);

        verify(eventRepository).findAll(captor.capture());
        assertThat(captor.getValue().getPageNumber()).isZero();
        assertThat(captor.getValue().getPageSize()).isEqualTo(1);
    }

    // ----- update -----

    @Test
    void updateChangesFieldsAndSetsAvailableSeatsToTotalMinusBooked() {
        event.setAvailableSeats(7); // 3 seats already booked
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        EventRequest update = new EventRequest(
                "Jazz Night 2035",
                "Updated description",
                "Grand Hall",
                FUTURE.plusDays(1),
                12,
                new BigDecimal("300.00"));

        EventResponse response = eventService.update(EVENT_ID, update);

        assertThat(response.id()).isEqualTo(EVENT_ID);
        assertThat(response.title()).isEqualTo("Jazz Night 2035");
        assertThat(response.description()).isEqualTo("Updated description");
        assertThat(response.venue()).isEqualTo("Grand Hall");
        assertThat(response.dateTime()).isEqualTo(FUTURE.plusDays(1));
        assertThat(response.totalSeats()).isEqualTo(12);
        assertThat(response.availableSeats()).isEqualTo(9);
        assertThat(response.price()).isEqualTo(new BigDecimal("300.00"));
        assertThat(event.getTitle()).isEqualTo("Jazz Night 2035");
        assertThat(event.getDescription()).isEqualTo("Updated description");
        assertThat(event.getVenue()).isEqualTo("Grand Hall");
        assertThat(event.getDateTime()).isEqualTo(FUTURE.plusDays(1));
        assertThat(event.getTotalSeats()).isEqualTo(12);
        assertThat(event.getAvailableSeats()).isEqualTo(9);
        assertThat(event.getPrice()).isEqualTo(new BigDecimal("300.00"));
        verify(eventRepository).findById(EVENT_ID);
        verifyNoMoreInteractions(eventRepository, bookingRepository);
    }

    @Test
    void updateAllowsTotalSeatsEqualToBookedSeats() {
        event.setAvailableSeats(7); // 3 seats already booked
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        EventResponse response = eventService.update(EVENT_ID, request(3));

        assertThat(response.totalSeats()).isEqualTo(3);
        assertThat(response.availableSeats()).isZero();
        assertThat(event.getTotalSeats()).isEqualTo(3);
        assertThat(event.getAvailableSeats()).isZero();
        verifyNoMoreInteractions(eventRepository, bookingRepository);
    }

    @Test
    void updateKeepsAvailableSeatsWhenTotalSeatsDoNotChange() {
        event.setAvailableSeats(6); // 4 seats already booked
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        EventResponse response = eventService.update(EVENT_ID, request(10));

        assertThat(response.totalSeats()).isEqualTo(10);
        assertThat(response.availableSeats()).isEqualTo(6);
        verifyNoMoreInteractions(eventRepository, bookingRepository);
    }

    @Test
    void updateRejectsTotalSeatsBelowBookedSeats() {
        event.setAvailableSeats(7); // 3 seats already booked
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> eventService.update(EVENT_ID, request(2)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Total seats cannot be less than the 3 seats already booked");

        assertThat(event.getTitle()).isEqualTo("Jazz Night");
        assertThat(event.getTotalSeats()).isEqualTo(10);
        assertThat(event.getAvailableSeats()).isEqualTo(7);
        assertThat(event.getPrice()).isEqualTo(new BigDecimal("250.50"));
        verifyNoMoreInteractions(eventRepository, bookingRepository);
    }

    @Test
    void updateRejectsUnknownEvent() {
        when(eventRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> eventService.update(99L, request(10)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Event not found");

        verifyNoMoreInteractions(eventRepository, bookingRepository);
    }

    // ----- delete -----

    @Test
    void deleteRemovesEventWithoutBookings() {
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(bookingRepository.existsByEventId(EVENT_ID)).thenReturn(false);

        eventService.delete(EVENT_ID);

        verify(eventRepository).findById(EVENT_ID);
        verify(bookingRepository).existsByEventId(EVENT_ID);
        verify(eventRepository).delete(event);
        verify(eventRepository).flush();
        verifyNoMoreInteractions(eventRepository, bookingRepository);
    }

    @Test
    void deleteRejectsEventWithBookings() {
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(bookingRepository.existsByEventId(EVENT_ID)).thenReturn(true);

        assertThatThrownBy(() -> eventService.delete(EVENT_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot delete an event that has bookings");

        verify(eventRepository, never()).delete(any(Event.class));
        verify(eventRepository, never()).flush();
    }

    @Test
    void deleteTranslatesDataIntegrityViolationToConflict() {
        when(eventRepository.findById(EVENT_ID)).thenReturn(Optional.of(event));
        when(bookingRepository.existsByEventId(EVENT_ID)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("fk_bookings_event"))
                .when(eventRepository).flush();

        assertThatThrownBy(() -> eventService.delete(EVENT_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Cannot delete an event that has bookings");

        verify(eventRepository).delete(event);
        verify(eventRepository).flush();
    }

    @Test
    void deleteRejectsUnknownEvent() {
        when(eventRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> eventService.delete(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Event not found");

        verifyNoInteractions(bookingRepository);
        verify(eventRepository, never()).delete(any(Event.class));
    }
}
