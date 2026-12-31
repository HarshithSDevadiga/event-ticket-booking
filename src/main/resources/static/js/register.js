import {
    ApiError,
    apiFetch,
    clearFormErrors,
    displayFieldErrors,
    getNextParam,
    getSession,
    loginUrlFor,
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
    form: document.getElementById('register-form'),
    name: document.getElementById('name'),
    email: document.getElementById('email'),
    password: document.getElementById('password'),
    confirmPassword: document.getElementById('confirmPassword'),
    submit: document.getElementById('register-submit'),
    feedback: document.getElementById('register-feedback'),
    loginLink: document.getElementById('login-link')
};

let submitting = false;

function setSubmitting(value) {
    submitting = value;
    dom.submit.disabled = value;
    dom.submit.textContent = value ? 'Creating account...' : 'Create account';
}

function validate() {
    const name = dom.name.value.trim();
    const email = dom.email.value.trim();
    const password = dom.password.value;
    const confirmPassword = dom.confirmPassword.value;
    const errors = [];

    if (!name) {
        errors.push({ field: 'name', message: 'Name is required.' });
    } else if (name.length > 100) {
        errors.push({ field: 'name', message: 'Name must be at most 100 characters.' });
    }

    if (!email) {
        errors.push({ field: 'email', message: 'Email is required.' });
    } else if (email.length > 254) {
        errors.push({ field: 'email', message: 'Email must be at most 254 characters.' });
    } else if (!EMAIL_PATTERN.test(email)) {
        errors.push({ field: 'email', message: 'Enter a valid email address.' });
    }

    if (!password) {
        errors.push({ field: 'password', message: 'Password is required.' });
    } else if (password.length < 8 || password.length > 72) {
        errors.push({ field: 'password', message: 'Password must be between 8 and 72 characters.' });
    }

    if (!confirmPassword) {
        errors.push({ field: 'confirmPassword', message: 'Confirm your password.' });
    } else if (confirmPassword !== password) {
        errors.push({ field: 'confirmPassword', message: 'Passwords do not match.' });
    }

    return { name, email, password, errors };
}

async function handleSubmit(event) {
    event.preventDefault();
    if (submitting) {
        return;
    }

    clearAlert(dom.feedback);
    clearFormErrors(dom.form);
    const { name, email, password, errors } = validate();
    if (errors.length > 0) {
        displayFieldErrors(dom.form, errors);
        return;
    }

    setSubmitting(true);
    try {
        await apiFetch('/api/auth/register', {
            method: 'POST',
            body: { name, email, password },
            auth: false
        });

        try {
            const login = await apiFetch('/api/auth/login', {
                method: 'POST',
                body: { email, password },
                auth: false
            });
            setSession(login.token, login.user);
            if (!getSession()) {
                setFlash('Account created', 'Your account is ready. Please log in.', { tone: 'success' });
                location.replace(loginUrlFor(getNextParam()));
                return;
            }
            setFlash('Account created', `Welcome, ${login.user.name}. Your account is ready.`);
            location.replace(safeNext(login.user.role));
        } catch {
            setFlash('Account created', 'Your account is ready. Please log in to continue.', { tone: 'success' });
            location.replace(loginUrlFor(getNextParam()));
        }
    } catch (error) {
        if (error instanceof ApiError && error.fieldErrors.length > 0) {
            const unmatched = displayFieldErrors(dom.form, error.fieldErrors);
            renderAlert(dom.feedback, {
                tone: 'error',
                title: 'Please check the form',
                message: 'Some fields need attention.',
                details: unmatched
            });
        } else if (error instanceof ApiError && error.status === 409) {
            displayFieldErrors(dom.form, [{ field: 'email', message: 'An account with this email already exists.' }]);
            renderAlert(dom.feedback, {
                tone: 'error',
                title: 'Email already registered',
                message: error.message
            });
        } else {
            renderAlert(dom.feedback, {
                tone: 'error',
                title: 'Could not create account',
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
    dom.loginLink.href = loginUrlFor(next);
    dom.form.addEventListener('submit', handleSubmit);
}

init();
