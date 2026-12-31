import {
    ApiError,
    apiFetch,
    clearFormErrors,
    displayFieldErrors,
    getNextParam,
    getSession,
    registerUrlFor,
    safeNext,
    setFlash,
    setSession
} from './core.js';
import {
    clearAlert,
    initHeader,
    renderAlert,
    showFlash
} from './ui.js';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+$/;

const dom = {
    form: document.getElementById('login-form'),
    email: document.getElementById('email'),
    password: document.getElementById('password'),
    submit: document.getElementById('login-submit'),
    feedback: document.getElementById('login-feedback'),
    registerLink: document.getElementById('register-link')
};

let submitting = false;

function setSubmitting(value) {
    submitting = value;
    dom.submit.disabled = value;
    dom.submit.textContent = value ? 'Logging in...' : 'Log in';
}

function validate() {
    const email = dom.email.value.trim();
    const password = dom.password.value;
    const errors = [];

    if (!email) {
        errors.push({ field: 'email', message: 'Email is required.' });
    } else if (email.length > 254) {
        errors.push({ field: 'email', message: 'Email must be at most 254 characters.' });
    } else if (!EMAIL_PATTERN.test(email)) {
        errors.push({ field: 'email', message: 'Enter a valid email address.' });
    }

    if (!password) {
        errors.push({ field: 'password', message: 'Password is required.' });
    } else if (password.length > 72) {
        errors.push({ field: 'password', message: 'Password must be at most 72 characters.' });
    }

    return { email, password, errors };
}

async function handleSubmit(event) {
    event.preventDefault();
    if (submitting) {
        return;
    }

    clearAlert(dom.feedback);
    clearFormErrors(dom.form);
    const { email, password, errors } = validate();
    if (errors.length > 0) {
        displayFieldErrors(dom.form, errors);
        return;
    }

    setSubmitting(true);
    try {
        const data = await apiFetch('/api/auth/login', {
            method: 'POST',
            body: { email, password },
            auth: false
        });
        setSession(data.token, data.user);
        if (!getSession()) {
            renderAlert(dom.feedback, {
                tone: 'error',
                title: 'Could not log in',
                message: 'The server returned an invalid session. Please try again.'
            });
            return;
        }
        setFlash('Signed in', `Welcome back, ${data.user.name}.`);
        location.replace(safeNext(data.user.role));
    } catch (error) {
        if (error instanceof ApiError && error.fieldErrors.length > 0) {
            const unmatched = displayFieldErrors(dom.form, error.fieldErrors);
            renderAlert(dom.feedback, {
                tone: 'error',
                title: 'Please check the form',
                message: 'Some fields need attention.',
                details: unmatched
            });
        } else {
            renderAlert(dom.feedback, {
                tone: 'error',
                title: 'Could not log in',
                message: error.message
            });
        }
    } finally {
        setSubmitting(false);
    }
}

function init() {
    const existing = getSession();
    if (existing) {
        location.replace(safeNext(existing.user.role));
        return;
    }

    const next = getNextParam();
    initHeader('auth', { loginNext: next });
    showFlash();
    dom.registerLink.href = registerUrlFor(next);
    dom.form.addEventListener('submit', handleSubmit);
}

init();
