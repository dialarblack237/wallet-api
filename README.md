# wallet-api

A digital wallet REST API built on an immutable double-entry ledger. Users hold one wallet per currency, move money between wallets with idempotent transfers, and can get a statement or an integrity check that is computed purely from the ledger.

Java 21, Spring Boot 4.1.1, Spring Security (JWT), JPA/Hibernate, Flyway, H2 (dev) / PostgreSQL (prod).

> **All data in this repository is fictional.** The dev profile loads imaginary people (`example.com` addresses) with play money. There are no real banks, cards or payment providers behind this API. Deposits and withdrawals are simulated.

## Features

- **Ledger.** Every balance change writes an append-only `ledger_entries` row (`DEBIT`/`CREDIT`, amount, `balance_after`). A balance can always be re-derived from its entries.
- **Transfers with deterministic lock ordering.** Both accounts are locked with `SELECT ... FOR UPDATE` in ascending id order, so two opposite transfers cannot deadlock.
- **Idempotency keys.** Every money-moving call requires an `Idempotency-Key` header. Same key and same payload returns the original transaction (`200`, `replayed: true`); same key with a different payload is rejected with `422`.
- **Reversals.** An ADMIN can reverse a `COMPLETED` transfer exactly once, through a new `REVERSAL` transaction with opposing entries. The idempotency key is derived: `reversal:<txId>`.
- **Limits.** Per-operation minimum and maximum, and a daily transfer limit per source account, evaluated in a configurable business time zone.
- **Statements.** Opening balance, total credits, total debits, closing balance and paged entries for a date range, derived from the ledger only.
- **Reconciliation.** `GET /api/v1/admin/reconciliation` compares each account's stored balance with `sum(CREDIT) - sum(DEBIT)` and lists mismatches.
- **Account lifecycle.** `ACTIVE`, `FROZEN` (admin), `CLOSED` (owner, empty account, final).
- **JWT with roles.** `USER` and `ADMIN`. Public registration only creates `USER`; the first admin comes from `ADMIN_EMAIL`/`ADMIN_PASSWORD` at startup.
- **Database-level safety nets.** `CHECK (balance >= 0)`, a transaction-shape check, `UNIQUE (user_id, idempotency_key)` and `UNIQUE (reversal_of_id)`.

## Stack

| Area | Choice |
|---|---|
| Language / runtime | Java 21 |
| Framework | Spring Boot 4.1.1 (webmvc, data-jpa, security, validation, actuator) |
| Auth | JWT (jjwt 0.12.6), BCrypt-hashed passwords |
| Migrations | Flyway (`V1__init.sql`, portable PostgreSQL / H2 in PostgreSQL mode) |
| Databases | H2 file database in dev, PostgreSQL 16 in prod |
| API docs | springdoc-openapi 3.1.0 (Swagger UI) |
| Tests | JUnit 5, Mockito, Spring Boot Test / MockMvc |
| Packaging | Maven wrapper, multi-stage Dockerfile, Docker Compose, GitHub Actions |

## Money model

All amounts are **`long` integer minor units** (`BIGINT` in the database). XAF has no decimals, so 1 unit = 1 franc; for EUR/USD 1 unit = 1 cent. No floating point or `BigDecimal` is used anywhere in the money path. Default limits are tuned for XAF; see [docs/decisions.md](docs/decisions.md).

## Endpoints

Base path `/api/v1`. Everything except `auth/**`, `/actuator/health` and the OpenAPI/Swagger UI paths needs `Authorization: Bearer <token>`.

| Method | Path | Access | Purpose |
|---|---|---|---|
| POST | `/auth/register` | public | Create a `USER` |
| POST | `/auth/login` | public | Obtain a JWT |
| GET | `/users/me` | authenticated | Current user |
| PATCH | `/users/{id}/role` | ADMIN | Change a role (an admin cannot demote themselves) |
| POST | `/accounts` | authenticated | Open a wallet (one per currency) |
| GET | `/accounts` | authenticated | My wallets |
| GET | `/accounts/{id}` | owner or ADMIN | One wallet (others get 404) |
| POST | `/accounts/{id}/close` | owner or ADMIN | Close an empty wallet (final) |
| POST | `/transactions/deposit` | ADMIN | Simulated cash-in (needs `Idempotency-Key`) |
| POST | `/transactions/withdraw` | account owner | Simulated cash-out (needs `Idempotency-Key`) |
| POST | `/transactions/transfer` | source owner | Transfer, same currency (needs `Idempotency-Key`) |
| POST | `/transactions/{id}/reverse` | ADMIN | Reverse a completed transfer, once |
| GET | `/transactions/{id}` | participant or ADMIN | One transaction (others get 404) |
| GET | `/transactions` | authenticated | My history; filters `type`, `status`, `direction` (ALL/IN/OUT), `from`, `to`, `page`, `size`, `sort` |
| GET | `/statements/{accountId}?from=&to=` | owner or ADMIN | Statement (dates `yyyy-MM-dd`, inclusive) |
| GET | `/admin/accounts` | ADMIN | All wallets, paged |
| POST | `/admin/accounts/{id}/freeze` | ADMIN | Freeze |
| POST | `/admin/accounts/{id}/unfreeze` | ADMIN | Unfreeze |
| GET | `/admin/reconciliation` | ADMIN | Ledger vs balance check |

Status codes used: `201` new transaction, `200` idempotent replay, `400` invalid input, `401`, `403`, `404`, `409` (conflict, already reversed, lock/integrity failures), `422` (business rule, insufficient funds, idempotency payload mismatch).

Interactive docs: `http://localhost:8080/swagger-ui.html` once running.

### Example

```bash
TOKEN=$(curl -s localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"dev-password"}' | jq -r .accessToken)

curl -s localhost:8080/api/v1/transactions/transfer \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: lunch-2026-01-01' \
  -d '{"sourceAccountId":1,"destinationAccountId":2,"amount":5000,"currency":"XAF","description":"Lunch"}'
```

## Running

### Docker Compose (PostgreSQL + API)

```bash
cp .env.example .env     # set DB_PASSWORD and JWT_SECRET (>= 32 chars, e.g. openssl rand -base64 48)
docker compose up --build
```

The API listens on `:8080` with the `prod` profile. Set `ADMIN_EMAIL` and `ADMIN_PASSWORD` in `.env` to create the first admin at startup. Dev sample data is **not** loaded in this mode.

### Maven wrapper (dev profile, H2)

```bash
./mvnw spring-boot:run
```

The default profile is `dev`: H2 file database under `./data`, a built-in dev-only JWT secret, and fictional sample data (`admin@`, `alice@`, `bob@example.com`, password `dev-password`).

## Configuration

| Variable | Used by | Default | Meaning |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | all | `dev` (Dockerfile sets `prod`) | Profile |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | prod | none (required) | PostgreSQL connection |
| `JWT_SECRET` | prod | none (required) | HS256 key, at least 32 characters |
| `JWT_EXPIRY_SECONDS` | prod | `3600` | Token lifetime |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | all | empty | Creates the first ADMIN if both set and user absent |
| `PORT` | all | `8080` | HTTP port |
| `WALLET_ZONE` | all | `Africa/Douala` | Time zone that defines "a day" |
| `WALLET_MIN_AMOUNT` | all | `100` | Minimum per operation (minor units) |
| `WALLET_MAX_AMOUNT` | all | `2000000` | Maximum per operation (minor units) |
| `WALLET_DAILY_LIMIT` | all | `5000000` | Max sent per source account per day (minor units) |

Supported currencies (`app.wallet.currencies`): `XAF`, `XOF`, `EUR`, `USD`, default `XAF`. These are set in `application.yaml`, not via environment variables.

## Testing

```bash
./mvnw -B verify
```

The suite has about 260 `@Test` methods: unit tests (domain, services, JWT, exception handler) and `*IT` integration tests using MockMvc on an in-memory H2 database (auth flow, wallet flow, reversals, statements, reconciliation, concurrency, Flyway migration, OpenAPI). Surefire is configured to include the `*IT` classes. JaCoCo is configured in the POM.

## Documentation

- [docs/architecture.md](docs/architecture.md): layers, data model, request flow
- [docs/decisions.md](docs/decisions.md): design decisions (ADR style)

## Status and limitations

- **The build has not been verified.** This project was written in an environment where Maven Central was unreachable, so it has never been compiled and no test has been run. The first CI run is pending. Do not treat "tests pass" or "builds" as established until the GitHub Actions run is green.
- Concurrency behaviour (row locks, unique-constraint races on idempotency keys) is designed but has only been exercised by tests that have not yet run. On H2, `SELECT ... FOR UPDATE` semantics differ from PostgreSQL; the real guarantees should be checked on PostgreSQL.
- Concurrent requests with the same new idempotency key can race on the unique constraint; the loser gets a `409` and should retry, which then replays.
- Deposits and withdrawals are simulations. There is no integration with any payment provider, no KYC, no fees, no cross-currency transfers or FX.
- Deposit and withdrawal write a single ledger entry (the counter-side is "outside cash"), so the ledger is balanced per transfer but not globally balanced across deposits and withdrawals.
- Only `TRANSFER` can be reversed. A reversal fails if the receiver no longer holds the amount.
- No refresh tokens, token revocation, rate limiting, email verification or password reset.
- Dev profile ships a fixed JWT secret and a known password for sample users: never use it outside a local machine.
- Single Flyway migration; no data-retention or archival strategy for the ledger.

## License

MIT, see [LICENSE](LICENSE).
