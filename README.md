# Tvorum ledger

[![CI](https://github.com/AlexanderSlavchev/tvorum-ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/AlexanderSlavchev/tvorum-ledger/actions/workflows/ci.yml)

The double-entry ledger from the backend of [Tvorum](https://tvorum.bg), a live marketplace for booking musicians, DJs and photographers. The platform takes a client's payment, holds part of it in escrow until the event, charges a commission and pays the artist out. This module is the record of where every cent went.

The full backend is private (Java 17, Spring Boot 3, about 20 modules). I published this module so there is production code of mine that can be read.

## The problem it solves

The first journal recorded one side of each movement: a row said "-10 commission" and nothing said where the ten went. With only one side recorded, no sum has to come out to zero, so no arithmetic can contradict a wrong entry. An escrow release could run twice, a commission could go uncharged, and a refund could be journalled for money that never came back, and nothing would notice.

This module replaces that with double entry:

- **A transaction cannot be built unbalanced.** `LedgerTransaction` has one way in, and it rejects postings that do not sum to zero. Money is moved, never created.
- **Repeats are absorbed.** Every movement has an idempotency key that is unique in the database, so a retried payment webhook or a scheduler that fires twice posts once.
- **Callers do not pick accounts.** `DoubleEntryLedger` has one method per thing that can happen (payment received, escrow released, fee charged, payout, refund). A caller that could choose accounts would eventually choose wrong, and a wrong pair still balances.
- **The books are checked against the money.** `LedgerReconciliation` compares each wallet's balance with the sum of its postings, and the escrow account with the pending balances. It reports discrepancies and does not repair them.

## Where to look

| File | What it shows |
|---|---|
| [`LedgerTransaction`](src/main/java/com/tvorum/api/ledger/domain/model/LedgerTransaction.java) | The invariant as a class: balanced or not constructed |
| [`LedgerPosting`](src/main/java/com/tvorum/api/ledger/domain/model/LedgerPosting.java) | One signed side of a movement, validated on creation |
| [`DoubleEntryLedger`](src/main/java/com/tvorum/api/ledger/application/DoubleEntryLedger.java) | One method per real-world movement, idempotent |
| [`LedgerReconciliation`](src/main/java/com/tvorum/api/ledger/application/LedgerReconciliation.java) | Three checks that each have exactly one acceptable answer |
| [`WalletBalanceAdapter`](src/main/java/com/tvorum/api/ledger/infrastructure/acl/WalletBalanceAdapter.java) | The only place the ledger touches another module |
| [`V2__double_entry_ledger.sql`](src/main/resources/db/migration/V2__double_entry_ledger.sql) | The schema, and opening balances for wallets that existed before it |
| [`ArchitectureRulesTest`](src/test/java/com/tvorum/api/architecture/ArchitectureRulesTest.java) | Layer boundaries enforced by ArchUnit |

## Layout

```
ledger/
  domain/model/                 entities and their invariants, no Spring
  application/                  DoubleEntryLedger, LedgerReconciliation
  infrastructure/persistence/   Spring Data repository and its queries
  infrastructure/acl/           anti-corruption layer towards the payment module
```

Dependencies point inwards: the domain knows nothing about the application or infrastructure layers, and the ledger reaches the payment module only through `infrastructure/acl`. Both are tests, so breaking them fails the build.

## Running the tests

Requires JDK 17.

```bash
./gradlew test
```

18 tests: the domain invariants as plain unit tests, the ledger against a database (H2 in memory), and the architecture rules.

## What is original and what was adapted

The eight classes under `ledger/` and the migration `V2__double_entry_ledger.sql` are copied unchanged from the platform.

Three things were added so the module builds on its own:

- `payment/Wallet` and `WalletRepository` are stand-ins for the real payment module, reduced to the two balances the ledger reads.
- The tests were rewritten. In the platform these scenarios run through the real booking and payment flows over HTTP; here a few lines of test code play the payment module.
- `ArchitectureRulesTest` is the subset of the platform's rules that applies to this module.

The platform is developed with AI assistance (Claude Code). I decide the design, review the code and answer for it.

## Licence

Published for reading and review. All rights reserved.
