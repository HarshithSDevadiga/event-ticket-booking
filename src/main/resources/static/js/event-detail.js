import {
    ApiError,
    actionButton,
    apiFetch,
    clearFormErrors,
    clearSession,
    currentRelative,
    displayFieldErrors,
    el,
    formatEventDateTime,
    formatPrice,
    formatSeats,
    getEventStatus,
    getSession,
    handleAuthError,
    isEventPast,
    loginUrlFor,
    parsePositiveId,
    registerUrlFor,
    setFlash
} from './core.js';
import {
    clearAlert,
    initHeader,
    renderAlert,
    renderEmpty,
    renderError,
    showFlash
} from './ui.js';

const eventId = parsePositiveId(new URLSearchParams(location.search).get('id') || '');
const BOOK_BUTTON_LABEL = 'Book seats';
const BOOK_ADDITIONAL_BUTTON_LABEL = 'Book additional';
const CONFIRM_BUTTON_LABEL = 'Confirm booking';
const BOOKING_SCAN_PAGE_SIZE = 100;

let currentEvent = null;
let requestId = 0;
let hasConfirmedBooking = false;
let pendingBooking = null;
let bookingInFlight = false;

const dom = {
    feedback: document.getElementById('event-feedback'),
    loading: document.getElementById('event-loading'),
    details: document.getElementById('event-details'),
    status: document.getElementById('event-status'),
    title: document.getElementById('event-title'),
    date: document.getElementById('event-date'),
    venue: document.getElementById('event-venue'),
    seats: document.getElementById('event-seats'),
    description: document.getElementById('event-description'),
    bookingPrice: document.getElementById('booking-price'),
    bookingAvailability: document.getElementById('booking-availability'),
    bookingSuccess: document.getElementById('booking-success'),
    bookingNote: document.getElementById('booking-note'),
    bookingFeedback: document.getElementById('booking-feedback'),
    form: document.getElementById('booking-form'),
    seatsInput: document.getElementById('seats'),
    seatsHint: document.getElementById('seats-hint'),
    total: document.getElementById('booking-total'),
    submit: document.getElementById('booking-submit'),
    confirmBox: document.getElementById('booking-confirm'),
    confirmTitle: document.getElementById('booking-confirm-title'),
    confirmText: document.getElementById('booking-confirm-text'),
    confirmSubmit: document.getElementById('booking-confirm-submit'),
    confirmCancel: document.getElementById('booking-confirm-cancel')
};

function parseSeatInput(value) {
    const raw = String(value).trim();
    if (!/^-?\d+$/.test(raw)) {
        return null;
    }
    const number = Number(raw);
    return Number.isSafeInteger(number) ? number : null;
}

function updateTotal() {
    const seats = parseSeatInput(dom.seatsInput.value);
    if (!currentEvent || seats === null || seats < 1) {
        dom.total.textContent = '—';
        return;
    }
    dom.total.textContent = formatPrice(Number(currentEvent.price) * seats);
}

function updateBookButton() {
    dom.submit.textContent = hasConfirmedBooking ? BOOK_ADDITIONAL_BUTTON_LABEL : BOOK_BUTTON_LABEL;
}

function setConfirmSubmitting(value) {
    bookingInFlight = value;
    dom.confirmSubmit.disabled = value;
    dom.confirmCancel.disabled = value;
    dom.confirmSubmit.textContent = value ? 'Booking...' : CONFIRM_BUTTON_LABEL;
}

function resetConfirmation() {
    pendingBooking = null;
    dom.confirmBox.hidden = true;
    dom.confirmSubmit.disabled = false;
    dom.confirmCancel.disabled = false;
    dom.confirmSubmit.textContent = CONFIRM_BUTTON_LABEL;
}

function closeConfirmation({ focusSubmit = true } = {}) {
    resetConfirmation();
    dom.form.hidden = false;
    if (focusSubmit) {
        dom.submit.focus();
    }
}

function openConfirmation(seats) {
    const total = Number(currentEvent.price) * seats;
    pendingBooking = { seats };
    updateBookButton();
    dom.confirmTitle.textContent = hasConfirmedBooking
        ? 'Confirm additional booking?'
        : 'Confirm this booking?';
    dom.confirmText.textContent = hasConfirmedBooking
        ? `Add ${formatSeats(seats)} for ${currentEvent.title}, total ${formatPrice(total)}. This will be a separate booking from your existing one.`
        : `Reserve ${formatSeats(seats)} for ${currentEvent.title}, total ${formatPrice(total)}. You can cancel it later from My bookings.`;
    dom.confirmSubmit.disabled = false;
    dom.confirmCancel.disabled = false;
    dom.confirmSubmit.textContent = CONFIRM_BUTTON_LABEL;
    dom.form.hidden = true;
    dom.confirmBox.hidden = false;
    dom.confirmCancel.focus();
}

function switchAccount() {
    clearSession();
    setFlash('Signed out', 'Log in with a user account to book seats.', { tone: 'info' });
    location.href = loginUrlFor(currentRelative());
}

function renderBookingMessage({ title, message, actions = [] }) {
    dom.bookingNote.replaceChildren(el('div', { className: 'booking-message' }, [
        el('h3', { text: title }),
        el('p', { text: message }),
        actions.length > 0
            ? el('div', { className: 'booking-message-actions' },
                actions.map((action) => actionButton(action, action.variant || 'secondary')))
            : null
    ]));
}

function renderBookingOptions(event, options = {}) {
    const { preserveFeedback = false } = options;

    resetConfirmation();
    dom.bookingNote.replaceChildren();
    dom.form.hidden = true;
    if (!preserveFeedback) {
        clearAlert(dom.bookingFeedback);
        clearFormErrors(dom.form);
    }

    if (isEventPast(event)) {
        renderBookingMessage({
            title: 'Booking closed',
            message: 'This event has already started, so seats can no longer be booked.',
            actions: [{ label: 'Browse events', href: 'index.html', variant: 'secondary' }]
        });
        return;
    }

    if (event.availableSeats <= 0) {
        renderBookingMessage({
            title: 'Sold out',
            message: 'All seats for this event have been booked. Check back later in case seats are released.'
        });
        return;
    }

    const session = getSession();
    if (!session) {
        renderBookingMessage({
            title: 'Sign in to book',
            message: 'Log in or create a user account to reserve seats for this event.',
            actions: [
                { label: 'Log in to book', href: loginUrlFor(currentRelative()), variant: 'primary' },
                { label: 'Create an account', href: registerUrlFor(currentRelative()), variant: 'secondary' }
            ]
        });
        return;
    }

    if (session.user.role !== 'USER') {
        renderBookingMessage({
            title: 'User account required',
            message: 'Admin accounts manage events and cannot book tickets. Log in with a user account to reserve seats.',
            actions: [{ label: 'Log in as a user', onClick: switchAccount, variant: 'primary' }]
        });
        return;
    }

    updateBookButton();
    dom.form.hidden = false;
    dom.seatsInput.max = String(event.availableSeats);
    dom.seatsHint.textContent = `Choose between 1 and ${formatSeats(event.availableSeats)}.`;
    const seats = parseSeatInput(dom.seatsInput.value);
    if (seats === null || seats < 1) {
        dom.seatsInput.value = '1';
    } else if (seats > event.availableSeats) {
        dom.seatsInput.value = String(event.availableSeats);
    }
    updateTotal();
}

function applyEvent(event, options = {}) {
    currentEvent = event;
    const status = getEventStatus(event);

    dom.status.textContent = status.label;
    dom.status.className = `pill pill-${status.tone}`;
    dom.title.textContent = event.title;
    dom.date.textContent = formatEventDateTime(event.dateTime);
    dom.venue.textContent = event.venue;
    dom.seats.textContent = `${event.availableSeats} of ${event.totalSeats} available`;
    dom.description.textContent = event.description;
    dom.bookingPrice.textContent = formatPrice(event.price);
    dom.bookingAvailability.textContent = `${event.availableSeats} of ${event.totalSeats} available`;

    renderBookingOptions(event, options);
}

function showNotFound(message) {
    document.title = 'Event not found | Event Tickets';
    dom.loading.hidden = true;
    dom.details.hidden = true;
    renderEmpty(dom.feedback, {
        title: 'Event not found',
        message,
        actions: [{ label: 'Browse events', href: 'index.html', variant: 'primary' }]
    });
}

async function hasExistingConfirmedBooking(targetEventId) {
    const session = getSession();
    if (!session || session.user.role !== 'USER') {
        return false;
    }
    try {
        let page = 0;
        let totalPages = 1;
        while (page < totalPages) {
            const data = await apiFetch(
                `/api/bookings?page=${page}&size=${BOOKING_SCAN_PAGE_SIZE}`
            );
            if (Array.isArray(data.content) && data.content.some(
                (booking) => booking.event.id === targetEventId && booking.status === 'CONFIRMED'
            )) {
                return true;
            }
            totalPages = Number.isInteger(data.totalPages) ? data.totalPages : 0;
            page += 1;
        }
    } catch (error) {
        handleAuthError(error);
    }
    return false;
}

async function loadEvent() {
    if (!eventId) {
        showNotFound('This event link is invalid. Choose an event from the list to continue.');
        return;
    }

    const request = ++requestId;
    dom.feedback.replaceChildren();
    dom.loading.hidden = false;
    dom.details.hidden = true;

    try {
        const [event, confirmed] = await Promise.all([
            apiFetch(`/api/events/${eventId}`, { auth: false }),
            hasExistingConfirmedBooking(eventId)
        ]);
        if (request !== requestId) {
            return;
        }
        hasConfirmedBooking = confirmed;
        dom.loading.hidden = true;
        document.title = `${event.title} | Event Tickets`;
        applyEvent(event);
        dom.details.hidden = false;
    } catch (error) {
        if (request !== requestId) {
            return;
        }
        dom.loading.hidden = true;
        if (error instanceof ApiError && error.status === 404) {
            showNotFound('This event may have been removed, or the link is incorrect.');
        } else {
            renderError(dom.feedback, {
                title: "Couldn't load this event",
                message: error.message,
                onRetry: () => loadEvent()
            });
        }
    }
}

function validateSeats(event) {
    const raw = dom.seatsInput.value.trim();
    if (!raw) {
        return { error: 'Number of seats is required.' };
    }
    const seats = parseSeatInput(raw);
    if (seats === null) {
        return { error: 'Enter the number of seats as a whole number.' };
    }
    if (seats < 1) {
        return { error: 'Book at least 1 seat.' };
    }
    if (seats > event.availableSeats) {
        return { error: `Only ${formatSeats(event.availableSeats)} left for this event.` };
    }
    return { seats };
}

async function refreshEventAfterConflict() {
    if (!currentEvent) {
        return;
    }
    try {
        const fresh = await apiFetch(`/api/events/${currentEvent.id}`, { auth: false });
        applyEvent(fresh, { preserveFeedback: true });
    } catch {
        // Keep the original booking error on screen if the refresh also fails.
    }
}

function handleBookingSubmit(event) {
    event.preventDefault();
    if (bookingInFlight || pendingBooking || !currentEvent) {
        return;
    }

    clearAlert(dom.bookingFeedback);
    clearAlert(dom.bookingSuccess);
    clearFormErrors(dom.form);

    const validation = validateSeats(currentEvent);
    if (validation.error) {
        displayFieldErrors(dom.form, [{ field: 'seats', message: validation.error }]);
        return;
    }

    openConfirmation(validation.seats);
}

async function handleConfirmBooking() {
    if (bookingInFlight || !pendingBooking || !currentEvent) {
        return;
    }

    const { seats } = pendingBooking;
    const wasAdditional = hasConfirmedBooking;
    setConfirmSubmitting(true);

    try {
        const booking = await apiFetch('/api/bookings', {
            method: 'POST',
            body: { eventId: currentEvent.id, seats }
        });

        setConfirmSubmitting(false);
        pendingBooking = null;
        hasConfirmedBooking = true;
        resetConfirmation();

        renderAlert(dom.bookingSuccess, {
            tone: 'success',
            title: wasAdditional ? 'Additional booking confirmed' : 'Booking confirmed',
            message: `${formatSeats(booking.seats)} reserved for ${booking.event.title}. Total ${formatPrice(booking.totalPrice)}. Booking #${booking.id}.`,
            link: { href: 'bookings.html', label: 'View my bookings' }
        });

        let fresh = null;
        try {
            fresh = await apiFetch(`/api/events/${currentEvent.id}`, { auth: false });
        } catch {
            fresh = null;
        }
        const nextEvent = fresh || {
            ...currentEvent,
            availableSeats: Math.max(0, currentEvent.availableSeats - booking.seats)
        };
        applyEvent(nextEvent);
        dom.seatsInput.value = '1';
        updateTotal();
    } catch (error) {
        setConfirmSubmitting(false);
        closeConfirmation();
        if (handleAuthError(error)) {
            return;
        }
        if (error instanceof ApiError && error.fieldErrors.length > 0) {
            const unmatched = displayFieldErrors(dom.form, error.fieldErrors);
            renderAlert(dom.bookingFeedback, {
                tone: 'error',
                title: 'Booking failed',
                message: 'Please check the highlighted field and try again.',
                details: unmatched
            });
        } else {
            renderAlert(dom.bookingFeedback, {
                tone: 'error',
                title: 'Booking failed',
                message: error.message
            });
        }
        if (error instanceof ApiError && error.status === 409) {
            await refreshEventAfterConflict();
        }
    }
}

function init() {
    initHeader('events', { loginNext: currentRelative() });
    showFlash();

    dom.seatsInput.addEventListener('input', () => {
        clearFormErrors(dom.form);
        updateTotal();
    });
    dom.form.addEventListener('submit', handleBookingSubmit);
    dom.confirmBox.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && !bookingInFlight) {
            event.preventDefault();
            closeConfirmation();
        }
    });
    dom.confirmCancel.addEventListener('click', () => {
        if (!bookingInFlight) {
            closeConfirmation();
        }
    });
    dom.confirmSubmit.addEventListener('click', handleConfirmBooking);

    loadEvent();
}

init();
