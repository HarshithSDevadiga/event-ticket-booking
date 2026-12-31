# Event Ticket Booking

A single-service event ticket booking web application built with Spring Boot and PostgreSQL.

## Stack

- Java 21 (LTS)
- Spring Boot 4.2.1 (Maven, via Maven Wrapper)
- Spring Web MVC, Spring Data JPA, Spring Security, Validation
- Spring Security OAuth2 Resource Server (Nimbus JOSE + JWT, HS256) for stateless JWT authentication
- BCrypt password hashing
- PostgreSQL
- springdoc-openapi 3.3.1 (Swagger UI)
- Plain HTML, CSS and JavaScript frontend served from `src/main/resources/static` (no build step)

## Prerequisites

- JDK 21
- PostgreSQL 18 (or a compatible PostgreSQL server) running locally or reachable over the network

## Configuration

The application reads its settings from environment variables. Secrets are never hard-coded:

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `DB_URL` | No | `jdbc:postgresql://localhost:5432/event_ticket_booking` | JDBC connection URL |
| `DB_USERNAME` | No | `event_app` | Database user |
| `DB_PASSWORD` | Yes | none | Database password |
| `JWT_SECRET` | Yes | none | HMAC secret for signing access tokens; at least 32 bytes |
| `JWT_EXPIRATION_MS` | No | `86400000` | Access token lifetime in milliseconds (24 hours) |
| `JWT_ISSUER` | No | `event-ticket-booking` | Expected `iss` claim in issued and accepted tokens |
| `ADMIN_NAME` | No | none | Initial admin account name |
| `ADMIN_EMAIL` | No | none | Initial admin account email |
| `ADMIN_PASSWORD` | No | none | Initial admin account password |
| `PORT` | No | `8080` | HTTP port |

`.env.example` lists every variable as a reference. Export real values into the environment before running.

### Initial admin account

Public registration always creates a `USER`. The first `ADMIN` comes only from the three `ADMIN_*` variables:

- All three set: if no admin exists yet, the values are validated and an `ADMIN` is created; later startups skip creation.
- All three unset or blank: bootstrap is skipped, with a warning if no admin exists.
- Only some set, invalid values, or an email already registered as a non-admin: startup fails with a clear error.

## Local database setup

Create a dedicated database and user once (run as a PostgreSQL superuser):

```sql
CREATE USER event_app WITH PASSWORD 'replace-with-your-password';
CREATE DATABASE event_ticket_booking OWNER event_app;
```

Then set the environment variables in PowerShell:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/event_ticket_booking"
$env:DB_USERNAME = "event_app"
$env:DB_PASSWORD = "replace-with-your-password"
$env:JWT_SECRET = "replace-with-a-long-random-secret-value-at-least-32-bytes"
$env:JWT_EXPIRATION_MS = "86400000"
$env:JWT_ISSUER = "event-ticket-booking"
$env:ADMIN_NAME = "Event Admin"
$env:ADMIN_EMAIL = "admin@example.com"
$env:ADMIN_PASSWORD = "replace-with-a-strong-password"
```

Use a long random value for `JWT_SECRET` and different values from the placeholders above in real environments.

## Run

```powershell
.\mvnw.cmd spring-boot:run
```

- Web app: <http://localhost:8080/>
- API base URL: <http://localhost:8080>
- Database health check: <http://localhost:8080/api/health>
- Swagger UI: <http://localhost:8080/swagger-ui/index.html>
- OpenAPI JSON: <http://localhost:8080/v3/api-docs>

## Test

```powershell
.\mvnw.cmd test
```

The suite needs PostgreSQL running and the same `DB_*`, `JWT_*` and `ADMIN_*` environment variables as the application.

- **Unit tests (JUnit, Mockito, AssertJ)**: service business rules, including seat availability, past-event bookings, ownership checks, seat restoration on cancel, optimistic-lock failures, DTO mapping, JWT claims, validation rules for event/booking/auth requests, and admin bootstrap.
- **MVC slice tests (`@WebMvcTest` with the real security configuration)**: request validation, status codes, error response shape, sorted `fieldErrors`, pagination parameters, and `USER`/`ADMIN`/anonymous access rules for every endpoint. The global error handler is also tested on its own with standalone MockMvc.
- **Full-stack integration tests (`@SpringBootTest` against real PostgreSQL)**: registration and login, `/api/auth/me`, event CRUD, the complete booking and cancellation lifecycle, per-user and per-event booking lists, the role access matrix, invalid and expired tokens, static pages with their CSP meta tags, and OpenAPI/Swagger endpoints.
- **Overbooking and concurrency tests**: ten threads race to book two seats each from a ten-seat event, and four threads race to cancel the same booking. The tests assert against the database that confirmed bookings never exceed capacity, the remaining-seat count stays consistent, and a booking's seats are restored only once. Only business conflicts or optimistic-lock failures are accepted as rejections.

Tests create uniquely named rows and remove them afterwards, leaving the seeded admin account untouched. Run a single test class with `.\mvnw.cmd test "-Dtest=BookingConcurrencyIntegrationTest"`.

## API

### Authentication and roles

The API is stateless. Send the access token on protected requests:

```http
Authorization: Bearer <token>
```

| Access | Endpoints |
| --- | --- |
| Public | `GET /api/health`, `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/events`, `GET /api/events/{id}`, Swagger UI and OpenAPI docs |
| Public (static frontend) | `GET /`, `/index.html`, `/event.html`, `/login.html`, `/register.html`, `/bookings.html`, `/admin.html`, `/css/**`, `/js/**`, `/favicon.svg`, `/favicon.ico` |
| `USER` or `ADMIN` | `GET /api/auth/me` |
| `USER` only | `POST /api/bookings`, `GET /api/bookings`, `DELETE /api/bookings/{id}` |
| `ADMIN` only | `POST /api/events`, `PUT /api/events/{id}`, `DELETE /api/events/{id}`, `GET /api/events/{id}/bookings`, and any other non-`GET` path under `/api/events/**` |

Each account has exactly one role: an `ADMIN` cannot use `/api/bookings/**`, and a `USER` cannot use admin event endpoints. Any other endpoint requires a valid token. Missing, malformed, expired or tampered tokens receive `401`; a valid token without the required role receives `403`. Both use the standard error JSON shape.

### Endpoints

| Method | Path | Access | Description |
| --- | --- | --- | --- |
| `GET` | `/api/health` | Public | API and database connectivity check |
| `POST` | `/api/auth/register` | Public | Register a new `USER` account (`201`) |
| `POST` | `/api/auth/login` | Public | Log in and receive a JWT access token |
| `GET` | `/api/auth/me` | `USER`, `ADMIN` | Currently authenticated user |
| `POST` | `/api/events` | `ADMIN` | Create an event (`201`, `Location` header) |
| `GET` | `/api/events?page=0&size=10&search=` | Public | Paginated event list, optionally filtered by title, venue or description |
| `GET` | `/api/events/{id}` | Public | Event details |
| `PUT` | `/api/events/{id}` | `ADMIN` | Update an event |
| `DELETE` | `/api/events/{id}` | `ADMIN` | Delete an event (`204`); rejected with `409` if the event has bookings |
| `GET` | `/api/events/{id}/bookings?page=0&size=10` | `ADMIN` | Paginated bookings for one event, newest first |
| `POST` | `/api/bookings` | `USER` | Book seats for an event (`201`) |
| `GET` | `/api/bookings?page=0&size=10` | `USER` | Current user's bookings, newest first |
| `DELETE` | `/api/bookings/{id}` | `USER` | Cancel one of the current user's bookings (`200`, status `CANCELLED`) |

### Registration and login

Register request:

```json
{
  "name": "Ananya Rao",
  "email": "ananya@example.com",
  "password": "a-strong-password"
}
```

Registration returns `201` without the password or token:

```json
{
  "id": 2,
  "name": "Ananya Rao",
  "email": "ananya@example.com",
  "role": "USER"
}
```

- `name`: required, at most 100 characters
- `email`: required, valid email, at most 254 characters; stored trimmed and lowercase
- `password`: required, 8 to 72 characters; stored only as a BCrypt hash
- Any `role` sent to registration is ignored; accounts are always `USER`
- Registering an existing email (case-insensitive) returns `409`

Login request:

```json
{
  "email": "ananya@example.com",
  "password": "a-strong-password"
}
```

Login response:

```json
{
  "token": "<jwt>",
  "tokenType": "Bearer",
  "expiresIn": 86400,
  "user": {
    "id": 2,
    "name": "Ananya Rao",
    "email": "ananya@example.com",
    "role": "USER"
  }
}
```

Tokens are signed with HS256 and contain `iss`, `sub` (email), `uid`, `name`, `role`, `iat` and `exp`. Wrong email or password returns `401` with the same message for both cases. In Swagger UI, use **Authorize** and paste the raw token.

### Events

Event request body:

```json
{
  "title": "Java Summit 2027",
  "description": "Two-day conference about modern Java and Spring.",
  "venue": "Bengaluru International Centre",
  "dateTime": "2027-03-15T09:30:00",
  "totalSeats": 100,
  "price": 1499.00
}
```

`availableSeats` starts at `totalSeats`. Updates keep already-booked seats intact; reducing `totalSeats` below the number of booked seats is rejected.

Validation rules for events:

- `title`: required, at most 200 characters
- `description`: required, at most 4000 characters
- `venue`: required, at most 255 characters
- `dateTime`: required, ISO local date-time (`YYYY-MM-DDTHH:mm:ss`)
- `totalSeats`: required, at least 1
- `price`: required, not negative, at most 10 integer digits and 2 decimal places
- list parameters: `page >= 0`, `1 <= size <= 100`, `search` at most 200 characters
- path `id`: positive number

An event can only be deleted when it has no booking records, including cancelled ones. Otherwise the request returns `409` so booking history is not silently removed.

### Bookings

Booking request (`USER` only):

```json
{
  "eventId": 3,
  "seats": 2
}
```

Booking response (`201` on create, `200` on cancel):

```json
{
  "id": 1,
  "event": {
    "id": 3,
    "title": "Java Summit 2027",
    "venue": "Bengaluru International Centre",
    "dateTime": "2027-03-15T09:30:00",
    "price": 1499.00
  },
  "user": {
    "id": 2,
    "name": "Ananya Rao",
    "email": "ananya@example.com"
  },
  "seats": 2,
  "totalPrice": 2998.00,
  "status": "CONFIRMED",
  "createdAt": "2026-12-31T11:05:36.069761Z"
}
```

Rules:

- `eventId`: required, positive number of an existing event
- `seats`: required integer, at least `1`
- Events whose `dateTime` is now or in the past cannot be booked (`409`)
- Requesting more seats than `availableSeats` returns `409` with the number of seats remaining
- Creating a booking decrements `availableSeats` and inserts a `CONFIRMED` booking in one transaction; `Event` uses `@Version`, so a concurrent booking or event update that changes the same event returns `409` `CONCURRENCY_CONFLICT` instead of overbooking. Failed requests roll back completely; the client can retry after a conflict.
- `DELETE /api/bookings/{id}` cancels only a booking owned by the current user. A missing booking or another user's booking returns `404`. Cancelling sets `status` to `CANCELLED` and restores the seats in the same transaction; cancelling it again returns `409`. The write lock on the booking ensures parallel cancels restore seats only once.
- `GET /api/bookings` returns only the current user's bookings. `GET /api/events/{id}/bookings` is the `ADMIN` view of all bookings for an event (including the booker's id, name and email). Both lists are paginated newest first, include `CONFIRMED` and `CANCELLED` bookings, and accept `page >= 0` and `1 <= size <= 100`.
- `totalPrice` is the event's current `price` multiplied by `seats`.
- Booking endpoints require `USER`; the per-event admin list requires `ADMIN`.

### Errors

All errors use one JSON shape, including authentication and authorization failures from the security layer:

```json
{
  "timestamp": "2026-12-31T10:45:13.338Z",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "Validation failed",
  "path": "/api/events",
  "fieldErrors": [
    { "field": "title", "message": "Title is required" }
  ]
}
```

- `400` `VALIDATION_ERROR`: request body or parameter validation failed (`fieldErrors` lists each problem; request-body errors use the DTO field names such as `title` or `seats`, including on endpoints that also validate a path or query parameter)
- `400` `INVALID_REQUEST`: malformed JSON, missing body, or wrong parameter type
- `401` `UNAUTHORIZED`: invalid login credentials, or missing, invalid or expired access token
- `403` `FORBIDDEN`: authenticated user does not have the required role
- `404` `NOT_FOUND`: resource or route not found (missing event or booking; another user's booking is treated as not found)
- `405` `METHOD_NOT_ALLOWED`: HTTP method not supported by the endpoint
- `409` `CONFLICT`: request breaks a business rule (duplicate email, reducing seats below booked seats, booking a started event, not enough seats, cancelling an already cancelled booking, or deleting an event that has bookings)
- `409` `CONCURRENCY_CONFLICT`: concurrent update detected by `@Version` (for example simultaneous bookings, cancels or an admin event edit)
- `415` `UNSUPPORTED_MEDIA_TYPE`: request body is not JSON
- `500` `INTERNAL_ERROR`: unexpected server error (details are logged, not returned)

`fieldErrors` is always present and is an empty array for non-validation errors. `401` responses from protected endpoints include a `WWW-Authenticate` header.

## Web frontend

The browser app is a multi-page static site served by the same Spring Boot service. It uses plain HTML, one stylesheet and ES modules with no framework, bundler or inline scripts or styles; the pages call the same `/api/**` endpoints documented above.

| Page | Purpose |
| --- | --- |
| `/` or `/index.html` | Public event catalogue with search and pagination (6 events per page) |
| `/event.html?id={id}` | Event details; booking form for signed-in `USER` accounts |
| `/login.html`, `/register.html` | Sign in and create a `USER` account |
| `/bookings.html` | The signed-in user's bookings with inline cancel confirmation (5 per page) |
| `/admin.html` | `ADMIN` dashboard: create, edit and delete events, and view bookings per event (6 events and 5 bookings per page) |

Behaviour:

- The session (JWT and user summary) is kept in `localStorage` under `eventTickets.session.v1`. Logging out clears it. An expired or rejected token clears the session and sends the user to the login page.
- After login or registration the app returns only to a safe in-app page (`next` parameter); external or unknown targets fall back to the role's home page. `next` is preserved between the login and register links.
- Role gates: `admin.html` explains that it is for administrators when opened by a `USER`, and `bookings.html` explains that it is for user accounts when opened by an `ADMIN`. Events can be browsed by anyone.
- Admin accounts cannot book seats: the event page explains that a user account is required and offers to sign in as a user. Past events show the booking as closed; sold-out events show the sold-out state.
- A user can book the same event more than once. When the signed-in user already has a confirmed booking for the event, the primary button reads `Book additional`; each booking is stored and managed separately on `bookings.html`.
- Forms validate input in the browser using the same rules as the API and also display server-side validation messages next to the fields. Other API errors appear as an alert on the page.
- If a booking or cancellation fails with a conflict (for example seats were taken or the booking was already cancelled elsewhere), the page reloads the latest event or booking list and keeps the error visible, so the user can retry.
- Prices are displayed in Indian rupees (`en-IN`, `₹`). Event date-times are shown as the local date-time entered by the admin; booking timestamps are shown in the browser's local time zone.
- Booking seats, cancelling a booking and deleting an event use an inline confirmation step instead of browser dialogs. The booking confirmation repeats the event, seat count and total before `POST /api/bookings` is sent (with a separate note when it will be an additional booking). `Escape` or the secondary button closes the step and returns focus to the trigger.
- All dynamic text is inserted with DOM APIs and `textContent`; user or event content is never parsed as HTML.

Every page carries a strict Content Security Policy (`default-src 'self'; script-src 'self'; style-src 'self'; ...`) and is served with the same security headers as the rest of the application.

## Project layout

```text
src/main/java/com/example/eventticket
  config/       Security, JWT, admin bootstrap, OpenAPI and application properties
  controller/   REST controllers
  dto/          Request, response and error records
  entity/       JPA entities (Event, User, Role, Booking, BookingStatus)
  exception/    Custom exceptions and global error handler
  repository/   Spring Data repositories
  security/     JSON 401 and 403 handlers for Spring Security
  service/      Business logic (events, bookings, auth, JWT, health)
src/main/resources
  application.properties
  static/       Frontend pages, CSS, ES module scripts and favicon
src/test/java/com/example/eventticket
  config/       JWT property and admin bootstrap unit tests
  controller/   MockMvc tests for controllers, validation and role rules
  exception/    Global error handler tests
  integration/  Real-PostgreSQL API and concurrency tests
  service/      Mockito unit tests for services
  support/      Shared JWT test configuration
```

## Build progress

- [x] Stage 1: Project setup and database connection
- [x] Stage 2: Event CRUD
- [x] Stage 3: Validation and error handling
- [x] Stage 4: Users, JWT and roles
- [x] Stage 5: Booking and cancelling
- [x] Stage 6: Frontend pages
- [x] Stage 7: Tests (JUnit, Mockito, MockMvc), including overbooking
- [ ] Stage 8: Dockerfile and deployment to Render with a Neon database
