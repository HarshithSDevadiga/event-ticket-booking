import {
    actionButton,
    clearSession,
    consumeFlash,
    el,
    getSession,
    setFlash,
    withNext
} from './core.js';

/* --------------------------------------------------------------------------
 * Alerts
 * ------------------------------------------------------------------------ */

export function renderAlert(container, { tone = 'error', title = '', message = '', details = [], link = null } = {}) {
    if (!container) {
        return null;
    }
    const safeTone = ['error', 'success', 'info'].includes(tone) ? tone : 'info';
    const alert = el('div', {
        className: `alert alert-${safeTone}`,
        attrs: { role: safeTone === 'error' ? 'alert' : 'status' }
    });

    if (title) {
        alert.append(el('p', { className: 'alert-title', text: title }));
    }
    if (message) {
        alert.append(el('p', { className: 'alert-message', text: message }));
    }
    if (Array.isArray(details) && details.length > 0) {
        const list = el('ul', { className: 'alert-list' });
        for (const detail of details) {
            if (detail) {
                list.append(el('li', { text: String(detail) }));
            }
        }
        if (list.childElementCount > 0) {
            alert.append(list);
        }
    }
    if (link && link.href && link.label) {
        alert.append(el('p', { className: 'alert-link' }, [
            el('a', { text: link.label, attrs: { href: link.href } })
        ]));
    }

    container.replaceChildren(alert);
    return alert;
}

export function clearAlert(container) {
    if (container) {
        container.replaceChildren();
    }
}

export function showFlash() {
    const slot = document.getElementById('page-flash');
    if (!slot) {
        return;
    }
    const flash = consumeFlash();
    if (!flash) {
        slot.hidden = true;
        slot.replaceChildren();
        return;
    }
    slot.hidden = false;
    renderAlert(slot, flash);
}

/* --------------------------------------------------------------------------
 * Loading, empty and error states
 * ------------------------------------------------------------------------ */

export function renderLoading(container, title = 'Loading', message = '') {
    container.replaceChildren(el('div', {
        className: 'state-panel state-panel-loading',
        attrs: { role: 'status' }
    }, [
        el('p', { className: 'state-title', text: title }),
        message ? el('p', { className: 'state-text', text: message }) : null
    ]));
}

export function renderEmpty(container, { title, message = '', actions = [] }) {
    const validActions = actions.filter(Boolean);
    container.replaceChildren(el('div', { className: 'state-panel state-panel-empty' }, [
        el('p', { className: 'state-title', text: title }),
        message ? el('p', { className: 'state-text', text: message }) : null,
        validActions.length > 0
            ? el('div', { className: 'state-actions' }, validActions.map((action, index) =>
                actionButton(action, index === 0 ? 'primary' : 'secondary')))
            : null
    ]));
}

export function renderError(container, {
    title = 'Something went wrong',
    message = '',
    retryLabel = 'Try again',
    onRetry = null
} = {}) {
    container.replaceChildren(el('div', {
        className: 'state-panel state-panel-error',
        attrs: { role: 'alert' }
    }, [
        el('p', { className: 'state-title', text: title }),
        message ? el('p', { className: 'state-text', text: message }) : null,
        typeof onRetry === 'function'
            ? el('div', { className: 'state-actions' }, [
                el('button', {
                    className: 'btn btn-primary',
                    text: retryLabel,
                    attrs: { type: 'button' },
                    on: { click: onRetry }
                })
            ])
            : null
    ]));
}

/* --------------------------------------------------------------------------
 * Pagination
 * ------------------------------------------------------------------------ */

export function buildPagination({ page, totalPages, onChange, label = 'Pagination' }) {
    if (!Number.isInteger(totalPages) || totalPages <= 1) {
        return null;
    }
    const atStart = page <= 0;
    const atEnd = page >= totalPages - 1;

    const previous = el('button', {
        className: 'btn btn-secondary btn-small',
        text: 'Previous',
        attrs: { type: 'button', disabled: atStart },
        on: {
            click: () => {
                if (page > 0) {
                    onChange(page - 1);
                }
            }
        }
    });
    const next = el('button', {
        className: 'btn btn-secondary btn-small',
        text: 'Next',
        attrs: { type: 'button', disabled: atEnd },
        on: {
            click: () => {
                if (page < totalPages - 1) {
                    onChange(page + 1);
                }
            }
        }
    });

    return el('nav', { className: 'pagination', attrs: { 'aria-label': label } }, [
        previous,
        el('span', { className: 'page-info', text: `Page ${page + 1} of ${totalPages}` }),
        next
    ]);
}

/* --------------------------------------------------------------------------
 * Shared site header
 * ------------------------------------------------------------------------ */

export function initHeader(activeNav, { loginNext = null } = {}) {
    const navList = document.getElementById('site-nav-list');
    const sessionArea = document.getElementById('session-area');
    if (!navList || !sessionArea) {
        return;
    }

    const current = getSession();
    navList.replaceChildren();

    const addNavLink = (label, href, key) => {
        const isActive = activeNav === key;
        navList.append(el('li', {}, [
            el('a', {
                text: label,
                attrs: {
                    href,
                    ...(isActive ? { 'aria-current': 'page' } : {})
                }
            })
        ]));
    };

    addNavLink('Browse events', 'index.html', 'events');
    if (current && current.user.role === 'USER') {
        addNavLink('My bookings', 'bookings.html', 'bookings');
    }
    if (current && current.user.role === 'ADMIN') {
        addNavLink('Manage events', 'admin.html', 'admin');
    }

    sessionArea.replaceChildren();
    if (current) {
        const name = current.user.name || current.user.email;
        const roleLabel = current.user.role === 'ADMIN' ? 'Admin' : 'User';
        sessionArea.append(
            el('div', { className: 'session-user' }, [
                el('span', { className: 'session-name', text: name, attrs: { title: name } }),
                el('span', { className: 'role-tag', text: roleLabel })
            ]),
            el('button', {
                className: 'btn btn-secondary btn-small',
                text: 'Log out',
                attrs: { type: 'button' },
                on: {
                    click: () => {
                        clearSession();
                        setFlash('Signed out', 'You have been signed out.');
                        location.href = 'index.html';
                    }
                }
            })
        );
    } else {
        sessionArea.append(
            el('a', {
                className: 'session-link',
                text: 'Log in',
                attrs: { href: withNext('login.html', loginNext) }
            }),
            el('a', {
                className: 'btn btn-primary btn-small',
                text: 'Register',
                attrs: { href: withNext('register.html', loginNext) }
            })
        );
    }
}
