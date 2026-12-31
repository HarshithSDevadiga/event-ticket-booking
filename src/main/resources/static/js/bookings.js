import {
    ApiError,
    BOOKINGS_PAGE_SIZE,
    apiFetch,
    currentRelative,
    el,
    formatEventDateTime,
    formatPrice,
    formatSeats,
    formatTimestamp,
    getSession,
    handleAuthError,
    loginUrlFor,
    pluralize,
    readPageFromUrl,
    registerUrlFor,
    setFlash,
    syncListUrl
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

const BASE_PATH = '/bookings.html';

const state = {
    page: readPageFromUrl(),
    requestId: 0,
    canLoad: false
};

const dom = {
    feedback: document.getElementById('bookings-feedback'),
    summary: document.getElementById('bookings-summary'),
    root: document.getElementById('bookings-root'),
    pagination: document.getElementById('bookings-pagination')
};

function showGate() {
    const session = getSession();
    dom.summary.hidden = true;
    dom.pagination.replaceChildren();
    state.canLoad = false;

    if (!session) {
        renderEmpty(dom.root, {
            title: 'Sign in to view your bookings',
            message: 'Log in with a user account to see your reservations and cancel bookings.',
            actions: [
                { label: 'Log in', href: loginUrlFor(currentRelative()), variant: 'primary' },
                { label: 'Create an account', href: registerUrlFor(currentRelative()), variant: 'secondary' }
            ]
        });
        return false;
    }

    if (session.user.role !== 'USER') {
        renderEmpty(dom.root, {
            title: 'This page is for user accounts',
            message: 'You are signed in as an administrator. Admin accounts manage events and view event bookings from the manage events page.',
            actions: [
                { label: 'Go to Manage events', href: 'admin.html', variant: 'primary' },
                { label: 'Browse events', href: 'index.html', variant: 'secondary' }
            ]
        });
        return false;
    }

    state.canLoad = true;
    return true;
}

function syncPageUrl(mode) {
    syncListUrl(BASE_PATH, { page: state.page }, mode);
}

function buildBookingItem(booking, notice = null) {
    const event = booking.event;
    const confirmed = booking.status === 'CONFIRMED';
    const eventHref = `event.html?id=${encodeURIComponent(String(event.id))}`;

    const header = el('div', { className: 'booking-item-head' }, [
        el('div', { className: 'booking-item-heading' }, [
            el('h2', { className: 'booking-item-title' }, [
                el('a', { text: event.title, attrs: { href: eventHref } })
            ]),
            el('p', {
                className: 'booking-item-meta',
                text: `${formatEventDateTime(event.dateTime)} · ${event.venue}`
            })
        ]),
        el('span', {
            className: `pill ${confirmed ? 'pill-accent' : 'pill-neutral'}`,
            text: confirmed ? 'Confirmed' : 'Cancelled'
        })
    ]);

    const facts = el('dl', { className: 'booking-item-facts' }, [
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
            el('dt', { text: 'Booking reference' }),
            el('dd', { text: `#${booking.id}` })
        ])
    ]);

    const item = el('li', {
        className: 'booking-item',
        attrs: { 'data-booking-id': booking.id }
    }, [header, facts]);

    if (confirmed) {
        const errorBox = el('div', { className: 'stack inline-confirm-error' });
        const cancelButton = el('button', {
            className: 'btn btn-danger-outline btn-small',
            text: 'Cancel booking',
            attrs: { type: 'button' }
        });
        const keepButton = el('button', {
            className: 'btn btn-secondary btn-small',
            text: 'Keep booking',
            attrs: { type: 'button' }
        });
        const confirmButton = el('button', {
            className: 'btn btn-danger btn-small',
            text: 'Confirm cancellation',
            attrs: { type: 'button' }
        });
        const confirmPanel = el('div', {
            className: 'inline-confirm inline-confirm-danger',
            attrs: { hidden: true }
        }, [
            el('div', { className: 'inline-confirm-body' }, [
                el('p', { className: 'inline-confirm-title', text: 'Cancel this booking?' }),
                el('p', {
                    className: 'inline-confirm-text',
                    text: `${formatSeats(booking.seats)} will be released. The booking stays in your history as cancelled.`
                })
            ]),
            el('div', { className: 'inline-confirm-actions' }, [confirmButton, keepButton]),
            errorBox
        ]);
        const actions = el('div', { className: 'booking-item-actions' }, [cancelButton]);

        const closeConfirm = () => {
            clearAlert(errorBox);
            confirmPanel.hidden = true;
            actions.hidden = false;
            cancelButton.focus();
        };

        cancelButton.addEventListener('click', () => {
            clearAlert(errorBox);
            actions.hidden = true;
            confirmPanel.hidden = false;
            keepButton.focus();
        });
        keepButton.addEventListener('click', closeConfirm);
        confirmPanel.addEventListener('keydown', (event) => {
            if (event.key === 'Escape') {
                event.preventDefault();
                closeConfirm();
            }
        });

        let cancelling = false;
        confirmButton.addEventListener('click', async () => {
            if (cancelling) {
                return;
            }
            cancelling = true;
            clearAlert(errorBox);
            confirmButton.disabled = true;
            keepButton.disabled = true;
            confirmButton.textContent = 'Cancelling...';

            try {
                const updated = await apiFetch(`/api/bookings/${booking.id}`, { method: 'DELETE' });
                const replacement = buildBookingItem(updated, {
                    tone: 'success',
                    title: 'Booking cancelled',
                    message: `${formatSeats(updated.seats)} released for ${updated.event.title}.`
                });
                item.replaceWith(replacement);
                const titleLink = replacement.querySelector('.booking-item-title a');
                if (titleLink) {
                    titleLink.focus({ preventScroll: true });
                }
            } catch (error) {
                cancelling = false;
                if (handleAuthError(error)) {
                    return;
                }
                if (error instanceof ApiError && (error.status === 404 || (error.status === 409 && error.code === 'CONFLICT'))) {
                    setFlash('Booking not updated', error.message, { tone: 'error' });
                    showFlash();
                    await loadBookings();
                    return;
                }
                renderAlert(errorBox, {
                    tone: 'error',
                    title: 'Could not cancel booking',
                    message: error.message
                });
                confirmButton.disabled = false;
                keepButton.disabled = false;
                confirmButton.textContent = 'Confirm cancellation';
                confirmButton.focus();
            }
        });

        item.append(confirmPanel, actions);
    }

    if (notice) {
        const noticeBox = el('div', { className: 'stack booking-item-notice' });
        renderAlert(noticeBox, notice);
        item.append(noticeBox);
    }

    return item;
}

function renderBookings(data) {
    dom.pagination.replaceChildren();
    dom.summary.hidden = true;
    dom.summary.textContent = '';

    if (data.totalElements === 0) {
        renderEmpty(dom.root, {
            title: 'No bookings yet',
            message: 'When you book seats for an event, your reservations will appear here.',
            actions: [{ label: 'Browse events', href: 'index.html', variant: 'primary' }]
        });
        return;
    }

    const start = data.page * data.size + 1;
    const end = start + data.content.length - 1;
    dom.summary.hidden = false;
    dom.summary.textContent = `Showing ${start}–${end} of ${pluralize(data.totalElements, 'booking')}`;

    dom.root.replaceChildren(el('ul', { className: 'booking-list', attrs: { role: 'list' } },
        data.content.map((booking) => buildBookingItem(booking))
    ));

    const pagination = buildPagination({
        page: data.page,
        totalPages: data.totalPages,
        label: 'Bookings pagination',
        onChange: (page) => {
            state.page = page;
            syncPageUrl('push');
            dom.root.scrollIntoView({ block: 'start' });
            loadBookings();
        }
    });
    if (pagination) {
        dom.pagination.append(pagination);
    }
}

async function loadBookings() {
    if (!state.canLoad) {
        return;
    }
    const request = ++state.requestId;
    clearAlert(dom.feedback);
    dom.summary.hidden = true;
    dom.summary.textContent = '';
    dom.pagination.replaceChildren();
    renderLoading(dom.root, 'Loading bookings...', 'Fetching your reservations.');

    const params = new URLSearchParams({
        page: String(state.page),
        size: String(BOOKINGS_PAGE_SIZE)
    });

    try {
        const data = await apiFetch(`/api/bookings?${params.toString()}`);
        if (request !== state.requestId) {
            return;
        }
        if (state.page > 0 && data.content.length === 0) {
            state.page = Math.max(0, data.totalPages - 1);
            syncPageUrl('replace');
            await loadBookings();
            return;
        }
        renderBookings(data);
    } catch (error) {
        if (request !== state.requestId) {
            return;
        }
        if (handleAuthError(error)) {
            return;
        }
        renderError(dom.root, {
            title: "Couldn't load your bookings",
            message: error.message,
            onRetry: () => loadBookings()
        });
    }
}

function init() {
    initHeader('bookings', { loginNext: currentRelative() });
    showFlash();

    const allowed = showGate();
    if (!allowed) {
        return;
    }

    syncPageUrl('replace');
    window.addEventListener('popstate', () => {
        state.page = readPageFromUrl();
        loadBookings();
    });
    loadBookings();
}

init();
