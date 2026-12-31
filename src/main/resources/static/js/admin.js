import {
    ApiError,
    BOOKINGS_PAGE_SIZE,
    EVENTS_PAGE_SIZE,
    apiFetch,
    clearFormErrors,
    currentRelative,
    displayFieldErrors,
    el,
    formatEventDateTime,
    formatPrice,
    formatSeats,
    formatTimestamp,
    getEventStatus,
    getSession,
    handleAuthError,
    loginUrlFor,
    pluralize,
    readPageFromUrl,
    readSearchFromUrl,
    registerUrlFor,
    syncListUrl,
    toDateTimeLocalValue
} from './core.js';
import {
    buildPagination,
    clearAlert,
    initHeader,
    renderAlert,
    renderEmpty,
    renderError,
    renderLoading,
    showFlash
} from './ui.js';

const BASE_PATH = '/admin.html';

const state = {
    page: readPageFromUrl(),
    search: readSearchFromUrl(),
    eventsRequestId: 0,
    events: null,
    formMode: 'create',
    editingId: null,
    editingBookedSeats: 0,
    submitting: false,
    pendingDeleteId: null,
    deletingId: null,
    notices: new Map(),
    bookings: {
        eventId: null,
        page: 0,
        requestId: 0
    }
};

const dom = {
    gate: document.getElementById('admin-gate'),
    app: document.getElementById('admin-app'),
    adminFeedback: document.getElementById('admin-feedback'),
    newEventBtn: document.getElementById('new-event-btn'),

    formPanel: document.getElementById('event-form-panel'),
    formEyebrow: document.getElementById('event-form-eyebrow'),
    formTitle: document.getElementById('event-form-title'),
    formSubtitle: document.getElementById('event-form-subtitle'),
    closeFormBtn: document.getElementById('close-form-btn'),
    cancelFormBtn: document.getElementById('cancel-form-btn'),
    formFeedback: document.getElementById('event-form-feedback'),
    form: document.getElementById('event-form'),
    titleInput: document.getElementById('event-title'),
    venueInput: document.getElementById('event-venue'),
    dateInput: document.getElementById('event-date'),
    seatsInput: document.getElementById('event-seats'),
    priceInput: document.getElementById('event-price'),
    descriptionInput: document.getElementById('event-description'),
    seatsHint: document.getElementById('totalSeats-hint'),
    submitBtn: document.getElementById('event-submit-btn'),

    bookingsPanel: document.getElementById('event-bookings-panel'),
    bookingsSubtitle: document.getElementById('event-bookings-subtitle'),
    bookingsSummary: document.getElementById('event-bookings-summary'),
    bookingsRoot: document.getElementById('event-bookings-root'),
    bookingsPagination: document.getElementById('event-bookings-pagination'),
    closeBookingsBtn: document.getElementById('close-bookings-btn'),

    searchForm: document.getElementById('admin-search-form'),
    searchInput: document.getElementById('admin-search-input'),
    clearSearchBtn: document.getElementById('admin-clear-search'),
    summary: document.getElementById('admin-summary'),
    eventsRoot: document.getElementById('admin-events-root'),
    eventsPagination: document.getElementById('admin-events-pagination')
};

/* --------------------------------------------------------------------------
 * Access gate and URL state
 * ------------------------------------------------------------------------ */

function initGate() {
    const session = getSession();
    if (!session) {
        dom.app.hidden = true;
        dom.gate.hidden = false;
        renderEmpty(dom.gate, {
            title: 'Sign in as an administrator',
            message: 'The event management page is available to admin accounts.',
            actions: [
                { label: 'Log in', href: loginUrlFor(currentRelative()), variant: 'primary' },
                { label: 'Create an account', href: registerUrlFor(currentRelative()), variant: 'secondary' }
            ]
        });
        return false;
    }
    if (session.user.role !== 'ADMIN') {
        dom.app.hidden = true;
        dom.gate.hidden = false;
        renderEmpty(dom.gate, {
            title: 'This page is for administrators',
            message: 'Your account does not have access to event management. You can browse events and manage your own bookings instead.',
            actions: [
                { label: 'Go to My bookings', href: 'bookings.html', variant: 'primary' },
                { label: 'Browse events', href: 'index.html', variant: 'secondary' }
            ]
        });
        return false;
    }
    dom.gate.hidden = true;
    dom.gate.replaceChildren();
    dom.app.hidden = false;
    return true;
}

function syncEventsUrl(mode) {
    syncListUrl(BASE_PATH, state, mode);
}

function normalizeSearch(value) {
    return String(value ?? '').trim().slice(0, 200);
}

function focusEventAction(eventId, action) {
    if (eventId === null || eventId === undefined) {
        return;
    }
    const card = dom.eventsRoot.querySelector(`[data-event-id="${eventId}"]`);
    const target = card ? card.querySelector(`[data-action="${action}"]`) : null;
    if (target instanceof HTMLElement && !target.disabled) {
        target.focus({ preventScroll: true });
    }
}

/* --------------------------------------------------------------------------
 * Event list
 * ------------------------------------------------------------------------ */

function buildAdminEventItem(event) {
    const status = getEventStatus(event);
    const bookedSeats = Math.max(0, event.totalSeats - event.availableSeats);
    const publicHref = `event.html?id=${encodeURIComponent(String(event.id))}`;
    const pendingDelete = state.pendingDeleteId === event.id;
    const deleting = state.deletingId === event.id;

    const heading = el('div', { className: 'admin-event-heading' }, [
        el('div', { className: 'admin-event-title-row' }, [
            el('h3', { className: 'admin-event-title' }, [
                el('a', { text: event.title, attrs: { href: publicHref } })
            ]),
            el('span', { className: `pill pill-${status.tone}`, text: status.label })
        ]),
        el('p', {
            className: 'admin-event-meta',
            text: `${formatEventDateTime(event.dateTime)} · ${event.venue}`
        })
    ]);

    const bookingsButton = el('button', {
        className: 'btn btn-secondary btn-small',
        text: 'View bookings',
        attrs: { type: 'button', 'data-action': 'bookings' },
        on: {
            click: () => {
                if (state.submitting) {
                    return;
                }
                state.notices.delete(event.id);
                clearAlert(dom.adminFeedback);
                openEventBookings(event, 0);
            }
        }
    });
    const editButton = el('button', {
        className: 'btn btn-secondary btn-small',
        text: 'Edit',
        attrs: { type: 'button', 'data-action': 'edit' },
        on: {
            click: () => {
                if (!state.submitting) {
                    openEditForm(event);
                }
            }
        }
    });
    const deleteButton = el('button', {
        className: 'btn btn-danger-outline btn-small',
        text: 'Delete',
        attrs: { type: 'button', 'data-action': 'delete' },
        on: {
            click: () => {
                if (state.submitting || state.deletingId !== null) {
                    return;
                }
                state.pendingDeleteId = event.id;
                state.notices.delete(event.id);
                clearAlert(dom.adminFeedback);
                if (state.events) {
                    renderAdminEvents(state.events);
                    focusEventAction(event.id, 'keep');
                }
            }
        }
    });
    const actions = el('div', { className: 'admin-event-actions' }, [
        bookingsButton,
        editButton,
        deleteButton
    ]);

    const facts = el('dl', { className: 'fact-row' }, [
        el('div', {}, [
            el('dt', { text: 'Price per seat' }),
            el('dd', { text: formatPrice(event.price) })
        ]),
        el('div', {}, [
            el('dt', { text: 'Seats available' }),
            el('dd', { text: `${event.availableSeats} of ${event.totalSeats}` })
        ]),
        el('div', {}, [
            el('dt', { text: 'Seats booked' }),
            el('dd', { text: formatSeats(bookedSeats) })
        ]),
        el('div', {}, [
            el('dt', { text: 'Event ID' }),
            el('dd', { text: `#${event.id}` })
        ])
    ]);

    const item = el('li', {
        className: 'admin-event-card',
        attrs: { 'data-event-id': event.id }
    }, [
        el('div', { className: 'admin-event-top' }, [heading, actions]),
        facts
    ]);

    if (pendingDelete) {
        const confirmButton = el('button', {
            className: 'btn btn-danger btn-small',
            text: deleting ? 'Deleting...' : 'Confirm delete',
            attrs: { type: 'button', 'data-action': 'confirm-delete', disabled: deleting },
            on: { click: () => deleteEvent(event) }
        });
        const keepButton = el('button', {
            className: 'btn btn-secondary btn-small',
            text: 'Keep event',
            attrs: { type: 'button', 'data-action': 'keep', disabled: deleting },
            on: {
                click: () => {
                    if (deleting) {
                        return;
                    }
                    state.pendingDeleteId = null;
                    if (state.events) {
                        renderAdminEvents(state.events);
                        focusEventAction(event.id, 'delete');
                    }
                }
            }
        });
        const panel = el('div', {
            className: 'inline-confirm inline-confirm-danger',
            attrs: { 'data-confirm-panel': event.id }
        }, [
            el('div', { className: 'inline-confirm-body' }, [
                el('p', { className: 'inline-confirm-title', text: 'Delete this event?' }),
                el('p', {
                    className: 'inline-confirm-text',
                    text: `“${event.title}” will be permanently removed. Events with bookings, including cancelled ones, cannot be deleted.`
                })
            ]),
            el('div', { className: 'inline-confirm-actions' }, [confirmButton, keepButton])
        ]);
        panel.addEventListener('keydown', (keyboardEvent) => {
            if (keyboardEvent.key === 'Escape' && !deleting) {
                keyboardEvent.preventDefault();
                state.pendingDeleteId = null;
                if (state.events) {
                    renderAdminEvents(state.events);
                    focusEventAction(event.id, 'delete');
                }
            }
        });
        item.append(panel);
    }

    const notice = state.notices.get(event.id);
    if (notice) {
        const noticeBox = el('div', { className: 'stack admin-event-notice' });
        renderAlert(noticeBox, notice);
        item.append(noticeBox);
    }

    return item;
}

function renderAdminEvents(data) {
    state.events = data;
    dom.eventsPagination.replaceChildren();
    dom.clearSearchBtn.hidden = !state.search;

    if (data.totalElements === 0) {
        dom.summary.textContent = state.search
            ? 'No events matched your search.'
            : 'No events have been created yet.';
        const actions = state.search
            ? [{ label: 'Clear search', variant: 'primary', onClick: clearAdminSearch }]
            : [{ label: 'Create event', variant: 'primary', onClick: openCreateForm }];
        renderEmpty(dom.eventsRoot, {
            title: state.search ? 'No matching events' : 'No events yet',
            message: state.search
                ? `Nothing matched “${state.search}”. Try a different title, venue, or keyword.`
                : 'Create the first event to start accepting bookings.',
            actions
        });
        return;
    }

    const start = data.page * data.size + 1;
    const end = start + data.content.length - 1;
    dom.summary.textContent = `Showing ${start}–${end} of ${data.totalElements} `
        + `${data.totalElements === 1 ? 'event' : 'events'}`
        + (state.search ? ` for “${state.search}”` : '');

    const list = el('ul', { className: 'admin-event-list', attrs: { role: 'list' } },
        data.content.map((event) => buildAdminEventItem(event))
    );
    dom.eventsRoot.replaceChildren(list);

    const pagination = buildPagination({
        page: data.page,
        totalPages: data.totalPages,
        label: 'Events pagination',
        onChange: (page) => {
            clearAlert(dom.adminFeedback);
            state.page = page;
            syncEventsUrl('push');
            dom.eventsRoot.scrollIntoView({ block: 'start' });
            loadEvents();
        }
    });
    if (pagination) {
        dom.eventsPagination.append(pagination);
    }
}

async function loadEvents() {
    const request = ++state.eventsRequestId;
    state.pendingDeleteId = null;
    state.notices.clear();
    dom.summary.textContent = 'Loading events...';
    dom.eventsPagination.replaceChildren();
    renderLoading(dom.eventsRoot, 'Loading events...', 'Fetching events from the server.');

    const params = new URLSearchParams({
        page: String(state.page),
        size: String(EVENTS_PAGE_SIZE)
    });
    if (state.search) {
        params.set('search', state.search);
    }

    try {
        const data = await apiFetch(`/api/events?${params.toString()}`, { auth: false });
        if (request !== state.eventsRequestId) {
            return;
        }
        if (state.page > 0 && data.content.length === 0) {
            state.page = Math.max(0, data.totalPages - 1);
            syncEventsUrl('replace');
            await loadEvents();
            return;
        }
        renderAdminEvents(data);
    } catch (error) {
        if (request !== state.eventsRequestId) {
            return;
        }
        state.events = null;
        dom.summary.textContent = '';
        renderError(dom.eventsRoot, {
            title: "Couldn't load events",
            message: error.message,
            onRetry: () => loadEvents()
        });
    }
}

function clearAdminSearch() {
    dom.searchInput.value = '';
    state.search = '';
    state.page = 0;
    dom.clearSearchBtn.hidden = true;
    syncEventsUrl('push');
    clearAlert(dom.adminFeedback);
    loadEvents();
}

/* --------------------------------------------------------------------------
 * Delete event
 * ------------------------------------------------------------------------ */

async function deleteEvent(event) {
    if (state.deletingId !== null || state.submitting) {
        return;
    }
    state.deletingId = event.id;
    state.pendingDeleteId = event.id;
    if (state.events) {
        renderAdminEvents(state.events);
    }

    try {
        await apiFetch(`/api/events/${event.id}`, { method: 'DELETE' });
        state.deletingId = null;
        state.pendingDeleteId = null;
        state.notices.delete(event.id);
        if (state.bookings.eventId === event.id) {
            closeBookingsPanel({ restoreFocus: false });
        }
        if (state.formMode === 'edit' && state.editingId === event.id) {
            closeForm({ restoreFocus: false });
        }
        renderAlert(dom.adminFeedback, {
            tone: 'success',
            title: 'Event deleted',
            message: `“${event.title}” has been removed.`
        });
        dom.adminFeedback.scrollIntoView({ block: 'nearest' });
        await loadEvents();
    } catch (error) {
        state.deletingId = null;
        state.pendingDeleteId = null;
        if (handleAuthError(error)) {
            return;
        }
        if (error instanceof ApiError && error.status === 404) {
            state.notices.delete(event.id);
            renderAlert(dom.adminFeedback, {
                tone: 'error',
                title: 'Event was not deleted',
                message: error.message
            });
            await loadEvents();
            return;
        }
        state.notices.set(event.id, {
            tone: 'error',
            title: 'Could not delete event',
            message: error.message
        });
        if (state.events) {
            renderAdminEvents(state.events);
            focusEventAction(event.id, 'delete');
        } else {
            renderAlert(dom.adminFeedback, {
                tone: 'error',
                title: 'Could not delete event',
                message: error.message
            });
        }
    }
}

/* --------------------------------------------------------------------------
 * Create and edit event form
 * ------------------------------------------------------------------------ */

function closeForm({ restoreFocus = true } = {}) {
    dom.formPanel.hidden = true;
    clearAlert(dom.formFeedback);
    clearFormErrors(dom.form);
    dom.form.reset();
    state.formMode = 'create';
    state.editingId = null;
    state.editingBookedSeats = 0;
    state.submitting = false;
    dom.submitBtn.disabled = false;
    dom.cancelFormBtn.disabled = false;
    dom.closeFormBtn.disabled = false;
    dom.newEventBtn.disabled = false;
    dom.submitBtn.textContent = 'Create event';
    if (restoreFocus) {
        dom.newEventBtn.focus({ preventScroll: true });
    }
}

function openCreateForm() {
    if (state.submitting || state.deletingId !== null) {
        return;
    }
    closeBookingsPanel({ restoreFocus: false });
    state.formMode = 'create';
    state.editingId = null;
    state.editingBookedSeats = 0;
    clearAlert(dom.adminFeedback);
    clearAlert(dom.formFeedback);
    clearFormErrors(dom.form);
    dom.form.reset();
    dom.formEyebrow.textContent = 'New event';
    dom.formTitle.textContent = 'Create event';
    dom.formSubtitle.textContent = 'Add a new event to the public listing.';
    dom.seatsHint.textContent = 'Total capacity, at least 1.';
    dom.submitBtn.textContent = 'Create event';
    dom.formPanel.hidden = false;
    dom.formPanel.scrollIntoView({ block: 'start' });
    dom.titleInput.focus({ preventScroll: true });
}

function openEditForm(event) {
    if (state.submitting || state.deletingId !== null) {
        return;
    }
    closeBookingsPanel({ restoreFocus: false });
    state.formMode = 'edit';
    state.editingId = event.id;
    state.editingBookedSeats = Math.max(0, event.totalSeats - event.availableSeats);
    clearAlert(dom.adminFeedback);
    clearAlert(dom.formFeedback);
    clearFormErrors(dom.form);

    dom.titleInput.value = event.title;
    dom.venueInput.value = event.venue;
    dom.dateInput.value = toDateTimeLocalValue(event.dateTime);
    dom.seatsInput.value = String(event.totalSeats);
    dom.priceInput.value = Number(event.price).toFixed(2);
    dom.descriptionInput.value = event.description;

    dom.formEyebrow.textContent = `Edit event #${event.id}`;
    dom.formTitle.textContent = 'Edit event';
    dom.formSubtitle.textContent = `Editing “${event.title}”.`;
    dom.seatsHint.textContent = state.editingBookedSeats > 0
        ? `${formatSeats(state.editingBookedSeats)} already booked; total seats must be at least ${state.editingBookedSeats}.`
        : 'Total capacity, at least 1.';
    dom.submitBtn.textContent = 'Save changes';
    dom.formPanel.hidden = false;
    dom.formPanel.scrollIntoView({ block: 'start' });
    dom.titleInput.focus({ preventScroll: true });
}

function setFormSubmitting(value) {
    state.submitting = value;
    dom.submitBtn.disabled = value;
    dom.cancelFormBtn.disabled = value;
    dom.closeFormBtn.disabled = value;
    dom.newEventBtn.disabled = value;
    if (value) {
        dom.submitBtn.textContent = state.formMode === 'edit' ? 'Saving...' : 'Creating...';
    } else {
        dom.submitBtn.textContent = state.formMode === 'edit' ? 'Save changes' : 'Create event';
    }
}

function validateEventForm() {
    const title = dom.titleInput.value.trim();
    const venue = dom.venueInput.value.trim();
    const description = dom.descriptionInput.value.trim();
    const dateValue = dom.dateInput.value;
    const seatsRaw = dom.seatsInput.value.trim();
    const priceRaw = dom.priceInput.value.trim();
    const errors = [];

    if (!title) {
        errors.push({ field: 'title', message: 'Title is required.' });
    } else if (title.length > 200) {
        errors.push({ field: 'title', message: 'Title must be at most 200 characters.' });
    }

    if (!venue) {
        errors.push({ field: 'venue', message: 'Venue is required.' });
    } else if (venue.length > 255) {
        errors.push({ field: 'venue', message: 'Venue must be at most 255 characters.' });
    }

    if (!description) {
        errors.push({ field: 'description', message: 'Description is required.' });
    } else if (description.length > 4000) {
        errors.push({ field: 'description', message: 'Description must be at most 4000 characters.' });
    }

    if (!dateValue) {
        errors.push({ field: 'dateTime', message: 'Date and time is required.' });
    } else if (Number.isNaN(new Date(dateValue).getTime())) {
        errors.push({ field: 'dateTime', message: 'Enter a valid date and time.' });
    }

    let totalSeats = null;
    if (!seatsRaw) {
        errors.push({ field: 'totalSeats', message: 'Total seats is required.' });
    } else if (!/^-?\d+$/.test(seatsRaw)) {
        errors.push({ field: 'totalSeats', message: 'Total seats must be a whole number.' });
    } else {
        totalSeats = Number(seatsRaw);
        if (!Number.isSafeInteger(totalSeats) || totalSeats > 2147483647) {
            errors.push({ field: 'totalSeats', message: 'Total seats is too large.' });
        } else if (totalSeats < 1) {
            errors.push({ field: 'totalSeats', message: 'Total seats must be at least 1.' });
        } else if (state.formMode === 'edit' && totalSeats < state.editingBookedSeats) {
            errors.push({
                field: 'totalSeats',
                message: `Total seats cannot be less than the ${state.editingBookedSeats} seats already booked.`
            });
        }
    }

    let price = null;
    if (!priceRaw) {
        errors.push({ field: 'price', message: 'Price is required.' });
    } else if (priceRaw.startsWith('-')) {
        errors.push({ field: 'price', message: 'Price must not be negative.' });
    } else if (!/^(?:(?:\d+)(?:\.\d{1,2})?|\.\d{1,2})$/.test(priceRaw)) {
        errors.push({ field: 'price', message: 'Price must be a number with at most 2 decimal places.' });
    } else {
        const whole = priceRaw.split('.')[0];
        const digits = whole.replace(/^0+(?=\d)/, '');
        price = Number(priceRaw);
        if (digits.length > 10 || !Number.isFinite(price) || price > 9999999999.99) {
            errors.push({ field: 'price', message: 'Price must have at most 10 integer digits.' });
        }
    }

    const dateTime = dateValue ? (dateValue.length === 16 ? `${dateValue}:00` : dateValue) : null;
    return {
        errors,
        payload: { title, description, venue, dateTime, totalSeats, price }
    };
}

async function handleEventSubmit(event) {
    event.preventDefault();
    if (state.submitting) {
        return;
    }

    clearAlert(dom.formFeedback);
    clearFormErrors(dom.form);
    const { errors, payload } = validateEventForm();
    if (errors.length > 0) {
        displayFieldErrors(dom.form, errors);
        return;
    }

    const mode = state.formMode;
    const editingId = state.editingId;
    setFormSubmitting(true);
    let saved;
    try {
        saved = mode === 'edit'
            ? await apiFetch(`/api/events/${editingId}`, { method: 'PUT', body: payload })
            : await apiFetch('/api/events', { method: 'POST', body: payload });
    } catch (error) {
        if (handleAuthError(error)) {
            setFormSubmitting(false);
            return;
        }
        setFormSubmitting(false);
        if (error instanceof ApiError && error.fieldErrors.length > 0) {
            const unmatched = displayFieldErrors(dom.form, error.fieldErrors);
            renderAlert(dom.formFeedback, {
                tone: 'error',
                title: 'Please check the form',
                message: 'Some fields need attention.',
                details: unmatched
            });
        } else {
            renderAlert(dom.formFeedback, {
                tone: 'error',
                title: mode === 'edit' ? 'Could not update event' : 'Could not create event',
                message: error.message
            });
        }
        return;
    }

    setFormSubmitting(false);
    closeForm({ restoreFocus: false });
    renderAlert(dom.adminFeedback, {
        tone: 'success',
        title: mode === 'edit' ? 'Event updated' : 'Event created',
        message: `“${saved.title}” has been ${mode === 'edit' ? 'updated' : 'created'}.`
    });
    dom.adminFeedback.scrollIntoView({ block: 'nearest' });
    await loadEvents();
}

/* --------------------------------------------------------------------------
 * Per-event bookings panel
 * ------------------------------------------------------------------------ */

function buildAdminBookingRow(booking) {
    const confirmed = booking.status === 'CONFIRMED';
    return el('li', { className: 'admin-booking-row' }, [
        el('div', { className: 'admin-booking-main' }, [
            el('p', { className: 'admin-booking-name', text: booking.user.name }),
            el('p', { className: 'admin-booking-email', text: booking.user.email })
        ]),
        el('dl', { className: 'admin-booking-facts' }, [
            el('div', {}, [
                el('dt', { text: 'Seats' }),
                el('dd', { text: formatSeats(booking.seats) })
            ]),
            el('div', {}, [
                el('dt', { text: 'Total' }),
                el('dd', { text: formatPrice(booking.totalPrice) })
            ]),
            el('div', {}, [
                el('dt', { text: 'Booked on' }),
                el('dd', { text: formatTimestamp(booking.createdAt) })
            ]),
            el('div', {}, [
                el('dt', { text: 'Booking' }),
                el('dd', { text: `#${booking.id}` })
            ])
        ]),
        el('span', {
            className: `pill ${confirmed ? 'pill-accent' : 'pill-neutral'} admin-booking-status`,
            text: confirmed ? 'Confirmed' : 'Cancelled'
        })
    ]);
}

function renderEventBookings(event, data) {
    dom.bookingsSummary.hidden = true;
    dom.bookingsSummary.textContent = '';
    dom.bookingsPagination.replaceChildren();

    if (data.totalElements === 0) {
        renderEmpty(dom.bookingsRoot, {
            title: 'No bookings yet',
            message: `No one has booked seats for “${event.title}” yet.`
        });
        return;
    }

    const start = data.page * data.size + 1;
    const end = start + data.content.length - 1;
    dom.bookingsSummary.hidden = false;
    dom.bookingsSummary.textContent = `Showing ${start}–${end} of ${pluralize(data.totalElements, 'booking')}, newest first.`;

    const list = el('ul', { className: 'admin-bookings-list', attrs: { role: 'list' } },
        data.content.map((booking) => buildAdminBookingRow(booking))
    );
    dom.bookingsRoot.replaceChildren(list);

    const pagination = buildPagination({
        page: data.page,
        totalPages: data.totalPages,
        label: 'Event bookings pagination',
        onChange: (page) => {
            loadEventBookings(event, page);
            dom.bookingsPanel.scrollIntoView({ block: 'start' });
        }
    });
    if (pagination) {
        dom.bookingsPagination.append(pagination);
    }
}

async function loadEventBookings(event, page) {
    const request = ++state.bookings.requestId;
    state.bookings.eventId = event.id;
    state.bookings.page = page;
    dom.bookingsPanel.hidden = false;
    dom.bookingsSubtitle.textContent = `${event.title} · Event #${event.id}`;
    dom.bookingsSummary.hidden = true;
    dom.bookingsSummary.textContent = '';
    dom.bookingsPagination.replaceChildren();
    renderLoading(dom.bookingsRoot, 'Loading bookings...', 'Fetching bookings for this event.');

    const params = new URLSearchParams({
        page: String(page),
        size: String(BOOKINGS_PAGE_SIZE)
    });

    try {
        const data = await apiFetch(`/api/events/${event.id}/bookings?${params.toString()}`);
        if (request !== state.bookings.requestId) {
            return;
        }
        if (page > 0 && data.content.length === 0) {
            await loadEventBookings(event, Math.max(0, data.totalPages - 1));
            return;
        }
        renderEventBookings(event, data);
    } catch (error) {
        if (request !== state.bookings.requestId) {
            return;
        }
        if (handleAuthError(error)) {
            return;
        }
        dom.bookingsSummary.hidden = true;
        dom.bookingsSummary.textContent = '';
        if (error instanceof ApiError && error.status === 404) {
            renderEmpty(dom.bookingsRoot, {
                title: 'Event not found',
                message: 'This event may have been deleted. Reload the events list to see the latest state.',
                actions: [{
                    label: 'Reload events',
                    variant: 'primary',
                    onClick: () => {
                        loadEvents();
                    }
                }]
            });
        } else {
            renderError(dom.bookingsRoot, {
                title: "Couldn't load bookings",
                message: error.message,
                onRetry: () => loadEventBookings(event, page)
            });
        }
    }
}

function openEventBookings(event, page = 0) {
    if (state.submitting || state.deletingId !== null) {
        return;
    }
    loadEventBookings(event, page);
    dom.bookingsPanel.scrollIntoView({ block: 'start' });
    dom.closeBookingsBtn.focus({ preventScroll: true });
}

function closeBookingsPanel({ restoreFocus = true } = {}) {
    const previousEventId = state.bookings.eventId;
    state.bookings.requestId += 1;
    state.bookings.eventId = null;
    state.bookings.page = 0;
    dom.bookingsPanel.hidden = true;
    dom.bookingsRoot.replaceChildren();
    dom.bookingsPagination.replaceChildren();
    dom.bookingsSummary.hidden = true;
    dom.bookingsSummary.textContent = '';
    dom.bookingsSubtitle.textContent = '';
    if (restoreFocus && previousEventId !== null) {
        focusEventAction(previousEventId, 'bookings');
    }
}

/* --------------------------------------------------------------------------
 * Page initialisation
 * ------------------------------------------------------------------------ */

function init() {
    initHeader('admin', { loginNext: currentRelative() });
    showFlash();

    if (!initGate()) {
        return;
    }

    dom.searchInput.value = state.search;
    dom.clearSearchBtn.hidden = !state.search;
    syncEventsUrl('replace');

    dom.newEventBtn.addEventListener('click', openCreateForm);
    dom.closeFormBtn.addEventListener('click', () => {
        if (!state.submitting) {
            closeForm();
        }
    });
    dom.cancelFormBtn.addEventListener('click', () => {
        if (!state.submitting) {
            closeForm();
        }
    });
    dom.form.addEventListener('submit', handleEventSubmit);

    dom.closeBookingsBtn.addEventListener('click', () => closeBookingsPanel());
    dom.bookingsPanel.addEventListener('keydown', (event) => {
        if (event.key === 'Escape') {
            event.preventDefault();
            closeBookingsPanel();
        }
    });

    dom.searchForm.addEventListener('submit', (event) => {
        event.preventDefault();
        state.search = normalizeSearch(dom.searchInput.value);
        dom.searchInput.value = state.search;
        state.page = 0;
        syncEventsUrl('push');
        dom.clearSearchBtn.hidden = !state.search;
        clearAlert(dom.adminFeedback);
        loadEvents();
    });
    dom.clearSearchBtn.addEventListener('click', clearAdminSearch);

    window.addEventListener('popstate', () => {
        state.search = readSearchFromUrl();
        state.page = readPageFromUrl();
        dom.searchInput.value = state.search;
        dom.clearSearchBtn.hidden = !state.search;
        clearAlert(dom.adminFeedback);
        loadEvents();
    });

    loadEvents();
}

init();
