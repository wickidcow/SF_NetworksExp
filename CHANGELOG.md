# Changelog

## 1.0.79 — Exact InfinityExpansion2 storage counts

- Both grid styles show the full reserve plus matching output across all ten IE2 storage tiers, including counts above 2,147,483,647. Pending input stays out of the total.
- Switching Monitors abbreviate a network count only when the label preserves the exact quantity.
- `/networks doctor items` checks registered tiers 7–10 and reports each reserve and its physical buffers separately. Six-tier IE2 builds remain supported.

## 1.0.78 — Networks guide contributors

- Added wickidcow’s player head to Expansion Information in the Slimefun guide. The four existing credits keep their order.
- This is a guide entry. No crafting, block drops or storage data changed.

## 1.0.77 — Networks block drops

- Breaking a Network Bridge, Network Cell, Grid or other affected node now returns the Networks block in survival. Silk Touch is optional. The bridge no longer clears its glass before Slimefun has accepted the break.
- Networks still releases the machine's inventory and clears its runtime cache. Slimefun removes the saved block record and issues the machine drop once. The same fix covers the Smart Pusher, Due Machine and Storage Unit Upgrade Table.
- Quantum Storage and bound drawers keep their existing storage and recovery rules.

## 1.0.76 — Quantum Storage output checks

- `networks doctor items` now checks the physical output in slot 7 even when the reserve is zero. Count reserve and output once each. The display icon adds no stock.
- Read-only scans show up to six distinct item IDs per group. The bulk preview distinguishes empty reserves from replaced caches and explains skipped changes.
- Model updates stop if the new reserve would leave a previously stackable output behind. With Slimefun Legacy #821 or later, Networks also checks the saved display against the live menu before publishing a model change. Older cores retain the final save check.
- The existing `bulk-lore` operation remains separate. Neither a general repair nor an item scan changes Quantum items. This release never rewrites the physical output.

## 1.0.75 — Quantum Storage Doctor

- Both `networks doctor scan` and `networks doctor repair confirm` report loaded Quantum Storage differences. Slimefun Doctor can request the same report.
- Preview historical lore corrections for up to 16 verified stores with `networks doctor repair quantum bulk-lore [world]` or `sf doctor update quantum bulk-lore [world]`. For model corrections use `bulk`. Review skip reasons and each listed count.
- Use a matching Legacy core with database verification. Stop automation, block logins, back up the world and database together and rehearse on a copy. Keep the original output untouched, the input empty and the chunk loaded. Each approved store gets an independent read and save. General repairs cannot approve private inventory writes.
- Use the printed one-use confirmation within 60 seconds. If a write is uncertain, keep access paused and inspect logs before retrying. Restart normally and verify each reserve, output and stacking before reopening.

## 1.0.74 — Crafting compatibility

Check ValhallaMMO ingredients in Enhanced Crafting Table, Magic Workbench, Armor Forge and Ancient Altar recipes. Storage, stacking, withdrawals and exact live-slot checks are unchanged.

The ValhallaMMO checks require the Slimefun Legacy crafting hook developed for v87. Cores without that hook keep the previous ingredient comparison. No Doctor scan or item conversion is required.

## 1.0.73 — Quantum Storage stacking recovery

- Restore stacking for a verified historical lore conversion in one placed Quantum Storage at a time. Require a matching recipe, the original buffered output and Legacy's database checks.
- Refuse uncertain items, busy stores, stale previews and unsupported cores. Leave ordinary scans, bulk model updates and gameplay transfers unchanged.
- Include the 1.0.72 follow-up that verifies physical InfinityExpansion2 deposits before charging Networks.

See the [backup and recovery procedure](docs/releases/1.0.73.md) before using the repair.

## 1.0.72 — storage inspection and Quantum Storage model updates

- Compare loaded Quantum Storage, drawer catalogs and six IE2 tiers with registered items. Report alias conflicts and transfer holds without changing storage.
- Preview one or up to 16 quantum model changes, then recheck each selected store on confirmation. Preserve stock, private metadata and native display lore.
- Reject shared item copies and unexpected mutations during drawer transfers, encoding and rollback. Keep GuGu as the sole upstream Slimefun compatibility check.

See the [operator notes](docs/releases/1.0.72.md) for scope and backup guidance.

## 1.0.71 — bounded bulk Quantum Storage admission

- Introduce opt-in long-quantity admission for large producer batches with one bounded cache mutation and a final synchronization receipt. Preserve existing integer callers, configured void behavior, storage identities and serialized quantities.
- Reject stale, unloaded, pending-removal or mismatched destinations before mutation. Propagate uncertain write failures rather than claiming a clean refusal.
- Add native large-balance restart conservation in a real registered Tier 14 Quantum Storage, including cold-cache initialization, exact item metadata, unrelated inventory contents and the next deposit.
- Qualify MagicExpansion's optional bulk consumer independently; preserve compatibility with older APIs. Prior candidate evidence is not a release receipt, and operation counts are not measured TPS gains.

A distinct version is required for immutable publication. Retain the Java 21 target, strict compatibility and all native gates; require new exact-source and paired validation before release adoption. Existing v1.0.70 stays unchanged.

## 1.0.70 — newer Paper test API compatibility

- Repair the deliberately malformed metadata API test fixture so it still verifies rejection without declaring an incompatible override of Paper 26.3's real `ItemMeta` method. Preserve the production bridge and its refusal to fall back to the legacy reader for an invalid modern return type.
- Add an exact Paper 26.3 build 273 `compileJava`/`compileTestJava` gate alongside the existing build 176 production gate. Continue running the actual MockBukkit tests on the Paper 1.21.11 baseline.
- Give the merged test and CI repair a distinct official source identity for source-pinned addon builds: `SF_Networks1.0.70.jar`. Existing v1.0.69 tags and assets remain immutable.
- Require fresh versioned-source three-core compatibility, Java 21 packaging, strict production compilation, and Purpur/Paper native restart checks. Verify the published source and downloaded raw JAR before fresh paired-storage and canonical bundle validation for Slimefun Legacy v84.

This release changes test compatibility and release metadata; production item handling, IDs, recipes, transfer budgets, saved quantities and persistence formats retain the 1.0.69 implementation. The earlier repair's passing tests do not substitute for this versioned source's release gates. Historical-world acceptance in #122 and matched live profiler evidence in #111 remain open.

## 1.0.69 — metadata compatibility with native identity preservation

- Replace the six Paper 26.3 metadata deprecations through a guarded public API bridge while retaining the Java 21 and Paper 1.21.11 floor. Preserve named fire tags versus equivalent direct sets; failed reads remain visible.
- Retain meaningful legacy and fork map colors, original Item Differenter comparison order, and actual map rendering. Skip only the three inherited modern no-op color defaults; no item, PDC or serialized-data migration.
- Include the post-1.0.68 malformed profiler-token diagnostic redaction without claiming a measured TPS/MSPT improvement.
- Add native map writer/reader/render and exact typed-PDC/count restart evidence alongside positive old-runtime fire import, five named/direct damage-keyset cases, Quantum contents and manager checks. Both baseline and 26.3 builds now reject all deprecation/removal warnings.
- Require fresh exact-source Legacy/United/Gugu, Java 21 packaging, Purpur 1.21.11 and Paper 26.3 builds 176/194, paired IE2 storage/restart, and immutable release verification. Distinct raw artifact: `SF_Networks1.0.69.jar`; existing v1.0.68 assets stay unchanged.

Native fixtures verify the stated behavior on the tested runtimes. They do not establish lossless downgrade of a real world saved by a newer Minecraft version, connected-client rendering, broad Folia transaction safety, or live performance improvement. Keep #122 historical-world acceptance and #111 matched live profiler evidence explicit.

## 1.0.68 — optional integration dependency modernization

- Add the maintained loading notice with original contributor credit.
- Compile against optional RoseStacker 1.5.42 via the exact official Modrinth release; route WorldGuard Core and its library group to EngineHub without changing versions.
- Preserve existing item identities, transfers, recipes and storage formats. No RoseStacker-installed 26.3 runtime claim.
- Require fresh three-core, native storage/restart and immutable publication checks.

## 1.0.67 — historical map metadata comparison safety

- Guard absent map associations and tint values in the read-only Item Differenter before invoking their getters; preserve strict native identity comparison and meaningful mismatch categories.
- Preserve raw historical map bytes, typed persistent metadata and quantity. Native synthetic 1.21.11-to-26.3 handoff exercises both Paper builds 176 and 194 and independent restart phases. The newer runtime may not expose the old tint; this does not establish lossless tint rollback.
- No change to network transfer, storage, machine recipes, registered IDs, player items or persistent formats. No measured TPS/MSPT claim. #122 and #111 remain open.
- Require all exact-revision compatibility, bytecode, native restart and immutable publication gates before distributing this version.

## 1.0.66 — fail-closed Item Differenter residual metadata diagnostics

- Fix read-only Item Differenter GUI reporting `isSimilar: false | eq` when Bukkit's native metadata comparison finds a meaningful unknown item component not covered by the human-readable category list. Display `neq.unclassified-meta` while preserving all existing more specific mismatches.
- Preserve strict typed PDC, registered Slimefun ID, Adventure name/lore, owner, glint, enchantment, model, skull and quantity semantics. There are no changes to actual network insertion, cargo, ItemStack matching, Auto Crafter throughput, machine recipes, saved items, QuickShop or optional migration.
- Add real MockBukkit PLAYER_HEAD regression fixtures with unchanged `serializeAsBytes()`, typed STRING/LONG/BYTE_ARRAY PDC, explicitly different enchantment-glint metadata, original amounts, and unchanged classifications of existing known mismatches. These are synthetic representative identities, not the actual old AlbionMC serialized bytes.
- A separate full exact-head Legacy/United/Gugu, Java 21 distributable, native Paper 26.3 / Purpur 1.21.11 Quantum/drawer/restart and source-provenance CI run must pass before an immutable distinct raw JAR can be released. No claim of increased TPS or MSPT; Networks #111 still needs matched live 400-Auto-Crafter samples. The six Paper26.3 metadata deprecations in #122 remain a distinct parity issue.

## 1.0.65 — accurate historical Adventure name comparison

- Fix the read-only Networks Item Differenter misreporting `eq` for same-Slimefun-ID items with different Adventure display-name component trees; also distinguish explicitly set `ItemMeta.itemName()` presence and values on Paper 1.21.11+.
- Preserve the previous checks for material, PDC typed owner/storage fields, Slimefun ID, custom-model data, lore and other metadata. No change to the actual network/recipe/cargo item matchers or player inventories, and no silent normalization of old items.
- Extend MockBukkit regression checks with real `PLAYER_HEAD` old/new source bytes and typed PDC fixtures; retain production PDC equality, modeling only the MockBukkit copied-PDC limitation in test boundaries.
- Add native Paper two-process registered `SMALL_URANIUM` item-name/display-name identity tests, with byte-exact source snapshots, typed owner `STRING`, ledger `LONG` and binary PDC, and restart deserialization. Actual AlbionMC historical item bytes and QuickShop-Hikari matcher parity remain unproven.
- Include since-1.0.64 native damage-resistance parity and MockBukkit fixtures without changing the legacy production fire-tag matcher. Paper 26.3 deprecations remain documented separately in #122.
- Publish only a distinct verified `SF_Networks1.0.65.jar` from a source-pinned current master commit after strict Java 21 Gradle, Legacy/United/Gugu, native Paper 26.3 build 176/194 and storage/restart conservation, immutable source and SHA-256 release gates. No change to item IDs, blueprints, world data, recipe throughput or existing v1.0.64 assets. No measured Auto Crafter TPS/MSPT improvement is claimed; issue #111 still requires real comparable profiler data.

## 1.0.64 — Source-pinned 4.1.80 compatibility candidate

- Assign the next distinct distributable version to the merged post-1.0.63 Networks source, including restart and item-identity diagnostics that cannot be republished under the immutable v1.0.63 tag.
- Synchronize the Gradle version and CI artifact identities as `SF_Networks1.0.64.jar`; preserve all registered items, recipes, ownership, stored quantities, and the 1.21.11 minimum.
- Release is **blocked** until this exact source passes its build, Paper/Purpur and network/storage native round-trip gates and Slimefun Legacy's canonical 44-addon bundle verification. No migration or prior-asset replacement.

## 1.0.63 — metadata-presence safety and verified Gradle wrapper

- Compare tropical-fish bucket variant metadata only when the relevant component is present; retain distinct absent and present values and the existing item-differentiator policy. Add focused regression coverage for absent variants and mismatching metadata.
- Migrate the verified Gradle wrapper to version 9.8.2 with its official SHA-256, preserving Java 21 distributable output.
- Add fail-closed matched Auto Crafter profiler comparison reports without inferring any measured TPS/MSPT benefit.
- Synchronize the Gradle, compatibility/release workflows, changelog, source verification and new-release documentation for distinct SF_Networks1.0.63.jar. Preserve immutable published v1.0.62 assets.

No saved network item/blueprint IDs, database formats, recipes, transfer rates, quantities, machines or persistent metadata keys change. Exact-source three-core compatibility, native 1.21.11/26.3 restart receipts, Java 21 package identity and paired-addon recovery gates must still pass before merging or publishing. Cross-region Folia behavior and old-world rollback are not certified by this source edit.

## 1.0.62 — exact item conservation and specified-quantity performance

- Explicitly write back successful Networks Cargo/menu merges even when a destination returns detached ItemStack copies. Preserve existing-slot no-callback behavior and prevent duplicate dirty bookkeeping.
- Scan `SPECIFIED_QUANTITY` line-pusher destinations once instead of twice when the configured target needs items. Preserve exact request/withdrawal limits, existing template order and rollback boundaries.
- Add detached-inventory and bounded transfer regression tests; keep storage formats, plugin IDs, recipes, network topology, machine cadence and Java 21 universal compatibility unchanged.
- Gate Legacy, United, Gugu, Paper 26.3 compile, Purpur 1.21.11 and native Paper 26.3 (build 176/194) storage persistence checks before the official v1.0.62 publication.

This version addresses item-conservation correctness. **No measured TPS/MSPT improvement is claimed.** Compare the earlier 400-autocrafter/13-line-pusher Slimefun profiler baseline on like-for-like workloads after updating. Cross-region Folia transaction support remains unverified. Back up databases, worlds and plugin configuration before upgrading.

## 1.0.61 — transfer-ticker overhead reduction

- Remove unnecessary `LAST_TRANSFER_SERVER_TICK` map writes, boxing and server-tick lookups from active Networks transfer machines. On Slimefun Legacy, United and GuGu the BlockTicker registry keeps only the latest BlockTicker for each item.
- Gate all three Slimefun implementations on that registry behavior before packaging. Keep the actual directional/transfer ticker and all existing transport event semantics unchanged.
- Preserve push/grab cadence, target order, templates, quantities, priorities, energy usage, P2P positions, database data, recovery receipts and all 289 Networks item IDs.
- Require Java 21 universal JAR verification, Paper 26.3 compilation, and native Purpur/Paper Quantum Storage conservation and independent-restart tests before publication.
- Do not claim a TPS percentage: fewer bookkeeping operations are not a measured MSPT gain. Folia cross-region Networks transactions remain unsupported.

Networks 1.0.61 requires no data migration and may be installed with Slimefun Legacy 4.1.76 and optional InfinityExpansion2 2.0.15. Back up live server storage before upgrading. Public 1.0.60 artifacts remain unchanged.

## 1.0.60 — coordinated storage and recipe completion

- Verify authoritative Drawer GUI, Quantum and ItemMover endpoints before publishing opposite-side credits or debits; retain exact partial-write and long-balance receipts.
- Preserve durable template/amount recovery and invalid saved balances, including negative and overcapacity records.
- Repair real machine physical-input discovery and full-stack recipe-buffer counting; preserve settings and foreign control-slot items through block breaking.
- Integrate the existing line-transfer performance work with operation-count tests, keeping routing and transfer budgets.
- Coordinate with InfinityExpansion2 2.0.15; preserve all 289 IDs, recipes and Java 21 universal packaging.
- Retain all release gates and documented Folia/forced-crash limitations. See the completion checkpoint for exact acceptance evidence.

## 1.0.59 — recipe buffering and transaction integrity

- Add opt-in Recipe-Aware buffering for Network, More and Best Pushers, with per-machine targets of 1–64 recipe batches and bounded numeric chat settings.
- Reserve space for missing ingredient types before filling multiple batches. Presence must be in a physical input accepted for that item; output/display copies and rejected inputs cannot unlock extra buffering. Discovery checks at most four present types per tick and keeps the existing four-request transfer budget.
- Verify Slimefun menu, player inventory and cursor writes by readback. Compensate only verified uncommitted quantities and hold affected controllers or destinations after ambiguous failures instead of automatically refunding or dropping potentially accepted items.
- Reconcile same-item producer growth during menu deposits, preserving newly generated output in normal and VOID modes. Keep changed-source and failed persistence compensation safeguards active. Use InfinityExpansion2 2.0.14 for its separate Dust Extractor synchronization fix.
- Preserve all 289 registered Slimefun item IDs, recipes, storage formats, routing preferences and Java 21 universal JAR compatibility.
- Gate publication on Legacy/United/Gugu compatibility, the strict universal build, Purpur 1.21.11 probes, Paper 26.3 source compilation and native Paper builds 176/194, including independent JVM Quantum Storage restart checks. Publish the exact tested JAR as `SF_Networks1.0.59.jar`; existing release assets are never replaced.

The checks cover the exercised transfer and persistence paths. They do not establish server-wide TPS gains or certify every third-party storage adapter. Large recipes whose remaining inputs cannot be verified within the bounded discovery budget retain a conservative one-batch cap until verified.

## 1.0.59-rc2 — combined transaction and recipe-balancing staging (not published)

- Preserve rc1's Recipe-Aware per-machine 1–64 batch buffering, verified Slimefun menu insertion, and network-to-cursor/player-inventory readback safeguards.
- Prevent ambiguous source-network rollback attempts from silently world-dropping potentially accepted items. Quarantine all accessors of the affected network controller/root and report incidents in Networks Doctor. Controller rebuilds do not automatically clear these holds.
- In opt-in multi-template Recipe-Aware mode, limit represented ingredients to one recipe batch while another template type is absent from the target menu. Maintain the target machine's authoritative input slots.
- Extend regression tests for write-then-throw source refunds, ongoing safety holds and missing-ingredient fairness.
- Independently run the exact rc2 JAR and the same Slimefun Legacy core against SHA-256-pinned Paper 26.3 build 194; verify native manager behavior and Quantum persistence across clean JVM restarts.
- Preserve existing 289 Slimefun IDs, recipes, saved data formats, input/output routing rules and Java 21 bytecode.
- Give this combined candidate a unique `SF_Networks1.0.59-rc2.jar` identity and disable automatic release publication for -rc builds.

**Draft only.** Exact native Paper/Purpur CI plus representative IE2, Supreme/shared-slot crafting and /sf tick top comparison remain release gates. The public stable release remains 1.0.58.

## 1.0.59-rc1 — development staging candidate (not published)

- Combine the recipe-aware Network, More and Best Pusher template buffering and per-machine 1–64 batch targets with bounded, numeric-only chat settings.
- Verify destination menu additions after insertion callbacks, partial writes or exceptions; compensate only the provably uncommitted remainder. Quarantine destinations with unverifiable writes or persistence failures and report affected machines in Networks Doctor.
- Use observed player cursor and inventory contents to reconcile successful, rejected and partially committed network withdrawals; preserve existing item identities and historical partial-stack/empty-slot order.
- Preserve the separate InfinityExpansion2 2.0.14 HopperMachine synchronization fix; source-change detection and compensation remain active for other asynchronous producers.
- Preserve all 289 registered Slimefun item IDs, recipes, saved-world/database layout, Quantum behavior, routing preferences, transfer limits and Java 21 bytecode.
- Label the test JAR `SF_Networks1.0.59-rc1.jar` so it cannot be mistaken for the public 1.0.58 asset. Publishing from the RC workflow is explicitly disabled even for manual and tag triggers.

**Not a stable release:** CI success does not certify all third-party storage adapters, ambiguous rollback compensation, network-to-network transfer atomicity, live recipe-batch fairness or AlbionMC server TPS. Validate Paper 26.3, IE2 machines and busy Pushers on a copied server before requesting release.

## 1.0.58 — vanilla inventory transaction integrity (release candidate)

- Harden ordinary Network Vanilla Pusher inventory commits with detached destination snapshots plus a live pusher-source-slot guard. Destination callbacks can no longer commit against a stale source ItemStack reference; external source replacements are preserved and the destination is rolled back.
- Retain the 1.0.57 furnace/brewing special-slot transaction safety, including immutable expected snapshots, exact readback, rollback verification, and conservative anti-duplication fallback.
- Harden Network Vanilla Grabber source removal as a two-sided transaction. Exact destination readback precedes source removal, source replacements are never overwritten, and failed removals roll the destination back.
- If grabber source removal applied but its immediate readback failed, a readable partial destination rollback now restores the exact complementary source remainder instead of silently losing items.
- Preserve the 1.0.57 changed-source diagnostics: compensated menu conflicts identify machine ID, slot, change category, and before/after item identity/count without exposing display names, lore, or PDC payloads.
- No routing order, transfer rates, item/research IDs, recipes, storage formats, Quantum routing policy, default line budgets, permissions, or WildChests behavior changes.

## 1.0.57 — controller integrity, craft atomicity and transfer hot-path follow-up (release candidate)

- Resolve invalid multi-controller topologies deterministically. Preserve an established controller when exactly one side already owns a published root; otherwise use a stable block-coordinate tie-break. Revalidate both controllers and their loaded connection before delayed destructive cleanup.
- Prevent manual shaped crafting from consuming inputs before cancellable craft events complete. Fail shapeless crafts immediately when ingredients are missing and avoid mutating the requirement map while iterating it.
- Batch Auto Crafter availability checks into one read-only traversal of the same storage classes used by the existing single-item probe, while retaining historical withdrawal order and rollback behavior.
- Reuse the push-resolved target menus for the paired grab phase on customized unlimited/full-distance Expansion line transfers. Default 8/12 target budgets are unchanged.
- Harden the two-process Quantum restart test against delayed Paper entity registration with a bounded per-tick wait; exact quantity, metadata, persistence and break checks remain strict.
- Prevent ordinary default-branch builds from clobbering an already-published version. A newly bumped version may publish once after its combined validation succeeds.

No item IDs, recipes, saved-storage serialization, Quantum routing order, empty-Quantum assignment policy, default transfer budgets or normal controller limits change. The Infinity Dust Extractor changed-source trigger is addressed separately in InfinityExpansion2 by synchronizing its HopperMachine producer transaction; Networks retains its 1.0.56 source-snapshot and compensation safeguards regardless.

## 1.0.56 — guarded VOID cleanup and exact menu snapshots

- Prevent directional VOID grabbers from clearing source slots after rejected or failed menu deposits. Keep intentional remainder disposal inside the checked source-commit boundary instead of a second unconditional clear.
- Preserve changed sources after compensation and stop the current menu pass on failure. After a partial offer exception, reconcile accepted items without voiding the unaccepted remainder.
- Verify detached menu-source snapshots before network acceptance. Preserve existing metadata when an addon clone rebuilds model data, and reject copies that cannot retain the full item identity. Keep the strict post-deposit guard.
- Retain clean successful VOID overflow behavior and existing ordinary integer-returning transfer APIs.
- Include 30 VOID regression cases and 14 snapshot cases for changed identity/quantity/metadata, partial acceptance, failure handling and rebuilding/aliasing clones.
- Synchronize build, both workflows and explicit release-version contract to SF_Networks1.0.56.jar. The published 1.0.55 asset must remain unchanged.

No item IDs, recipes, storage formats, saved data, routing priorities or Minecraft 1.21.11+ baseline change. The snapshot follow-up addresses a plausible cause of the Infinity Dust Extractor warning, not a reproduced trigger on the installed server. Fresh checks for this exact versioned candidate and explicit merge/publication approval remain required. This does not certify all third-party integrations or recover historically lost items.

## 1.0.55 — source self-routing safeguard (candidate, not published)

- Stop directional line grabbers from depositing a detached input stack back into that input's own storage block when the same block is also a network cell, greedy block, barrel, drawer, or cargo storage destination.
- Exclude only the matching physical block (world and block X/Y/Z) and continue normal transfer routing to all other eligible destinations; yaw and pitch do not affect identity.
- Keep 1.0.54's strict precommit comparison of item identity, metadata, and count and retain compensation for genuine third-party source changes. The original warning remains for conflicts unrelated to self-routing.
- Add focused barrel/cell transfer regressions and source-contract documentation. No network IDs, persistent storage formats, item metadata, recipes, priorities, or existing 1.21.11+ compatibility floor change.

A production fix is not proven until the affected network root at x=-5278, z=-5513 is inspected, item amounts and PDC metadata are conserved on a copied server, and restart persistence is checked. The versioned candidate must complete its **own** CI; do not substitute an older 1.0.54 artifact.


## 1.0.54 — release candidate (not published)

### Item source commit integrity
- Check the source inventory stack's complete identity (including its persistent metadata) and quantity immediately before committing an already accepted network deposit.
- If a menu, inventory, player cursor, selected hotbar slot or direct stack reference changed while the detached network offer was processed, do not overwrite it. Compensate accepted items using the existing transfer audit and source-network recovery path.
- After an input setter fails, restore only if the source still matches the original or the expected partial remainder. Avoid restoring an unrelated replacement from another plugin or event.
- Add regression coverage for source changes, custom PDC identity, an in-place amount mutation, and setter failures that replace the source.
- Reject nonpositive/malformed Fluffy Barrel withdrawal requests before the live menu consumption helper can run; use overflow-safe remaining-amount arithmetic. Preserve normal positive withdrawals and metadata.
- Keep network storage IDs, persistence formats, recipes, transfer priorities and the supported 1.21.11+ floor unchanged.

This candidate requires a staging-server item-conservation check, old-world restart tests, and a separately verified 1.0.54 JAR before release. It does not claim to prevent every concurrency or crash-induced duplication scenario.

## 1.0.53

### Network transfer and storage integrity
- Reconcile partially accepted network deposits after storage failures, including exceptions during transfers. Preserve the remaining source items and existing source-commit compensation behavior.
- Validate the live item identity before Quantum Storage withdrawals and ensure network barrel results match their requests, including cached access history.
- Serialize Quantum Storage reassignment, input, output and rollback operations under each storage's own cache monitor. Avoid a network-wide lock so independent storages can continue operating.
- Prevent a removed Quantum Storage cache from being republished by an already-queued ticker; recover persisted contents when breaking a storage before its first post-restart tick.
- Make Quick Insert and Extract use the live accepted or withdrawn quantity instead of stale count snapshots, preserving custom item metadata and intentional Void Excess behavior.

### Regression and compatibility coverage
- Combine the independent deposit, identity and concurrency regressions for networks, drawers and Quantum Storages, including controlled tick/break order tests.
- Preserve all 289 item IDs, existing menus, recipes, persistent storage formats, and other installed addon compatibility contracts.
- Retain Java 21 output and the Minecraft 1.21.11 baseline while checking source compilation separately against the Java 25-based Paper 26.3 API. New Paper API deprecations are reported without blocking this supplemental source smoke test.
- Harden the pinned Purpur 1.21.11 native test against slow Mojang downloads, without relaxing artifact checksum verification.

This release hardens known code paths but does not claim that every third-party storage integration or crash/restart scenario is duplication-proof. Validate on a staging server and take a storage backup before production deployment.

## 1.0.52

- Extend the 1.0.51 Crafter Manager display fix to Quantum Manager, Drawer Manager, both Item Flow Viewer screens, and the optional Linker Grid display. Normalize finished icons before the native inventory write so nested Slimefun/Dough wrappers cannot crash those screens.
- Preserve storage identities, stored counts, source metadata, custom icons/names, pinned flags, and click handlers. No storage, crafting, transfer, recipe, or item-ID changes.
- Extend the native Purpur regression to all three managers and related viewer/preview paths, including unchanged Quantum and drawer previews and the optional Quantum world display. The Linker test covers rendering without installing the third-party LogiTech integration.

## 1.0.51

- Fix the Crafter Manager display tick on Paper/Purpur when an output or custom icon wraps a SlimefunItemStack inside Dough's CustomItemStack. Normalize the completed display icon before writing it to the menu.
- Preserve output counts, item metadata, click handlers and source items. Add a real Purpur 1.21.11 build 2568 regression using the actual manager and CraftInventory.

## 1.0.50

### Stored-item visibility and drawer discovery
- Includes FluffyMachines barrel output stacks in network item totals, keeping output-only contents visible after the internal reserve reaches zero.
- Resolves a valid item from real outputs when older Fluffy builds clear their registration display at zero reserve, without treating display icons or input buffers as stored output.
- Uses long totals for Fluffy reserve plus output contents and preserves the existing output-slot withdrawal path and refill timing.
- Makes Drawer Manager discovery use all six adjacent faces of standard Network Monitors, while retaining the selected face for input-only and output-only variants and deduplicating shared storage targets.
- Adds regression coverage for buffered item visibility, quantity conservation, metadata preservation, and monitor-backed drawer discovery.
- Preserves saved storage data, item IDs, recipes, automatic item-assignment rules, and transport priorities.

## 1.0.49

### Database queue reliability and diagnostic performance
- Keeps accepted database work pending throughout worker handoff, execution, and callback completion so drain checks cannot report completion early.
- Makes pending-task checks constant-time, removing repeated scans of large database backlogs for the internal shutdown marker.
- Counts only work actually removed during cancellation while preserving the count owned by an executing worker.
- Adds controlled concurrency regressions for handoff, callback completion, cancellation, concurrent submissions, and rejected work.
- Preserves database ordering, stored contents, item IDs, recipes, machine throughput, and public queue APIs.

## 1.0.48

### Network Cargo Storage compatibility and Purpur menu safety
- Adds transactional virtual Cargo transport for Network Cargo Storage Units without exposing their GUI display slots as real inventory storage.
- Supports direct Slimefun Cargo insert/withdraw through Slimefun Legacy 4.1.69's virtual-storage transport hook, with filter, rollback, Content Lock, Void Excess, and per-type capacity behavior preserved.
- Bridges Networks Expansion Transfer/Line Transfer and whitelisted grabbers directly to drawer storage while keeping monitor-attached no-auto-assign behavior unchanged.
- Fixes Purpur/Paper 1.21.11 `SlimefunItemStack -> CraftItemStack` ClassCastException when a drawer renders stored Slimefun items or refreshes its Quantum Storage slot.
- Sanitizes only live menu preview stacks; stored item payloads, IDs, database contents, recipes, storage identities, quantities, routing priorities, and existing world data are unchanged.
- Revalidates the universal Java 21 JAR against finalized Slimefun Legacy 4.1.69 source plus current Slimefun United and Gugu compatibility targets.

## 1.0.47

### Grid selection correctness
- Includes the last supported sort mode when cycling forward: addon, reverse quantity, and quantity sorting are no longer skipped for their respective mode limits.
- Refreshes the derived grid view immediately when its filter or sorting choice changes, while retaining cached results for identical choices and ordinary paging.
- Avoids allocating an enum array on backward sorting wraps without changing backward results.
- Adds 17 permanent regression tests; preserves item IDs, stored quantities, recipes, machine rates, transfer priorities and quantum-storage category order.
- Retains test reports alongside the raw installable JAR build.

## 1.0.46

### Machine ticking and transport performance

- Reuses confirmed missing-source results and item requests within one multi-target push pass; limiter denials and zero-quantity requests never become network-wide missing-item results.
- Stops ordinary and specified-quantity grab scans when the existing input limiter activates, avoiding remaining inventory reads and stack clones. VOID mode retains its intentional discard behavior.
- Skips grab-slot discovery for the three push-only transport modes, without changing line traversal, cursor rotation, power charges, or configured tick intervals.
- Keeps line templates array-backed, allocates no template arrays for empty transfer machines, avoids cursor-index arrays for ordinary transfers, and avoids push-memo overhead for single-target transfers.
- Reduces controller discovery allocations, repeated chunk checks, and redundant registry updates; Doctor reports topology rebuild timing and push-memo counters.
- Keeps the public debug-subscription map authoritative, removes empty watcher entries, and skips feedback work when nobody is subscribed. This avoids stale subscriptions from a separate reverse index.
- Adds behavioral regression coverage for transfer limits, limiter recovery, partial progress, VOID mode, and pass-local source misses. Item IDs, recipes, storage formats, routing order, and machine throughput remain unchanged.

## 1.0.45

### Cross-core API hardening and deprecation cleanup
- Completes the current Slimefun Legacy deprecation pass and makes Legacy deprecation/removal warnings release-blocking with `-Werror`, while United/Gugu compatibility-only warnings remain non-blocking.
- Replaces deprecated Networks storage snapshots with the maintained copy/direct-view APIs, including Drawer Manager and Networks Drawer paths, while preserving stored item order and persistence behavior.
- Modernizes remaining ItemMeta display/lore paths to Adventure-backed components across manager screens, directional controls, item-flow views, drawer binding, blueprint migration, and shared icon/theme helpers.
- Replaces deprecated Research cost access with `getLevelCost()`, removes the unused `HIDE_ADDITIONAL_TOOLTIP` compatibility wrapper, and narrows broad deprecation suppressions to documented cross-core API boundaries.
- Keeps the public Bungee `ChatColor` Theme getter as an explicit compatibility boundary so existing addons are not broken by a maintenance release.
- Pins maintained JEG 2.1.67 by SHA-256 in CI, retries transient GitHub release-download failures, validates the JAR/API class before compilation, and still supports the canonical dependency path for local builds.
- Reuses the exact Slimefun Legacy core JAR that passed the compatibility matrix for final release packaging, eliminating moving-branch drift and the duplicate Legacy rebuild.
- Verifies the same universal Java 21 JAR against current Slimefun Legacy, Slimefun United, and Slimefun Gugu exact-core builds.
- Preserves existing item IDs, recipes, storage formats, network routing, transfer quantities, quantum ordering, and world data.

## 1.0.44

### Item Differenter API modernization
- Replaces deprecated fire-resistance checks with the current damage-resistance API and the fire damage-type tag.
- Replaces deprecated integer custom-model-data checks with full CustomModelDataComponent comparison across floats, flags, strings, and colors.
- Removes the unreachable pre-1.20.5 PotionData fallback and compares current PotionType data directly.
- Removes obsolete 1.20.5/1.21 version gates from ItemDifferenter because Networks' supported Minecraft floor is 1.21.11.
- Preserves Item Differenter result keys and Slimefun/PDC/enchantment/lore/meta comparison behavior.

## 1.0.43

### Line-transfer budget migration
- Corrects the shipped normal Line Transfer budgets so the 1.0.37 performance defaults actually take effect: normal bidirectional Line Transfer and PLUS process 8 targets per pass, while their Grabber variants process 12.
- Migrates existing stock `2.1.112-legacy-1.0` configs only when those four keys still contain the old bundled value of 16.
- Preserves administrator-tuned values that differ from the old stock value.
- Advances the config marker to `2.1.112-legacy-1.1` so the migration runs once.
- Keeps line cursor rotation, transfer quantities, tick cadence, power rules, and persistence behavior unchanged.

## 1.0.42

### Brewing inventory API cleanup
- Removes the obsolete pre-1.20.5 PotionData fallback from VanillaInventoryWrapper.
- Uses PotionMeta#getBasePotionType() directly, matching Networks' supported Minecraft floor of 1.21.11+.
- Removes the now-unused MinecraftVersion branch and PotionData import from this hot inventory wrapper.
- Adds a regression guard so the removal-marked potion API cannot return.

## 1.0.41

### Server-scale transport and grid cleanup
- Reuses the existing NetworkRoot transport-miss limiter to skip importer, exporter, grabber, Advanced Import, and Advanced Export work that cannot succeed while an accessor is already limited.
- Preserves the historical limiter threshold and recovery timing; no new cooldown, tick delay, slot order, quantity limit, or transfer rule is introduced.
- Stops long occupied-slot and template scans as soon as an attempted transfer activates the existing limiter.
- Preserves empty-import and empty-template feedback semantics.
- Removes Network Grid and Network Crafting Grid cache entries when their blocks are broken, while still invoking the shared NetworkObject break lifecycle.
- Adds source-contract guards for all five limiter short-circuits and both grid-cache cleanup paths.

## 1.0.40

### AutoCrafter ingredient metadata cache
- Reuses one resolved ItemStack metadata cache per aggregated blueprint ingredient across AutoCrafter ticks.
- Adds an allocation-light NetworkRoot availability probe that accepts an existing ItemStackCache and requested amount.
- Creates withdrawal ItemRequests from the same resolved cache while preserving the existing complete-recipe preflight, withdrawal order, rollback safety, power cost, and throughput.
- Keeps the current successful-craft optimization that reuses each ItemRequest for the withdrawal phase.
- Adds regression guards for the cached-template path across Legacy, United, and Gugu builds.

## 1.0.39

### Paper 26.3 API modernization
- Replaced all deprecated-for-removal `StorageCacheUtils.getSfItem(Location)` calls with `getSlimefunItem(Location)` across Networks, including integrations, listeners, admin tools, diagnostics, and network controls.
- Replaced the deprecated `BlockStorage.getInventory` break-handler lookup with the equivalent cached block-data menu path without force-loading data.
- Migrated manual-crafter and network power reads/removals to the long-capacity Slimefun energy API shared by Legacy, United, and Gugu.
- Modernized Network Monitor, directional controls, localization action bars, and selected ItemMeta display/lore paths to Adventure-backed APIs while preserving legacy color rendering.
- Added cross-core source-contract guards for the storage API migration and Adventure text bridge without adding a Gugu-specific test dependency.
- Preserved existing network routing, topology, item IDs, recipes, persistence formats, transfer quantities, and storage behavior.
- Left ItemDifferenter's version-sensitive custom-model-data, fire-resistant, and map component comparisons for a separate compatibility-focused pass.

## 1.0.38

### Bidirectional line-transfer traversal reuse
- Reuses the validated push traversal for the grab phase only when both phases run in the same tick and their line cursors are aligned.
- Keeps the shared target list strictly tick-local; no BlockMenu or inventory references are retained across ticks.
- Falls back to the existing independent scan whenever cadence, cursor position, transfer type, or line state does not qualify for safe reuse.
- Preserves push-then-grab ordering, target budgets, transfer quantities, power cost, cursor rotation, and vanilla/push-only/grab-only behavior.
- Adds a regression guard so the optimization cannot silently become a persistent cross-tick menu cache.

## 1.0.37

### Line-transfer performance
- Reduced the default work budget for normal Line Transfer from 16 targets per pass to 8, matching the proven Advanced Line Transfer budget.
- Reduced normal Line Transfer Grabber from 16 targets per pass to 12.
- Fixed budgeted line traversal so resumed passes jump directly to their saved cursor instead of re-scanning every already-processed block from the line origin.
- Preserved contiguous-line behavior by revalidating the full prefix again when the cursor wraps to the start of the next cycle.

### Quantum Storage upgrade migration
- Existing English language files now migrate the old stock Quantum Storage names to the corrected visible tier sequence 0 through 14.
- Historical internal Slimefun IDs, capacity progression, upgrade recipes, placed blocks, and saved Quantum Storage data remain unchanged.
- Custom administrator-edited Quantum Storage names are preserved; only exact legacy stock names are replaced.
- Added regression coverage for both the stock-name migration and custom-name preservation.

## 1.0.36

### Quantum Storage tier names
- Fixed the player-facing Quantum Storage tier numbers so the capacity progression displays as 0 through 14 in order.
- Preserved the historical internal Slimefun IDs used by existing worlds, placed blocks, recipes, and saved storage data.
- Added a regression test that locks the legacy-ID-to-visible-tier mapping so registration order cannot leak back into Guide, SlimeHUD, item, or block GUI names.

## 1.0.35

### Sleeping blueprint-less Auto Crafters
- Auto Crafters with no blueprint now take a minimal idle path instead of entering network/crafting preflight every Slimefun tick.
- Dormant crafters remain registered as network nodes so removing a blueprint cannot break topology or disconnect machines behind them.
- Normal Auto Crafters with a buffered output still get a final transfer opportunity; Withholding Auto Crafters retain their output as before.
- Active crafters keep the existing adaptive idle backoff, recipe batching, power usage, and ingredient safety behavior unchanged.
- Updated the compatibility source contract so CI guards the topology-preserving sleep path.

## 1.0.30

### Network Monitor auto-connect
- Removed storage-direction selection from the standard Network Monitor GUI.
- The standard Network Monitor now automatically exposes supported storage touching any of its six faces.
- Multiple supported storage blocks may be exposed by one Monitor when they touch different sides.
- Input-only and output-only Monitor variants remain directional so their one-way routing stays explicit.
- Existing manually assigned Quantum Storage behavior is unchanged; empty Quantum Storage still never auto-assigns an item type.
- The topology inspector keeps all 36 machine-list slots plus Refresh/summary/filter controls without directional selectors.

## 1.0.29

### Classic Networks storage routing
- Restored the original Networks withdrawal priority: **Network Cells → crafter outputs → Greedy storage → exposed deep storage**.
- Network Cells remain normal loose network storage; they are not forced into an overflow-only role.
- Grid deposits keep the original behavior: matching deep storage exposed by a Network Monitor can accept items before Cells.
- Network Pushers remain the active transfer path for moving configured items from the network into an adjacent Slimefun machine or assigned Quantum Storage.
- Quantum Storage remains manually assigned and never auto-binds itself from a Grid/network deposit.
- Added in-game Monitor/Pusher/Quantum Storage guidance and verification so classic routing cannot silently drift again.

## 1.0.28

### Manual Quantum Storage routing
- Keeps the correction from PR #32: empty/unassigned Network Quantum Storage is **not** auto-bound by Grid or network deposits. Players still explicitly assign its item type.
- Matching assigned Quantum Storage continues to receive items before Network Cells; if it fills, only the remaining amount can fall through to Cells.
- Fixed a live-cache edge case found during review: if a Quantum Storage was manually assigned after the root had already cached its storage identity, the cached identity could still contain the old null item template and reject deposits until a network rebuild.
- Network-backed Quantum Storage matching now checks the live `QuantumCache`, so a newly manually assigned storage starts receiving matching items immediately without requiring Refresh/rebuild.
- Unassigned Quantum Storage remains ignored by ordinary network routing.

## 1.0.27

### Network Monitor GUI direction fix
- Fixed the Network Monitor's six inherited directional selectors overwriting machine entries in the topology inspector.
- The entire upper four rows (36 slots) now belong exclusively to the machine overview/detail list.
- The Monitor keeps its original adjacent-storage behavior, but direction is configured through one **Storage Direction** hopper button in the bottom toolbar.
- Click the Storage Direction button to cycle North → East → South → West → Up → Down. Shift-click opens the currently selected adjacent target.
- The toolbar shows the current direction and adjacent target when loaded, while keeping unloaded neighboring chunks untouched.
- Other directional Networks machines keep their existing six-direction GUI unchanged.

## 1.0.26

### Network Monitor individual-node inspector
- Clicking a grouped machine type in the Network Monitor now opens a paginated list of every individual node in that group.
- Each node entry shows its world, exact block coordinates, Networks node type, Slimefun item ID when known, and current Active/Inactive state.
- Inactive entries now report the concrete reason when possible: unloaded chunk, missing runtime node, unassigned node, wrong root, missing Slimefun block data, pending removal, unresolved item, missing item ID, or ID mismatch.
- Detail pages list inactive nodes first so network-reading problems are immediately visible.
- Added a click-to-cycle **All / Active / Inactive** filter while viewing a machine type.
- Clicking an individual loaded node highlights that exact block with player-only particles for a configurable duration. Cross-world, unloaded, or very distant nodes fall back to exact coordinates instead of force-loading chunks.
- Added `features.network-monitor-inspector.highlight-connected-nodes` and `highlight-seconds` (default 10, clamped to 1-30 seconds).
- Refresh remains available from both overview and detail pages and still performs a real controller topology rediscovery before rebuilding the snapshot.

## 1.0.25

### Network Controller placement safety
- Fixed a controller duplication path when a player attempted to place a second Network Controller onto an already-controlled network.
- Controller/network merge conflicts are now rejected during the held item's right-click phase, before Slimefun creates persistent block data for the attempted placement.
- Retained a BlockPlaceEvent fallback for unusual placement paths, but that fallback now explicitly removes the just-created runtime/database block state before cancelling. This prevents a later placement from seeing a ghost Slimefun controller and dropping an extra controller item.
- Ordinary Network nodes still use the BlockPlaceEvent merge guard, now with explicit ghost-state cleanup when such a merge is rejected.

### Network Controller interaction
- Right-clicking a Network Controller with an empty hand now shows a compact status readout instead of doing nothing.
- The readout shows current node count/capacity and whether the controller is online or overburdened, then points players to the Network Monitor for the full machine list, Active/Inactive counts, and Refresh.
- Held Networks tools keep priority, so Network Probe/Crayon-style item interactions are not replaced by the controller status click.

## 1.0.24

### Network Monitor topology inspector
- The classic **Network Monitor** now doubles as a read-only Networks topology inspector while preserving its six storage-facing controls and adjacent-inventory behavior.
- The monitor lists every machine type present in the controller's current `NetworkRoot`, grouped by actual Slimefun item rather than only by broad node category.
- Hovering a machine icon shows **Total connected**, **Active**, and **Inactive** counts. Active means the node is loaded, resolved to its Slimefun item, and currently assigned to this root; inactive means the root snapshot contains it but the runtime block is not fully resolved.
- Added page controls for networks with more machine types than fit on one screen.
- Added a summary panel showing total nodes versus controller capacity, active/inactive totals, machine-type count, page number, and overburdened state.
- Added a **Refresh Network** button. Refresh marks the owning controller topology dirty, waits for controller rediscovery, then rebuilds the monitor list from the new root instead of merely repainting stale GUI data.
- The inspector never scans outward itself and never force-loads chunks; it reads the controller's authoritative runtime topology.
- Added `features.network-monitor-inspector.enabled` (default `true`) so servers can disable the inspector without changing the historical Network Monitor item or world data.

## 1.0.23

### Advanced Auto Crafter functionality
- Restored the original stacked-blueprint contract in the English guide text: Advanced Auto Crafters use the number of identical encoded blueprints in their blueprint slot as the requested batch size.
- A 64-blueprint stack can therefore execute up to 64 recipe crafts in one operation when the recipe output stacks to 64 and enough ingredients are available.
- Fixed large-output recipes so a stacked blueprint no longer fails merely because `recipe output × blueprint count` exceeds one stack. The crafter now clamps the batch to the remaining legal output-stack capacity (for example, a 4-item recipe with 64 blueprints performs 16 crafts and produces 64 items).
- Withholding variants use the same batching rule while continuing to keep one output stack locally available to Networks/Cargo.
- The Recipe Encoder control now documents Click = 1 blueprint and Shift-click = up to 64 identical encoded blueprints.
- Auto Crafters now use reason-aware idle retry delays: missing/broken blueprint states back off longer until player intervention, while transient states such as missing power, missing ingredients, output pressure, or a temporarily missing network retry on the shorter interval. Opening/clicking the crafter or inserting a blueprint through the Crafter Manager clears the runtime delay immediately.

### Line-transfer performance
- Extended the rotating target-work budget to the other line families visible in live profiling: normal Line Transfer, normal Line Transfer Grabber, and Advanced Line Transfer Grabber, including PLUS variants.
- Defaults are 16 targets/pass for normal Line Transfer/Grabber and 12 targets/pass for Advanced Line Transfer Grabber. The existing bidirectional Advanced Line Transfer remains at 8.
- `max-targets-per-tick: 0` still restores historical unlimited-per-pass behavior.

## 1.0.22

### Advanced Line Transfer performance
- Added a rotating per-pass target budget for the bidirectional `NTW_EXPANSION_ADVANCED_LINE_TRANSFER` family, defaulting to 8 targets per push pass and 8 per grab pass. Long 32/64-block lines now spread expensive target work across ticks while preserving contiguous-line stop semantics.
- Added `max-targets-per-tick` under the normal and PLUS Advanced Line Transfer config sections. Set it to `0` to restore the historical unlimited per-tick scan.
- Removed the redundant pre-scan before line and vanilla grab operations, so target transport slots are no longer enumerated twice before a grab.
- Reworked transport-slot sanitation to avoid stream/distinct allocation on the hot cargo path when presets already return valid unique slot lists.
- Preserved the existing duplicate-ticker coalescing, transfer modes, power charging, item safety/rollback behavior, and 3,456 maximum advanced transfer amount.

## 2.1.112-Legacy-1.0

### Universal compatibility and preserved world contract
- Promoted the maintained fork to the first 1.0 Legacy release.
- Kept Slimefun Legacy primary while requiring successful United and Gugu compile/test gates before artifact upload.
- Preserved the `Networks` plugin identity, guide organization, all 288 item IDs, recipes, namespaces, placed blocks, and `CargoStorageUnits.db` schema/path.
- Updated the flat artifact to `Networks-Legacy-2.1.112-1.0.jar`.

### Transaction and integration safety
- Added lock-free transfer audit counters for withdrawals, deposits, rollbacks, compensation, safety drops, and failures.
- Added compensating network withdrawals when a source inventory/menu/cursor commit fails after a deposit was accepted.
- Added Control X compensation when a cut block deposit succeeds but block removal fails or cannot be verified.
- Added a fail-soft internal storage adapter registry and moved Infinity Expansion 2 through that contract.
- Retained official and relocated/unofficial IE2 storage discovery, empty-unit deposits, slot-based withdrawals, matching, capacity reporting, and nested-unit rejection.
- Hotfix: changed IE2 discovery to lazy item-instance discovery so preview/unofficial builds are not disabled merely because their `StorageUnit` class cannot be loaded externally by name during Networks startup.
- Hotfix: made IE2 cache reflection optional with a read-only `stored_amount` persistence fallback; all writes still flow through IE2 menu slots.

### Drawer database durability
- Added bounded startup backups for `CargoStorageUnits.db` plus WAL/SHM sidecars.
- Added startup `PRAGMA quick_check` validation with fail-closed corruption handling.
- Replaced per-row delayed amount writes with one transactional absolute-value snapshot.
- Added durable atomic `CargoStorageUnits.recovery.tsv` write-ahead journaling with forced writes and idempotent replay.
- Added shutdown checkpointing for still-unsubmitted drawer amounts.
- Added database queue telemetry for scheduled, completed, failed, rejected, and cancelled tasks.

### Diagnostics and qualification
- Expanded Networks Doctor with storage-adapter, database-integrity, backup, recovery-journal, queue, and transfer-safety details.
- Added regression tests for the recovery journal, backup manager, queue lifecycle, and transfer audit.
- Retained controller circuit breakers, atomic node registration, bounded rotating Doctor scans, and chunk unload/reload cleanup.

## 2.1.112-Legacy-Alpha5

### Controller fault containment
- Added a configurable per-controller rebuild circuit breaker with exponential cooldowns.
- Removed failed partial runtime trees immediately and cleared failure state after successful recovery.
- Added compact failure diagnostics without retaining throwable instances.
- Added regression tests for thresholds, cooldown backoff, recovery, and bounded failure descriptions.

### Node and chunk lifecycle
- Replaced unconditional node registration with atomic same-type duplicate and node-type conflict handling.
- Clears assignments belonging to replaced roots without unregistering valid loaded blocks.
- Discards controller runtime trees before chunk registry unload and reruns controller first-tick initialization after reload.
- Added Doctor counters for controller failures, quarantines, circuit trips, duplicate registrations, and type conflicts.

### Compatibility and preservation
- Kept Slimefun Legacy primary with required United and Gugu build gates.
- Retained Alpha 4 Infinity Expansion 2 storage-unit support.
- Preserved all 288 item IDs, guide organization, recipes, database paths, plugin identity, and world records.
- Updated the flat GitHub artifact to `Networks-Legacy-2.1.112-Alpha5.jar`.

## 2.1.112-Legacy-Alpha4

### Infinity Expansion 2
- Added a reflection-backed adapter for every IE2 item implemented through its shared `StorageUnit` class.
- Added input and output routing through IE2's real menu transport slots.
- Added read-only cache discovery for the stored item, amount, and capacity.
- Added empty-unit first-item deposits while preventing nested IE2 storage units.
- Kept IE2 optional and fail-soft; no IE2 classes are bundled into the universal JAR.

### Diagnostics and compatibility
- Replaced ambiguous `inactive` integration results with `active`, `not-installed`, `detected`, `incompatible`, or `failed`, including detected plugin versions.
- Kept Slimefun Legacy primary while retaining required United and Gugu build gates.
- Preserved all 288 item IDs, guide organization, recipes, database paths, and world data.
- Updated the flat GitHub artifact to `Networks-Legacy-2.1.112-Alpha4.jar`.

## 2.1.112-Legacy-Alpha3

### Release-gated three-core compatibility

- Makes Slimefun Legacy, Slimefun United, and Slimefun Gugu required compile/test gates for the universal release.
- Keeps Slimefun Legacy as the primary compiler and release-blocking runtime target.
- Builds the final universal artifact only after all three exact-core jobs succeed.
- Records the exact Slimefun Legacy commit used to compile the release artifact.
- Adds universal-JAR validation for plugin identity, version, 288 preserved item IDs, and accidental bundled core/optional API classes.

### Runtime core detection

- Adds a Legacy Doctor marker fallback, United command-alias fingerprinting, and Gugu API marker detection.
- Gives explicit United/Gugu fingerprints precedence over the Legacy fallback marker to avoid future marker overlap.
- Adds regression tests for every supported family and unknown-core fail-closed behavior.

### Optional integration stability

- Adds missing `softdepend` declarations for SlimeHUDPlus, JustEnoughGuide, and LogiTech.
- Defers RoseStacker and LogiTech API initialization until the next server tick.
- Validates optional API ownership through each plugin's classloader.
- Disables only the failing optional integration after a runtime/linkage error instead of disabling Networks.
- Prefers WildStacker when both WildStacker and RoseStacker are installed, preventing two stack providers from handling the same item entity.
- Reports active/inactive optional integrations in Networks Doctor details.

### Lifecycle and scheduled-maintenance stability

- Adds staged startup failure reporting and safe cleanup after partial initialization.
- Resets optional integration, localization, Doctor cursor, shared ticker, and loaded runtime caches during disable.
- Makes localization caches concurrent and prevents duplicate language registration.
- Closes embedded language resources and only exposes a language after it loaded successfully.
- Replaces permanent first-tick block-location retention with a shared pending set that is cleared on shutdown and revalidated after chunk reload.
- Limits automatic Doctor repair to a configurable rotating node budget (`doctor.max-auto-scan-entries`, default `512`).
- Keeps manual `/networks doctor scan` and `repair confirm` as full loaded-state scans.

### Preserved behavior

- No guide category, item, recipe, machine, item-ID, namespace, database-path, plugin-name, or world-record migration.
- The organized guide behavior from Alpha 2 is intentionally unchanged.

## 2.1.112-Legacy-Alpha2

### Core compatibility

- Added one exact-core build matrix for Slimefun Legacy (`master`), Slimefun United (`dev`), and Slimefun Gugu (`master`).
- Made Slimefun Legacy the primary release artifact while retaining one source/JAR for all three cores.
- Added runtime core detection, Minecraft 1.21.11 floor, Java 21 floor, and fail-closed unknown-core handling.
- Standardized exact JAR injection through `slimefunCoreJar` / `SLIMEFUN_CORE_JAR` with Legacy compatibility aliases.

### World and duplication safety

- Rebuilt the loaded network registry with concurrent maps, normalized block locations, and correct per-chunk cleanup.
- Removes stale node/controller runtime state on block breaks and repairs chunk-index drift.
- Added a serial SQLite worker so drawer reads and writes cannot reorder across two workers.
- Added bounded shutdown, queued/in-flight diagnostics, and protection against closing SQLite while its worker is still active.
- Merges duplicate stored-item rows transactionally and adds a unique `(ContainerID, ItemID)` index.
- Recovers item/container counters from the highest real database IDs when environment values are missing or stale.
- Uses UPSERT operations for atomic drawer additions and exact amount snapshots.
- Made drawer load state, caches, and pending save snapshots concurrency-safe.
- Added clone-and-commit transfers for menu slots, player inventory slots, cursors, held items, importers, grabbers, vacuums, and crafting interfaces.
- Hardened Control X against moving inventory-bearing blocks into networks.
- Lazily invalidates cached nodes whose physical Slimefun block no longer matches the recorded node type.
- Corrected Quantum Storage persistence ordering so withdrawals are committed before the storage block is synchronized.
- Bound crafting results to one exact nine-slot recipe, restored all reserved ingredients on cancellation/failure, and stopped multi-craft when any ingredient or output space is unavailable.
- Fixed the Smart Crafting Grid entity-limit comparison and the failed-fetch path that could return crafted output instead of reserved ingredients.

### Minecraft 1.21.11 functionality

- Defaults machine tickers to synchronized server-thread execution.
- Removed Bukkit asynchronous scheduling from menu registration, grid refresh, particles, keybind maintenance, debug viewers, and drawer autosave snapshots.
- Hardened blueprint encoding/decoding for Slimefun ItemStacks and malformed historical ItemStack payloads.
- Preserves old blueprint array keys and all known Networks namespace variants.
- Replaced skull `OfflinePlayer` comparison with local player-profile comparison to avoid Mojang profile lookups and rate limits.
- Retains modern potion metadata handling and blocks unsafe containers/bundles from network storage matching.

### Runtime stability pack

- Added a defensive Slimefun transport-slot adapter that supports item-aware and legacy menu APIs, rejects invalid slots, and is used across Networks cargo/storage integrations.
- Corrected `NetworkRootReadyEvent` thread metadata and rejects stale controller records before rebuilding a root.
- Revalidates Network Remote bindings after deferred menu loading so broken, replaced, or unloaded grids cannot open stale menus.
- Hardened vanilla pushers for verified partial insertion and Crafter rejection, and vanilla grabbers for clone-verify-commit source removal.
- Made drawer and LogiTech linker runtime caches concurrency-safe and repairs invalid stored linker types/icons.
- Clears reverse storage-access history when nodes break or unload, preventing stale cargo endpoints from remaining hot-cached.

### Diagnostics

- Added `/networks doctor status|scan|repair confirm`.
- Scans loaded nodes, controllers, chunk indexes, drawer caches, database state, and compatibility information without force-loading chunks.
- Added a reflective Slimefun Legacy Addon Doctor bridge that does not hard-link on United or Gugu.
- Added `RUNTIME_STABILITY.md` with the preserved-data contract and an in-world validation matrix.

## 2.1.112-Legacy-Alpha1

### Slimefun Legacy

- Replaced the Gugu Slimefun core dependency with an exact local Slimefun Legacy JAR.
- Added CI that builds Slimefun Legacy and compiles Networks against the produced artifact.
- Preserved the `Networks` plugin identity, main class, package names, configuration keys, and 288 item IDs.
- Updated the Paper API baseline to 1.21.11.
- Enforced Java 21 bytecode.

### English edition

- Added a complete `en-US` runtime locale.
- Restored classic item names and descriptions using original Blob Builds wording where available.
- Added consistent English names and functional descriptions for Expansion-only content.
- Replaced remaining hard-coded Chinese player messages and console text.
- Removed Chinese-only Pinyin/OpenCC search and runtime library loading.
- Made English the default language.

### Safety and maintenance

- Disabled automatic JAR replacement.
- Removed the Guizhan updater dependency and hard requirement.
- Replaced GuizhanLib item/material display helpers with a Networks-owned English display-name bridge.
- Changed project and support links to the maintained fork.
- Replaced the Tencent Gradle mirror with the official Gradle distribution.
- Added compatibility, localization, placeholder, item-ID, and Java bytecode verification.
- Marked Folia unsupported until a dedicated scheduler and region-ownership audit is complete.

## 2.1.112-Legacy-Alpha1 compile compatibility follow-up

- Build Slimefun Legacy with Java 25, then switch the Networks compilation to Java 21.
- Update Lombok to 1.18.46 for current JDK compatibility.
- Replace inheritance from Paper's now-final `RecipeChoice.ExactChoice` with a composition-based `RecipeChoice` implementation.
- Add permanent verifier checks for the Java 21 compile lane and recipe-choice compatibility.

