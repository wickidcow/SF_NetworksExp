# Portable Quantum Storage numeric model refresh

## Scope

The detached preparer checks one proposed change to the first model float of an existing stored template. It has no inventory write path. The ordinary QuantumCache writer can change aliases, widen ledger fields and normalize balances. Doctor instead retains the existing primitive container and checks the bytes of every sibling field. Conflicting aliases, unsupported types and unreadable payloads remain protected.

A successful metadata comparison alone cannot establish that a backup will restore exactly. For an otherwise eligible change, both the complete original and candidate must survive native serialization, deserialization and serialization with identical bytes and item state. Restoring the old payload on a detached copy must reproduce the original bytes. An unstable image yields DEFERRED with no candidate. Doctor never retries by normalizing a player's original. Unchanged items skip these extra checks.

## Verification

- Networks base `1b55ee539be67f0d56970527e02e4af9a4fc580f` with preparer Git blob `dd917c302825de247b7ab0a45c9054ca7e679df2`. Local candidate SHA-256 `7679ad6c3481d587307dff56dca6e72942976e9c62f5f5ab6b9c9de368a5f873`.
- Slimefun Legacy RC2 core `f9017976f653651406267cc7ad51a50ae6ff2cf1`, tested JAR SHA-256 `b91942d07b3871dc8879d431e958b5285746073a935e8409462585c91d327cab`.
- Java 25 strict clean build with 1,087 tests passing and two skipped. All 67 Python tests passed, along with Java 21 bytecode, compatibility and universal JAR checks.
- The original RC2 Networks hotfix.2 accepted two mixed-width historical samples on Paper 26.4 build 64 whose bytes changed after a native reload. This demonstrated unstable serialization, with no evidence of a balance change.
- The repository restart probe retains the original extension layout to check refusal on platforms where it reorders. A separate stable extension key exercises successful preparation and checks exact backup and candidate bytes across JVMs.
- Additional local synthetic tests used registered tier 14 storage and copper wire on Paper 26.3 build 277 and 26.4 build 64. Each passed 30 initial checks and 13 checks in a fresh JVM. Four stable alias combinations preserved the amount, limit, flags and model tails. In eight extension layouts per boot, four round-tripped exactly and four were deferred. No player inventory or database was migrated.

## Paired auto update on the development branches

The optional public `prepareForDoctor` entry point accepts one detached tier item in a normal Networks boot. It resolves the registered Networks storage, checks both ledger widths against the regular reader, rejects multiple aliases, invalid flags, unresolved Item Mover keys, stacked owners and balances outside the legal range. The caller supplies the model decision. Only a verified candidate can reach the core journal. A missing or older plugin keeps contents protected.

The paired Slimefun Legacy branch `feat/doctor-portable-quantum-84` uses this method only in a one-time `/sf doctor update auto` pass. It checks the full original image, forces its journal, and recomputes the decision on the slot owner before publishing. The addon cannot write a live inventory through this interface.

### Local verification

- Networks base `1892fb654933e82d798b6f0ecc66b764ef1833b9` with preparer blob `61ca3081c5998145952ffc36ff83b9f19a3fa870`. Candidate SHA-256 `0ac410a2e34476fe63bbe2da2a46d5378efdd37e19469602fee8fe05c30722fd`.
- Core base `f9017976f653651406267cc7ad51a50ae6ff2cf1` with the paired branch changes. Candidate SHA-256 `6a9fe7cd002ac2ed0b1d6e435e4dde1b904f36e0d780283f778a59c9fc7210d9`.
- In an isolated Paper 26.4 build 64 server, two non-operator test clients each held a current and a historical portable owner across player and Ender Chest slots. A barrel contained two eligible owners, one unstable owner and ordinary diamonds. The actual auto command updated six eligible items with zero failures. All six original images were verified in the journal. Both clients rejoined after a separate JVM restart and all checked quantities, model lanes, private data and unchanged items passed. The optional guide plugin was absent from this run.

### Remaining limits

This is a test branch. No live AlbionMC migration or production TPS measurement was performed. Placed storage needs separate tests for cache locking, menu slots, saved amount, void and custom capacity fields, both ticker modes, deposits, withdrawals, stale owners and restart recovery. Offline files, nested containers, managed shops, Folia and maintenance-only mode are outside the portable bridge.
