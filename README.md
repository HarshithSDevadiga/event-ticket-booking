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

## Project layout

```text
src/main/java/com/example/eventticket
  config/       Spring configuration (security, OpenAPI)
  controller/   REST controllers
  dto/          Request and response records
  service/      Business logic
src/main/resources
  application.properties
```

Repositories, entities, and exception handling are added in later stages.

## Build progress

- [x] Stage 1: Project setup and database connection
- [ ] Stage 2: Event CRUD
- [ ] Stage 3: Validation and error handling
- [ ] Stage 4: Users, JWT and roles
- [ ] Stage 5: Booking and cancelling
- [ ] Stage 6: Frontend pages
- [ ] Stage 7: Tests (JUnit, Mockito, MockMvc), including overbooking
- [ ] Stage 8: Dockerfile and deployment to Render with a Neon database
