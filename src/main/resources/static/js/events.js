import {
    EVENTS_PAGE_SIZE,
    apiFetch,
    currentRelative,
    el,
    formatEventDateTime,
    formatPrice,
    getEventStatus,
    getSession,
    readPageFromUrl,
    readSearchFromUrl,
    syncListUrl
} from './core.js';
import {
    buildPagination,
    clearAlert,
    initHeader,
    renderEmpty,
    renderError,
    renderLoading,
    showFlash
} from './ui.js';

const BASE_PATH = '/index.html';

const state = {
    page: readPageFromUrl(),
    search: readSearchFromUrl(),
    requestId: 0
};

const dom = {
    searchForm: document.getElementById('search-form'),
    searchInput: document.getElementById('search-input'),
    clearSearch: document.getElementById('clear-search'),
    summary: document.getElementById('results-summary'),
    feedback: document.getElementById('events-feedback'),
    region: document.getElementById('events-region'),
    pagination: document.getElementById('events-pagination'),
    resultsSection: document.querySelector('.results-section')
};

function syncUrl(mode) {
    syncListUrl(BASE_PATH, state, mode);
}

function updateClearButton() {
    dom.clearSearch.hidden = !state.search;
}

function buildEventCard(event) {
    const status = getEventStatus(event);
    const href = `event.html?id=${encodeURIComponent(String(event.id))}`;

    return el('article', { className: 'event-card' }, [
        el('div', { className: 'event-card-top' }, [
            el('p', { className: 'event-card-date', text: formatEventDateTime(event.dateTime) }),
            el('span', { className: `pill pill-${status.tone}`, text: status.label })
        ]),
        el('h3', { className: 'event-card-title' }, [
            el('a', { text: event.title, attrs: { href } })
        ]),
        el('p', { className: 'event-card-venue', text: event.venue }),
        el('p', { className: 'event-card-excerpt', text: event.description }),
        el('div', { className: 'event-card-footer' }, [
            el('div', { className: 'price-block' }, [
                el('span', { className: 'price-caption', text: 'Price per seat' }),
                el('span', { className: 'price', text: formatPrice(event.price) })
            ]),
            el('a', {
                className: 'btn btn-secondary',
                text: 'View details',
                attrs: { href, 'aria-label': `View details for ${event.title}` }
            })
        ])
    ]);
}

function renderEvents(data) {
    const total = data.totalElements;
    const hasSearch = Boolean(state.search);

    updateClearButton();
    dom.pagination.replaceChildren();

    if (total === 0) {
        dom.summary.textContent = hasSearch ? 'No events matched your search.' : 'No events are listed yet.';
        const actions = [];
        if (hasSearch) {
            actions.push({ label: 'Clear search', variant: 'primary', onClick: clearSearch });
        } else if (getSession()?.user.role === 'ADMIN') {
            actions.push({ label: 'Manage events', variant: 'primary', href: 'admin.html' });
        }
        renderEmpty(dom.region, {
            title: hasSearch ? 'No matching events' : 'No events yet',
            message: hasSearch
                ? `Nothing matched “${state.search}”. Try a different title, venue, or keyword.`
                : 'New events will appear here once they are created. Check back soon.',
            actions
        });
        return;
    }

    const start = data.page * data.size + 1;
    const end = start + data.content.length - 1;
    dom.summary.textContent = `Showing ${start}–${end} of ${total} ${total === 1 ? 'event' : 'events'}`
        + (hasSearch ? ` for “${state.search}”` : '');

    const list = el('ul', { className: 'event-grid', attrs: { role: 'list' } },
        data.content.map((event) => el('li', { className: 'event-grid-item' }, [buildEventCard(event)]))
    );
    dom.region.replaceChildren(list);

    const pagination = buildPagination({
        page: data.page,
        totalPages: data.totalPages,
        label: 'Events pagination',
        onChange: (page) => {
            state.page = page;
            syncUrl('push');
            dom.resultsSection.scrollIntoView({ block: 'start' });
            loadEvents();
        }
    });
    if (pagination) {
        dom.pagination.append(pagination);
    }
}

async function loadEvents() {
    const requestId = ++state.requestId;
    clearAlert(dom.feedback);
    dom.summary.textContent = 'Loading events...';
    dom.pagination.replaceChildren();
    renderLoading(dom.region, 'Loading events...', 'Fetching the latest events from the server.');

    const params = new URLSearchParams({
        page: String(state.page),
        size: String(EVENTS_PAGE_SIZE)
    });
    if (state.search) {
        params.set('search', state.search);
    }

    try {
        const data = await apiFetch(`/api/events?${params.toString()}`, { auth: false });
        if (requestId !== state.requestId) {
            return;
        }
        if (state.page > 0 && data.content.length === 0) {
            state.page = Math.max(0, data.totalPages - 1);
            syncUrl('replace');
            await loadEvents();
            return;
        }
        renderEvents(data);
    } catch (error) {
        if (requestId !== state.requestId) {
            return;
        }
        dom.summary.textContent = '';
        renderError(dom.region, {
            title: "Couldn't load events",
            message: error.message,
            onRetry: () => loadEvents()
        });
    }
}

function clearSearch() {
    dom.searchInput.value = '';
    state.search = '';
    state.page = 0;
    syncUrl('push');
    updateClearButton();
    loadEvents();
}

function init() {
    initHeader('events', { loginNext: currentRelative() });
    showFlash();

    dom.searchInput.value = state.search;
    updateClearButton();
    syncUrl('replace');

    dom.searchForm.addEventListener('submit', (event) => {
        event.preventDefault();
        state.search = dom.searchInput.value.trim().slice(0, 200);
        state.page = 0;
        syncUrl('push');
        updateClearButton();
        loadEvents();
    });

    dom.clearSearch.addEventListener('click', clearSearch);

    window.addEventListener('popstate', () => {
        state.search = readSearchFromUrl();
        state.page = readPageFromUrl();
        dom.searchInput.value = state.search;
        updateClearButton();
        loadEvents();
    });

    loadEvents();
}

init();
