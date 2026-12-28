# B2FY

B2B tender platform. A company opens a tender, suppliers in the matching niches send proposals, and the company picks a winner, with an optional second round for a shortlist.

**Backend:** Java 17, Spring Boot 3.2, Spring Security (JWT), Spring Data JPA, PostgreSQL, OpenAPI  
**Frontend:** React 18, TypeScript, Vite, Tailwind CSS

> The interface and the domain names in the code are in Portuguese: *licitação* = tender, *proposta* = proposal, *empresa* = company, *fornecedor* = supplier, *nicho* = niche.

## How it works

```mermaid
stateDiagram-v2
    [*] --> ABERTA: company creates tender
    ABERTA --> SEGUNDA_FASE: company shortlists proposals
    ABERTA --> ENCERRADA: company picks the winner
    SEGUNDA_FASE --> ENCERRADA: company picks the winner
    ENCERRADA --> [*]
```

1. The company creates a tender with a closing date at least 3 days ahead and one or more niches.
2. Suppliers in those niches get an email and an in-app notification.
3. Each supplier can send one proposal per phase. First-phase proposals are accepted until the closing date. The platform adds a configurable 10% fee to the quoted value.
4. The company picks the winner, or moves shortlisted suppliers to a second phase and picks from the new proposals.

## Technical decisions

- **Access control in two layers.** `@PreAuthorize` checks the role on the endpoint, and the service checks ownership, so a company cannot read or close another company's tender.
- **Stateless authentication.** JWT in the `Authorization` header, passwords hashed with BCrypt.
- **Email does not block the request.** Sending is `@Async`, and the methods take plain values instead of JPA entities, which avoids lazy-loading errors outside the transaction.
- **Money as `BigDecimal`.** Values are rounded to 2 decimal places with an explicit rounding mode.
- **One proposal per supplier and phase, enforced by the database.** The service checks first to give a clear message, and a unique constraint covers two requests arriving at the same time.
- **Business rules live in the services.** Phase transitions are validated there, and errors go through a global exception handler.

## API

All routes are under `/api`. Swagger UI is at `/api/swagger-ui.html`.

| Method | Route | Who | What |
|---|---|---|---|
| POST | `/auth/registro` | public | Create an account |
| POST | `/auth/login` | public | Log in and get a token |
| GET | `/nichos` | public | List niches |
| POST | `/licitacoes` | company | Create a tender |
| PUT | `/licitacoes/{id}` | company | Edit an open tender |
| GET | `/licitacoes/empresa` | company | List own tenders |
| GET | `/licitacoes/fornecedor` | supplier | List tenders in own niches |
| GET | `/licitacoes/{id}/propostas` | company | List proposals in the current phase |
| POST | `/licitacoes/{id}/propostas` | supplier | Send a proposal |
| POST | `/licitacoes/{id}/segunda-fase` | company | Move shortlisted proposals to phase two |
| POST | `/licitacoes/{id}/ganhador` | company | Pick the winner |

Profile, notification and dashboard routes are documented in Swagger.

## Running locally

You need Java 17+, Maven 3.8+, Node.js 18+ and PostgreSQL.

**1. Database**

```sql
CREATE DATABASE b2fy;
```

**2. Backend**, on port 8081, which is where the frontend proxy points:

```bash
cd b2fy-backend
export DB_USERNAME=postgres
export DB_PASSWORD=your_password
export JWT_SECRET=a_long_random_string_with_32_or_more_characters
export SERVER_PORT=8081
mvn spring-boot:run
```

On Windows, use `set NAME=value` in CMD or `$env:NAME="value"` in PowerShell.

To send real emails, also set `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME` and `MAIL_PASSWORD`.

**3. Frontend**

```bash
cd b2fy-frontend
npm ci
npm run dev
```

Open http://localhost:5173.

## Tests

```bash
cd b2fy-backend
mvn test
```

Unit tests with JUnit 5 and Mockito cover the tender rules: phase transitions, who can shortlist and pick a winner, one proposal per phase, the closing date, and the platform fee.

## Project structure

```
b2fy-backend/src/main/java/com/b2fy/backend/
  controller/   REST endpoints
  service/      business rules, email, notifications
  repository/   Spring Data repositories
  domain/       JPA entities and enums
  dto/          request and response objects
  security/     JWT filter and service
  config/       security, CORS, OpenAPI
b2fy-frontend/src/
  pages/        screens
  components/   layout and UI components
  context/      auth and settings
  services/     API client
```

## Next steps

- Integration tests for the API and the repositories
- Versioned database migrations (the schema currently comes from Hibernate `ddl-auto: update`)

## License

Internal / educational use.
