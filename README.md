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
- Plain HTML, CSS and JavaScript frontend (added in Stage 6)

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

- API base URL: <http://localhost:8080>
- Database health check: <http://localhost:8080/api/health>
- Swagger UI: <http://localhost:8080/swagger-ui/index.html>
- OpenAPI JSON: <http://localhost:8080/v3/api-docs>

## Test

```powershell
.\mvnw.cmd test
```

The context-load test needs the same database, JWT and admin environment variables as the application.

## API

### Authentication and roles

The API is stateless. Send the access token on protected requests:

```http
Authorization: Bearer <token>
```

| Access | Endpoints |
| --- | --- |
| Public | `GET /api/health`, `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/events`, `GET /api/events/{id}`, Swagger UI and OpenAPI docs |
| `USER` or `ADMIN` | `GET /api/auth/me` |
| `ADMIN` only | `POST /api/events`, `PUT /api/events/{id}`, `DELETE /api/events/{id}`, and any other non-`GET` path under `/api/events/**` |

Any other endpoint requires a valid token. Missing, malformed, expired or tampered tokens receive `401`; a valid token without the required role receives `403`. Both use the standard error JSON shape.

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
| `DELETE` | `/api/events/{id}` | `ADMIN` | Delete an event (`204`) |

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

- `400` `VALIDATION_ERROR`: request body or parameter validation failed (`fieldErrors` lists each problem)
- `400` `INVALID_REQUEST`: malformed JSON, missing body, or wrong parameter type
- `401` `UNAUTHORIZED`: invalid login credentials, or missing, invalid or expired access token
- `403` `FORBIDDEN`: authenticated user does not have the required role
- `404` `NOT_FOUND`: resource or route not found
- `405` `METHOD_NOT_ALLOWED`: HTTP method not supported by the endpoint
- `409` `CONFLICT`: request breaks a business rule (for example, duplicate email or reducing seats below booked seats)
- `409` `CONCURRENCY_CONFLICT`: concurrent update detected by `@Version`
- `415` `UNSUPPORTED_MEDIA_TYPE`: request body is not JSON
- `500` `INTERNAL_ERROR`: unexpected server error (details are logged, not returned)

`fieldErrors` is always present and is an empty array for non-validation errors. `401` responses from protected endpoints include a `WWW-Authenticate` header.

## Project layout

```text
src/main/java/com/example/eventticket
  config/       Security, JWT, admin bootstrap, OpenAPI and application properties
  controller/   REST controllers
  dto/          Request, response and error records
  entity/       JPA entities (Event, User, Role)
  exception/    Custom exceptions and global error handler
  repository/   Spring Data repositories
  security/     JSON 401 and 403 handlers for Spring Security
  service/      Business logic (events, auth, JWT, health)
src/main/resources
  application.properties
```

## Build progress

- [x] Stage 1: Project setup and database connection
- [x] Stage 2: Event CRUD
- [x] Stage 3: Validation and error handling
- [x] Stage 4: Users, JWT and roles
- [ ] Stage 5: Booking and cancelling
- [ ] Stage 6: Frontend pages
- [ ] Stage 7: Tests (JUnit, Mockito, MockMvc), including overbooking
- [ ] Stage 8: Dockerfile and deployment to Render with a Neon database
