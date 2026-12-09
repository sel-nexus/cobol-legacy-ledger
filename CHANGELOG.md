# Changelog

## Modern Digital Banking — modernization release

### Added
- Java 21 / Spring Boot 3.5.7 / Maven customer banking API in `backend/`, using JDBC/HikariCP and real PostgreSQL persistence. Python is not the modern backend.
- Validated registration, BCrypt passwords, opaque hashed expiring sessions, authenticated identity lookup and server-side logout revocation.
- Owner-scoped account creation/details/listing, exact decimal balances and a dashboard derived from persisted accounts/history.
- Deposits, per-call-limited withdrawals and own-account transfers with ordered database locks, atomic balance/history updates, and coherent transfer legs.
- Searchable history with literal text search, account/type/UTC-date filters, stable pagination and URL-restored frontend filters.
- Responsive React/TypeScript/Vite customer pages, locally bundled fonts, accessible validation/loading/empty/error/success feedback and seeded demo-account selection.
- Flyway migrations V1 identity, V2 accounts and V3 history; idempotent seeded users/accounts/activity that do not reset customer balances.
- Java service/API/integration tests, React component/client tests, desktop/mobile Playwright journeys and visual-preflight evidence.
- `docs/MODERNIZATION.md` distinguishes executable COBOL evidence, corrected defects and new safeguards; README contains modern setup/deployment/testing instructions.

### Modified
- `docker-compose.yml` now defaults to frontend + Java backend + PostgreSQL. Original educational `app` service and `cobol-data` volume remain available under the `legacy` profile.
- `.gitignore` extends existing rules for modern build/runtime and pipeline files.
- `README.md` prepends modern application guidance while retaining historical educational documentation.
- Account request decoding now rejects non-string JSON rather than silently coercing booleans.
- nginx preserves the complete Host header including port; Vite emits font assets rather than data URLs so strict CSP remains effective.

### Behavioral differences and migration notes
- Corrected source-derived legacy transfer-index corruption and blank deposit/withdrawal history types in the Java implementation; did not modify original COBOL.
- Strict positive cent-precision amounts, active-account eligibility, ownership, USD demo currency and own-account-only transfers are explicit modernization decisions, not full COBOL equivalence claims.
- Withdrawal ceiling is $50,000 per operation, not cumulative per day; no transfer ceiling is invented from that rule.
- No legacy DAT/SQLite import, external clearing/payment rails, fee/interest batch automation or regulatory-production certification is provided.
- Configure database/runtime values from `backend/.env.example`; Java reads environment through `application.yml`, not a Python dotenv loader. PostgreSQL schema migrates automatically. Back up the named volume before schema changes; do not delete it to restart.

### Verification and known legacy issues
- Modern Java suite: 87 passed, zero failures/errors/skips; React/client suite: 50 passed; deployed Playwright: 28 passed. Maven packaging, strict frontend build and Compose build/start passed. Backend restart preserved session, balances, accounts and recent history.
- Independent test critic passed in round 2, score 1.00, zero high-severity failures.
- Original baseline: 711 passed, 26 failed, 8 skipped, 1 expected failure; legacy Makefile disables async testing and simulator fixtures lack accounts. Legacy `make build` fails on non-executable scripts/build.sh. These pre-existing educational-tooling issues remain documented; no original tests were weakened or removed.
