# Design decisions

ADR-style records. All are "accepted" as of the initial version. None has been validated by a running build yet.

## ADR-1: Append-only ledger as the source of truth for history

**Context.** A wallet needs an auditable history, not just a mutable balance.
**Decision.** Each balance change inserts a `ledger_entries` row (direction, amount, `balance_after`). Entries are never updated or deleted. `accounts.balance` is kept as a cached, lockable current value.
**Consequences.** Statements and reconciliation are computed from entries only. A divergence between `accounts.balance` and the entry sums is detectable (`/admin/reconciliation`). Deposit and withdrawal write one entry because the counterparty is "outside cash"; the ledger is therefore balanced per transfer/reversal, not globally. A full system would add a cash/clearing account to make every transaction two-sided.

## ADR-2: Money as `long` minor units, not `BigDecimal`

**Context.** Floating point is unacceptable for money. The primary currency (XAF) has no minor unit.
**Decision.** Amounts are `long` integers of minor units end to end: Java fields, JSON numbers, `BIGINT` columns. XAF: 1 unit = 1 franc; EUR/USD: 1 unit = 1 cent. Limits (`WALLET_MIN_AMOUNT`, `WALLET_MAX_AMOUNT`, `WALLET_DAILY_LIMIT`) are in the same units, defaults tuned for XAF. Currency is a 3-letter code per account; no cross-currency transfers.
**Consequences.** No scale or rounding logic exists, and no `BigDecimal` is involved. The cost is that clients must convert for display, and the default limits must be changed deliberately for currencies with 2 decimals (100 XAF vs 100 cents). Per-currency exponents are not modelled.

## ADR-3: Pessimistic locks in ascending account-id order

**Context.** Concurrent transfers must not overspend or deadlock; A->B and B->A may run simultaneously.
**Decision.** `WalletService.lockAll` collects account ids in a `TreeSet` and issues `SELECT ... FOR UPDATE` in ascending id order inside the transaction. Reversal also locks the original transaction row first. `accounts.version` (optimistic) is a second guard; the database `CHECK (balance >= 0)` is the last.
**Consequences.** All paths acquire locks in the same global order, so lock cycles between accounts cannot form. Throughput per hot account is serialised. Lock or optimistic failures surface as `409` and are safe to retry with the same idempotency key. Behaviour on real PostgreSQL still needs to be confirmed; tests run on H2.

## ADR-4: Idempotency keys scoped per user, with payload fingerprint

**Context.** Network retries must not move money twice, and a reused key must not silently do something else.
**Decision.** `Idempotency-Key` is mandatory on deposit, withdraw and transfer. The key is unique per initiating user (`UNIQUE (user_id, idempotency_key)`). The service stores a SHA-256 `request_hash` over the type, accounts, amount, currency and description.
- Same user, same key, same payload: return the stored transaction, `200`, `replayed: true` (new transactions return `201`).
- Same key, different payload: `422 Unprocessable Entity`.
**Consequences.** The replay check happens before validation of limits and funds, so a replay returns the original result even if the balance has since changed. Two simultaneous first requests with the same key can race: the loser hits the unique constraint and gets `409`; its retry is then a normal replay. Failed requests are not stored, so the same key can be reused after a rejected attempt.

## ADR-5: Reversals are ADMIN-only, once, with a derived key

**Context.** Mistaken transfers need correction without rewriting history.
**Decision.** Only an ADMIN may call `POST /transactions/{id}/reverse`. Only `TRANSFER` transactions in status `COMPLETED` qualify. The reversal is a new `REVERSAL` transaction with opposite entries and `reversal_of_id` set; the original is marked `REVERSED`. The idempotency key is fixed to `reversal:<txId>`, so repeating the call replays the result, and `UNIQUE (reversal_of_id)` prevents a second reversal at the database level. A transaction already `REVERSED` returns `409`.
**Consequences.** History is never edited, only extended. The reversal fails (`422`) if the receiver no longer holds the amount or an account is `CLOSED`; frozen accounts are allowed. Because the key is scoped per user, a reversal by a different admin is not detected by the key but is still stopped by the status check and the unique `reversal_of_id`.

## ADR-6: Ownership failures return 404, not 403

**Decision.** Reading another user's account, transaction or statement returns `404`. Acting on another user's account in a money operation returns `403` (it needs the id to be known).
**Consequences.** Ids cannot be probed for existence through read endpoints.

## ADR-7: "A day" is a business-zone day

**Decision.** The daily transfer limit and date filters use `WALLET_ZONE` (default `Africa/Douala`). `BusinessCalendar` converts dates to half-open instant ranges `[startOfDay, startOfNextDay)`. The limit counts `COMPLETED` transfers sent from the source account that day; reversed transfers stop counting once their status becomes `REVERSED`.
**Consequences.** Behaviour is deterministic for a given zone and testable through an injectable `Clock`.

## ADR-8: Flyway owns the schema; portable SQL

**Decision.** `ddl-auto: validate`; a single `V1__init.sql` that runs on PostgreSQL and on H2 in PostgreSQL mode. Invariants (non-negative balance, positive amounts, transaction shape, uniqueness) are encoded as constraints in addition to application checks.
**Consequences.** The same migration is exercised in dev/tests (H2) and prod (PostgreSQL). H2 is not PostgreSQL; subtle differences (locking, timestamp handling) remain a risk until CI and a PostgreSQL run confirm otherwise.

## ADR-9: Admin bootstrap through environment, no public admin sign-up

**Decision.** `POST /auth/register` always creates a `USER`. `ADMIN_EMAIL`/`ADMIN_PASSWORD` create the first admin at startup if absent. Role changes require ADMIN, and an admin cannot remove their own ADMIN role.
**Consequences.** No privilege escalation by sign-up; no lock-out by self-demotion. Deposits (which create money) are restricted to ADMIN and exist only to fund simulated wallets.
