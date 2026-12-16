# Placed Quantum Storage and Slimefun Doctor

This development bridge requires the paired Slimefun Legacy development build. It is inactive with the published RC2 core.

## What changes

During an explicit `sf doctor update auto` pass, Networks can change the first numeric model value on a loaded Quantum Storage's cached template, status display and matching output. The long reserve and the paid output stack are separate balances. Neither is transferred, refilled or recalculated by Doctor. Input must be empty. Normal transfers use the same cache instance, and metadata lookups follow the assigned template.

The menu and ledger must agree with the registered block and live cache. Status text can show a stale count while the menu is closed. That text never supplies the balance. The current footer is removed as Adventure components when a cache is rebuilt, keeping custom lore intact. Unrecognized lore is retained. Fully draining paid output marks the menu dirty even if the stack now reports air.

## How to test

1. Restore a complete server backup on an isolated copy. Install the paired builds. Use normal Networks mode, synchronized machine tickers and the intended model map. Pause transfers, close menus and wait for the storage to tick.
2. Record the item, reserve, paid output, capacity and void setting. Run `sf doctor update auto` once. This can update other eligible items across the server.
3. Check `sf doctor update status`, restart normally and compare each balance separately. Keep the original backup and the Doctor journal. Never give players the display or template copies from a journal. They are metadata snapshots.

Core stages the originals and forces the journal off-thread. After that, the owner checks that the cache, revision, menu, slots and balance still match. The action expires after one attempt. A changed owner is skipped. A save error requires investigation. Replaying a previous balance over later transfers could duplicate or destroy stock.

No forced chunk loads, private database edits or background migration. Uninitialized caches, active viewers, asynchronous tickers, Folia, nonmatching output, oversized or unstable images and uncertain model ownership remain outside automatic repair. The bridge cannot guarantee crash recovery for unrelated concurrent transfers or arbitrary external plugins.

## Development checks

Networks parent `4a385694f98fcf72b38d9ddbe61c830494c59212`, compiled with Java 25 against Slimefun Legacy RC2 core SHA-256 `b91942d07b3871dc8879d431e958b5285746073a935e8409462585c91d327cab`. Local Networks test JAR SHA-256 `954e17884580dd1ac90ecd63076ee4858b23021c1254b178510d1a03660c98be`.

The focused Paper 26.3 build 277 restart probe preserved a 70,368,744,177,665-unit tier 14 reserve with native template bytes, custom component lore and a separate 17-emerald output. It accepted exactly one more unit after a cold cache rebuild. The ordinary break fixture recovered its 22 stored units and 64 separate emeralds. The local focused run excluded unrelated cross-version metadata fixtures. Full cross-platform checks run separately in CI.
