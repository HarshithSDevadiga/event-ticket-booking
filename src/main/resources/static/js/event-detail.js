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

let currentEvent = null;
let requestId = 0;
let submitting = false;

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
    submit: document.getElementById('booking-submit')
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

function setSubmitting(value) {
    submitting = value;
    dom.submit.disabled = value;
    dom.submit.textContent = value ? 'Booking...' : 'Book seats';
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
        const event = await apiFetch(`/api/events/${eventId}`, { auth: false });
        if (request !== requestId) {
            return;
        }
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

async function handleBookingSubmit(event) {
    event.preventDefault();
    if (submitting || !currentEvent) {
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

    setSubmitting(true);
    try {
        const booking = await apiFetch('/api/bookings', {
            method: 'POST',
            body: { eventId: currentEvent.id, seats: validation.seats }
        });

        renderAlert(dom.bookingSuccess, {
            tone: 'success',
            title: 'Booking confirmed',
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
    } finally {
        setSubmitting(false);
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

    loadEvent();
}

init();
