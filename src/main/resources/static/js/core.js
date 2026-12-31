export const EVENTS_PAGE_SIZE = 6;
export const BOOKINGS_PAGE_SIZE = 5;

const SESSION_KEY = 'eventTickets.session.v1';
const FLASH_KEY = 'eventTickets.flash.v1';
const SAFE_PAGES = new Set(['/index.html', '/event.html', '/bookings.html', '/admin.html']);

export class ApiError extends Error {
    constructor(message, status, code, fieldErrors = []) {
        super(message);
        this.name = 'ApiError';
        this.status = status;
        this.code = code;
        this.fieldErrors = Array.isArray(fieldErrors) ? fieldErrors : [];
    }
}

/* --------------------------------------------------------------------------
 * Session and authentication state
 * ------------------------------------------------------------------------ */

function decodeJwtPayload(token) {
    if (typeof token !== 'string') {
        return null;
    }
    const parts = token.split('.');
    if (parts.length !== 3) {
        return null;
    }
    try {
        const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
        const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
        const binary = atob(padded);
        const bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
        const payload = JSON.parse(new TextDecoder().decode(bytes));
        return payload && typeof payload === 'object' ? payload : null;
    } catch {
        return null;
    }
}

function isExpired(claims) {
    return !claims || typeof claims.exp !== 'number' || claims.exp * 1000 <= Date.now();
}

function loadSession() {
    try {
        const raw = localStorage.getItem(SESSION_KEY);
        if (!raw) {
            return null;
        }
        const stored = JSON.parse(raw);
        if (!stored || typeof stored.token !== 'string') {
            localStorage.removeItem(SESSION_KEY);
            return null;
        }
        const claims = decodeJwtPayload(stored.token);
        if (isExpired(claims)) {
            localStorage.removeItem(SESSION_KEY);
            return null;
        }
        const fallback = stored.user && typeof stored.user === 'object' ? stored.user : {};
        const user = {
            id: claims.uid ?? fallback.id ?? null,
            name: typeof claims.name === 'string' && claims.name
                ? claims.name
                : (typeof fallback.name === 'string' ? fallback.name : ''),
            email: typeof claims.sub === 'string' && claims.sub
                ? claims.sub
                : (typeof fallback.email === 'string' ? fallback.email : ''),
            role: typeof claims.role === 'string' && claims.role
                ? claims.role
                : (typeof fallback.role === 'string' ? fallback.role : '')
        };
        if (!user.email || !user.role) {
            localStorage.removeItem(SESSION_KEY);
            return null;
        }
        return { token: stored.token, user };
    } catch {
        try {
            localStorage.removeItem(SESSION_KEY);
        } catch {
            // Storage can be unavailable in locked-down browsers.
        }
        return null;
    }
}

let session = loadSession();

export function getSession() {
    if (!session) {
        return null;
    }
    if (isExpired(decodeJwtPayload(session.token))) {
        clearSession();
        return null;
    }
    return session;
}

export function setSession(token, user) {
    const record = {
        token,
        user: {
            id: user?.id ?? null,
            name: user?.name ?? '',
            email: user?.email ?? '',
            role: user?.role ?? ''
        }
    };
    try {
        localStorage.setItem(SESSION_KEY, JSON.stringify(record));
    } catch {
        // The in-memory session below still keeps the current tab signed in.
    }
    const claims = decodeJwtPayload(token);
    if (claims && !isExpired(claims)) {
        session = {
            token,
            user: {
                id: claims.uid ?? record.user.id,
                name: typeof claims.name === 'string' && claims.name ? claims.name : record.user.name,
                email: typeof claims.sub === 'string' && claims.sub ? claims.sub : record.user.email,
                role: typeof claims.role === 'string' && claims.role ? claims.role : record.user.role
            }
        };
    } else {
        session = null;
    }
}

export function clearSession() {
    session = null;
    try {
        localStorage.removeItem(SESSION_KEY);
    } catch {
        // Ignore storage errors; the in-memory session is already cleared.
    }
}

export function getRoleHome(role) {
    return role === 'ADMIN' ? 'admin.html' : 'index.html';
}

export function currentRelative() {
    return `${location.pathname}${location.search}`;
}

export function getNextParam() {
    const raw = new URLSearchParams(location.search).get('next');
    if (!raw) {
        return null;
    }
    try {
        const url = new URL(raw, location.origin);
        if (url.origin !== location.origin || !SAFE_PAGES.has(url.pathname)) {
            return null;
        }
        return `${url.pathname}${url.search}${url.hash}`;
    } catch {
        return null;
    }
}

export function safeNext(role, fallback = null) {
    const next = getNextParam();
    if (!next) {
        return fallback ?? getRoleHome(role);
    }
    const path = next.split(/[?#]/)[0];
    if (path === '/admin.html' && role !== 'ADMIN') {
        return getRoleHome(role);
    }
    if (path === '/bookings.html' && role !== 'USER') {
        return getRoleHome(role);
    }
    return next;
}

export function withNext(href, next) {
    if (!next) {
        return href;
    }
    const separator = href.includes('?') ? '&' : '?';
    return `${href}${separator}next=${encodeURIComponent(next)}`;
}

export function loginUrlFor(next) {
    return withNext('login.html', next);
}

export function registerUrlFor(next) {
    return withNext('register.html', next);
}

/* --------------------------------------------------------------------------
 * Flash messages and API client
 * ------------------------------------------------------------------------ */

export function setFlash(title, message, options = {}) {
    const flash = {
        title: typeof title === 'string' ? title : '',
        message: typeof message === 'string' ? message : '',
        tone: ['success', 'error', 'info'].includes(options.tone) ? options.tone : 'success',
        link: options.link && options.link.href && options.link.label ? options.link : null
    };
    try {
        sessionStorage.setItem(FLASH_KEY, JSON.stringify(flash));
    } catch {
        // Flash messages are a convenience; ignore storage failures.
    }
}

export function consumeFlash() {
    try {
        const raw = sessionStorage.getItem(FLASH_KEY);
        sessionStorage.removeItem(FLASH_KEY);
        if (!raw) {
            return null;
        }
        const flash = JSON.parse(raw);
        if (!flash || typeof flash !== 'object' || (!flash.title && !flash.message)) {
            return null;
        }
        return flash;
    } catch {
        return null;
    }
}

export function redirectToLogin(message) {
    clearSession();
    setFlash('Session expired', message || 'Please log in again.', { tone: 'error' });
    location.replace(loginUrlFor(currentRelative()));
}

export function handleAuthError(error) {
    if (error instanceof ApiError && error.status === 401) {
        redirectToLogin('Your session has expired. Please log in again.');
        return true;
    }
    return false;
}

export async function apiFetch(path, options = {}) {
    const { method = 'GET', body, auth = true } = options;
    const headers = { Accept: 'application/json' };

    if (auth) {
        const current = getSession();
        if (current) {
            headers.Authorization = `Bearer ${current.token}`;
        }
    }

    const request = { method, headers };
    if (body !== undefined) {
        headers['Content-Type'] = 'application/json';
        request.body = JSON.stringify(body);
    }

    let response;
    try {
        response = await fetch(path, request);
    } catch {
        throw new ApiError('Unable to reach the server. Check your connection and try again.', 0, 'NETWORK_ERROR');
    }

    let text;
    try {
        text = await response.text();
    } catch {
        throw new ApiError('The server response was interrupted. Please try again.', 0, 'NETWORK_ERROR');
    }

    let data = null;
    if (text) {
        try {
            data = JSON.parse(text);
        } catch {
            data = null;
        }
    }

    if (!response.ok) {
        if (response.status === 401 && auth) {
            clearSession();
        }
        const message = data && typeof data.message === 'string' && data.message
            ? data.message
            : `Request failed with status ${response.status}.`;
        const code = data && typeof data.code === 'string' ? data.code : 'REQUEST_FAILED';
        const fieldErrors = data && Array.isArray(data.fieldErrors)
            ? data.fieldErrors.filter((item) => item && typeof item.field === 'string' && typeof item.message === 'string')
            : [];
        throw new ApiError(message, response.status, code, fieldErrors);
    }

    return data;
}

/* --------------------------------------------------------------------------
 * Formatting helpers
 * ------------------------------------------------------------------------ */

const priceFormatter = new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
});

const eventDateTimeFormatter = new Intl.DateTimeFormat('en-IN', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit'
});

const timestampFormatter = new Intl.DateTimeFormat('en-IN', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit'
});

export function formatPrice(value) {
    const amount = Number(value);
    return priceFormatter.format(Number.isFinite(amount) ? amount : 0);
}

export function formatEventDateTime(value) {
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? String(value ?? '') : eventDateTimeFormatter.format(date);
}

export function formatTimestamp(value) {
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? String(value ?? '') : timestampFormatter.format(date);
}

export function toDateTimeLocalValue(value) {
    return typeof value === 'string' ? value.slice(0, 16) : '';
}

export function pluralize(count, singular, plural = `${singular}s`) {
    return `${count} ${Number(count) === 1 ? singular : plural}`;
}

export function formatSeats(count) {
    return pluralize(count, 'seat');
}

export function isEventPast(event) {
    const time = new Date(event.dateTime).getTime();
    return Number.isFinite(time) && time <= Date.now();
}

export function getEventStatus(event) {
    if (isEventPast(event)) {
        return { kind: 'past', label: 'Past event', tone: 'neutral' };
    }
    if (event.availableSeats <= 0) {
        return { kind: 'sold-out', label: 'Sold out', tone: 'neutral' };
    }
    return { kind: 'available', label: `${formatSeats(event.availableSeats)} left`, tone: 'accent' };
}

export function parsePositiveId(value) {
    if (typeof value !== 'string' || !/^[1-9]\d{0,15}$/.test(value)) {
        return null;
    }
    const number = Number(value);
    return Number.isSafeInteger(number) ? number : null;
}

/* --------------------------------------------------------------------------
 * URL state helpers
 * ------------------------------------------------------------------------ */

export function readPageFromUrl() {
    const raw = new URLSearchParams(location.search).get('page');
    if (!raw || !/^\d{1,6}$/.test(raw)) {
        return 0;
    }
    return Number(raw);
}

export function readSearchFromUrl() {
    return (new URLSearchParams(location.search).get('search') || '').trim().slice(0, 200);
}

export function syncListUrl(basePath, { search = '', page = 0 }, mode = 'replace') {
    const params = new URLSearchParams();
    if (search) {
        params.set('search', search);
    }
    if (page > 0) {
        params.set('page', String(page));
    }
    const query = params.toString();
    const url = `${basePath}${query ? `?${query}` : ''}`;
    if (mode === 'push') {
        history.pushState({}, '', url);
    } else {
        history.replaceState({}, '', url);
    }
}

/* --------------------------------------------------------------------------
 * Safe DOM helpers. Dynamic text is only ever inserted with textContent or
 * text nodes, never with innerHTML.
 * ------------------------------------------------------------------------ */

export function el(tag, props = {}, children = []) {
    const node = document.createElement(tag);
    for (const [key, value] of Object.entries(props)) {
        if (value === null || value === undefined || value === false) {
            continue;
        }
        if (key === 'className') {
            node.className = value;
        } else if (key === 'text') {
            node.textContent = String(value);
        } else if (key === 'attrs') {
            for (const [name, attrValue] of Object.entries(value)) {
                if (attrValue === null || attrValue === undefined || attrValue === false) {
                    continue;
                }
                node.setAttribute(name, attrValue === true ? '' : String(attrValue));
            }
        } else if (key === 'on' && value && typeof value === 'object') {
            for (const [eventName, handler] of Object.entries(value)) {
                if (typeof handler === 'function') {
                    node.addEventListener(eventName, handler);
                }
            }
        }
    }
    const list = Array.isArray(children) ? children : [children];
    for (const child of list) {
        if (child === null || child === undefined || child === false) {
            continue;
        }
        node.append(child instanceof Node ? child : document.createTextNode(String(child)));
    }
    return node;
}

export function actionButton(action, defaultVariant = 'secondary') {
    const variant = action.variant || defaultVariant;
    const className = `btn btn-${variant}${action.small ? ' btn-small' : ''}`;
    if (action.href) {
        return el('a', {
            className,
            text: action.label,
            attrs: { href: action.href }
        });
    }
    return el('button', {
        className,
        text: action.label,
        attrs: { type: 'button' },
        on: { click: action.onClick }
    });
}

/* --------------------------------------------------------------------------
 * Form error helpers
 * ------------------------------------------------------------------------ */

function findFieldNodes(form, name) {
    let input = null;
    if (form && form.elements && typeof name === 'string' && name) {
        const candidate = form.elements.namedItem(name);
        if (candidate instanceof HTMLElement) {
            input = candidate;
        }
    }
    let errorNode = null;
    if (form) {
        for (const node of form.querySelectorAll('[data-error-for]')) {
            if (node.getAttribute('data-error-for') === name) {
                errorNode = node;
                break;
            }
        }
    }
    return { input, errorNode };
}

export function clearFormErrors(form) {
    if (!form) {
        return;
    }
    for (const node of form.querySelectorAll('[data-error-for]')) {
        node.textContent = '';
        node.hidden = true;
    }
    for (const node of form.querySelectorAll('[aria-invalid="true"]')) {
        node.removeAttribute('aria-invalid');
    }
}

export function displayFieldErrors(form, errors, options = {}) {
    const { focus = true } = options;
    clearFormErrors(form);
    const unmatched = [];
    let firstInput = null;

    for (const error of Array.isArray(errors) ? errors : []) {
        if (!error) {
            continue;
        }
        const field = typeof error.field === 'string' ? error.field : '';
        const message = typeof error.message === 'string' && error.message ? error.message : 'Invalid value';
        const { input, errorNode } = findFieldNodes(form, field);

        if (errorNode) {
            errorNode.textContent = errorNode.textContent
                ? `${errorNode.textContent} ${message}`
                : message;
            errorNode.hidden = false;
        }
        if (input) {
            input.setAttribute('aria-invalid', 'true');
            if (!firstInput) {
                firstInput = input;
            }
        } else if (!errorNode) {
            unmatched.push(field ? `${field}: ${message}` : message);
        }
    }

    if (firstInput && focus) {
        firstInput.focus();
    }
    return unmatched;
}
