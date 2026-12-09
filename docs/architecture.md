# Architecture

> Status: written from the source code; the project has not yet been compiled or tested (first CI run pending).

## Overview

A single Spring Boot application, layered controller -> service -> repository -> database. State lives only in the database; the API is stateless (JWT bearer tokens, no server sessions).

```
HTTP -> JwtAuthFilter -> SecurityConfig (role rules) -> Controller -> Service (@Transactional) -> Repository (JPA) -> H2 / PostgreSQL
                                                                  \-> GlobalExceptionHandler (ApiError JSON)
```

## Packages (`com.example.wallet`)

| Package | Responsibility |
|---|---|
| `config` | `SecurityConfig`, `WalletProperties` (limits, zone, currencies), `ClockConfig`, `OpenApiConfig`, `AdminBootstrap` (first admin from env), `DevDataLoader` (fictional sample data, dev only) |
| `security` | `JwtService` (issue/parse HS256 tokens), `JwtAuthFilter`, `JwtProperties` |
| `controller` | `AuthController`, `UserController`, `AccountController`, `TransactionController`, `StatementController`, `AdminController` |
| `service` | `WalletService` (all money movements), `AccountService`, `AuthService`, `UserService`, `StatementService`, `ReconciliationService`, `BusinessCalendar` (dates to instants in the business zone) |
| `domain` | `User`, `Account`, `WalletTransaction`, `LedgerEntry`, enums (`Role`, `AccountStatus`, `TransactionType`, `TransactionStatus`, `EntryDirection`) |
| `repository` | Spring Data repositories, including `findByIdForUpdate` (pessimistic lock) queries |
| `dto` | Request/response records, `PageResponse`, `ApiError` |
| `exception` | `ApiException` hierarchy mapped to HTTP statuses by `GlobalExceptionHandler` |

## Data model

Defined in `src/main/resources/db/migration/V1__init.sql`; Hibernate runs with `ddl-auto: validate`, so Flyway owns the schema.

- **users**: email (unique), BCrypt password, display name, role (`USER`/`ADMIN`).
- **accounts**: one per `(user, currency)`, `balance BIGINT` with `CHECK (balance >= 0)`, `status` (`ACTIVE`/`FROZEN`/`CLOSED`), `version` for optimistic locking.
- **wallet_transactions**: type (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER`, `REVERSAL`), status (`PENDING`, `COMPLETED`, `FAILED`, `REVERSED`), amount > 0, source/destination account, `idempotency_key`, `request_hash` (SHA-256 of payload), initiator `user_id`, `reversal_of_id`.
  - `UNIQUE (user_id, idempotency_key)`, `UNIQUE (reversal_of_id)`.
  - `chk_tx_shape` ties each type to the nullability of source/destination (a deposit has only a destination, a withdrawal only a source, transfers and reversals both and different).
- **ledger_entries**: append-only. `transaction_id`, `account_id`, `direction` (`DEBIT`/`CREDIT`), `amount > 0`, `balance_after >= 0`, `created_at`.

All money is `BIGINT` minor units.

## Money movements

| Operation | Who | Entries written |
|---|---|---|
| Deposit | ADMIN | 1 CREDIT on the destination |
| Withdrawal | Account owner | 1 DEBIT on the source |
| Transfer | Source owner | 1 DEBIT (source) + 1 CREDIT (destination) |
| Reversal | ADMIN | 1 DEBIT (original receiver) + 1 CREDIT (original sender); original becomes `REVERSED` |

Common flow inside one `@Transactional` method in `WalletService`:

1. Validate the `Idempotency-Key` header (1-100 chars of `A-Za-z0-9._:-`).
2. Compute the payload fingerprint (SHA-256 over type, accounts, amount, currency, description) and look up `(callerId, key)`. Found with the same hash: return it as a replay. Found with another hash: `422`.
3. Validate amount against min/max.
4. Lock the involved accounts `FOR UPDATE` in ascending id order.
5. Check ownership, currency, `ACTIVE` status, funds and, for transfers, the daily limit.
6. Mutate balances, insert the transaction, insert the ledger entries carrying `balance_after`.

## Statements and reconciliation

- **Statement**: opening balance = `balance_after` of the last entry before the range start (0 if none); credits and debits are sums over entries in `[from, to]` (inclusive dates in the business zone); `closing = opening + credits - debits`. Nothing is read from the `accounts` table except currency and ownership.
- **Reconciliation**: one aggregate query of net entries per account, compared with every stored balance. The report lists `accountId`, stored balance, ledger sum and difference for each mismatch.

## Security

- Public: `/api/v1/auth/**`, `/actuator/health`, `/v3/api-docs/**`, Swagger UI.
- ADMIN only: `/api/v1/admin/**`, `POST /transactions/deposit`, `POST /transactions/*/reverse`, `PATCH /users/*/role`.
- Everything else requires a valid JWT. Ownership checks are in services; resources owned by someone else return `404` rather than `403` to avoid leaking ids (accounts, transactions, statements).
- Deposit and reverse are additionally checked for the ADMIN role inside `WalletService` (defence in depth).

## Error handling

`GlobalExceptionHandler` returns an `ApiError` body. Business errors are `ApiException` subclasses carrying their status: 400 bad input, 401 bad credentials, 403 forbidden, 404 not found, 409 conflict, 422 business rule (insufficient funds and idempotency mismatch are 422). Optimistic/pessimistic lock failures and database integrity violations map to 409. Unexpected errors map to a generic 500 without internals.

## Profiles and deployment

- `dev` (default): H2 file database (PostgreSQL mode), fixed dev JWT secret, `DevDataLoader` enabled.
- `prod`: PostgreSQL from `DB_URL`/`DB_USERNAME`/`DB_PASSWORD`, `JWT_SECRET` required.
- Dockerfile: multi-stage build (JDK builds, JRE runs as a non-root user, profile `prod`). `docker-compose.yml` starts PostgreSQL 16 with a healthcheck and the API.
- CI (`.github/workflows/ci.yml`): `./mvnw -B -ntp verify` on JDK 21, uploads surefire, JaCoCo and JAR artifacts.
