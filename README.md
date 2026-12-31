# Event Ticket Booking

A single-service event ticket booking web application built with Spring Boot and PostgreSQL.

## Stack

- Java 21 (LTS)
- Spring Boot 4.2.1 (Maven, via Maven Wrapper)
- Spring Web MVC, Spring Data JPA, Spring Security, Validation
- PostgreSQL
- springdoc-openapi 3.3.1 (Swagger UI)
- Plain HTML, CSS and JavaScript frontend (added in Stage 6)

## Prerequisites

- JDK 21
- PostgreSQL 18 (or a compatible PostgreSQL server) running locally or reachable over the network

## Configuration

The application reads its settings from environment variables:

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `DB_URL` | No | `jdbc:postgresql://localhost:5432/event_ticket_booking` | JDBC connection URL |
| `DB_USERNAME` | No | `event_app` | Database user |
| `DB_PASSWORD` | Yes | none | Database password (never commit it) |
| `PORT` | No | `8080` | HTTP port |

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
```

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

The context-load test needs the same database environment variables as the application.

## API

All endpoints are open until Stage 4, when JWT authentication and role checks are added.

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/health` | API and database connectivity check |
| `POST` | `/api/events` | Create an event (`201`, `Location` header) |
| `GET` | `/api/events?page=0&size=10&search=` | Paginated event list, optionally filtered by title, venue or description |
| `GET` | `/api/events/{id}` | Event details |
| `PUT` | `/api/events/{id}` | Update an event |
| `DELETE` | `/api/events/{id}` | Delete an event (`204`) |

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

All application errors use one JSON shape:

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
- `404` `NOT_FOUND`: event or route not found
- `405` `METHOD_NOT_ALLOWED`: HTTP method not supported by the endpoint
- `409` `CONFLICT`: request breaks a business rule (for example, reducing seats below booked seats)
- `409` `CONCURRENCY_CONFLICT`: concurrent update detected by `@Version`
- `415` `UNSUPPORTED_MEDIA_TYPE`: request body is not JSON
- `500` `INTERNAL_ERROR`: unexpected server error (details are logged, not returned)

`fieldErrors` is always present and is an empty array for non-validation errors.

## Project layout

```text
src/main/java/com/example/eventticket
  config/       Spring configuration (security, OpenAPI)
  controller/   REST controllers
  dto/          Request, response and error records
  entity/       JPA entities
  exception/    Custom exceptions and global error handler
  repository/   Spring Data repositories
  service/      Business logic
src/main/resources
  application.properties
```

## Build progress

- [x] Stage 1: Project setup and database connection
- [x] Stage 2: Event CRUD
- [x] Stage 3: Validation and error handling
- [ ] Stage 4: Users, JWT and roles
- [ ] Stage 5: Booking and cancelling
- [ ] Stage 6: Frontend pages
- [ ] Stage 7: Tests (JUnit, Mockito, MockMvc), including overbooking
- [ ] Stage 8: Dockerfile and deployment to Render with a Neon database
