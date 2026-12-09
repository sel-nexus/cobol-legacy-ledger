# Legacy banking evidence and modernization decisions

This document records static executable-source findings, not a claim of complete runtime equivalence. The discovery PRD requires a customer product, not reproduction of defective legacy behavior. Original source remains intact.

## Confirmed behavior

| Capability | Executable evidence | Modern implementation requirement |
|---|---|---|
| Account creation | COBOL-BANKING/src/ACCOUNTS.cob:306–327: exact duplicate matching, zero balance, active status, system dates | Preserve zero/active initialization and unique identifiers; add validated names/types and ownership |
| Record widths/types | COBOL-BANKING/copybooks/ACCTREC.cpy:31–50: 10-char ID, 30-char name, C/S types, A/C/F statuses | Keep generated identifiers within width and explicit mapped enums |
| Monetary representation | ACCTREC.cpy:46, TRANSREC.cpy:37: signed S9(10)V99 | Exact decimals, capacity 9,999,999,999.99; reject excess precision/overflow rather than silently round |
| Deposit | COBOL-BANKING/src/TRANSACT.cob:361–384: missing 03, frozen 04, add amount | Persist successful credit and coherent history; add positive-input/active-account safeguards |
| Withdrawal | TRANSACT.cob:390–425: missing, frozen, insufficient balance, then amount >50,000 | Preserve rejection precedence and per-call limit; equality permitted; no cumulative daily limit invented |
| History | TRANSACT.cob:327–354 and REPORTS.cob:177–199: append date/time/description/status, exact-account scan in file order | Persist actual activity; newer-first search/filter/paging is a new product decision |

## Defects corrected, not preserved

- Transfer saves source index in WS-ACCT-IDX (TRANSACT.cob:454), then FIND-ACCOUNT overwrites that variable (:310–320). Debit and credit (:465–466) may address the same target. Correct modern transfers must update two distinct accounts and matching history legs atomically.
- Direct deposit and withdrawal leave WS-IN-TYPE blank (:97,159–200,330,361–425). Populate explicit modern DEPOSIT/WITHDRAWAL types.
- Sequential-file account rewrite (:290–308) and separate history append (:327–354) do not establish atomicity, despite a transfer comment. Use real PostgreSQL transactions and ordered locks.
- Account CREATE does not create a missing input file: LOAD-ALL-ACCOUNTS fails on OPEN INPUT (ACCOUNTS.cob:223–230,303–305). PostgreSQL migration/startup initialization replaces this failure mode.
- Comments asserting duplicate status 03, active-only lists, closed-account rejection and last transaction-date updates do not match inspected executable paragraphs. Do not use comments as proof.

## New explicit decisions

Authentication, BCrypt credentials, opaque hashed expiring/revocable sessions, account ownership, positive cent-precision amounts, rejection of non-active accounts, USD demonstration currency, own-account-only transfers, target-capacity validation, concurrency/rollback protection and searchable newest-first history are modernization safeguards/design choices. No external settlement rails, FX or legacy-data import is claimed. No confirmed transfer amount limit is extended from the withdrawal limit. Rejected modern operations do not change balances or create successful history.

Batch processing is not equivalent to direct operations: batch withdrawal omits the per-call limit and batch processing lacks matching history writes (TRANSACT.cob:481–643). Batch, fee/interest automation, payroll, clearing and the educational AI console remain outside the customer release.

## Pre-existing repository issues

Before edits, `make test` with a fresh installed Python environment produced 711 passed, 26 failed, 8 skipped, 1 expected failure. The Makefile disables pytest-asyncio, causing 21 async test failures. Five simulator tests fail with missing account data/premature completion/pause-resume 404. `make build` fails because scripts/build.sh lacks executable permission. These are legacy baseline results, not results of the new application. The user approved proceeding with modernization and documenting these defects. New feature tests must pass independently; no legacy tests are weakened or removed.

## Test mapping and limitations

Account tests verify zero initialization, validated enums/widths and ownership. Movement tests must verify cent precision, withdrawal equality and >50,000 rejection, insufficient funds, inactive accounts, unchanged rejected balances, dual-account transfer state, coherent history, rollback and concurrent debit safety. History tests verify real persisted records, all filters and isolation. Authentication tests verify invalid/expired/revoked sessions and persisted signup. Browser journeys must exercise actual API responses. Final executed counts and limitations belong in test_report.yaml; this document does not assert any unexecuted checks passed.
