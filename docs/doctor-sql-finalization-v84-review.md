# SQLite-owned drawer receipt finalization: v84 Windows review

Baseline: Networks `a268535c304817e8c8e996a0f2cc20eb0918053c`, all 11
applicable jobs passed in [49413279323](https://github.com/wickidcow/SF_NetworksExp/actions/runs/49413279323).
The actual Paper 26.3 build 273 migration/restart proof is artifact 16819521427.
The validation branch now selects SQLite receipts for Windows maintenance on local
NTFS. Other platforms keep the original directory-synced file receipts. Selection
happens before registration. A failed file operation never selects another backend.

## Operator procedure

1. Stop the server and make an independent restorable backup of the entire server,
   including Networks, its database sidecars and Slimefun's Doctor data.
2. Use an isolated copy with the matching core and addon. Keep players out. Set
   `database.doctor-maintenance-only: true` in Networks and start the server.
   A pending original core checkpoint also selects maintenance automatically.
3. For a new authorized numeric pass run `sf doctor rp sync confirm` in the console.
   For an interrupted pass resume the original core checkpoint. Never start a
   different pass, remove a receipt, or edit the database to bypass a refusal.
4. Wait for the Networks private drawer verification and core completion logs.
   Stop the server, restore `database.doctor-maintenance-only: false`, and start
   normally. Verify balances and identities before allowing players back.

The database, lock and sidecars must use local ordinary paths. The Windows
identity check uses server-provided JNA to read the NTFS volume and file index.
Linked files, aliases, unsupported drives and missing identity information
stop maintenance. The owner forces and checks independent copies under
`doctor-drawer-backups` before opening SQLite. On Windows it publishes a
complete staging directory with a same-parent write-through move and rechecks
the copies. Preserve all backups, including any interrupted staging directories.
These checks cannot certify a drive's behavior during power loss.

## Avoid the two-store acknowledgement gap

The existing v84 core grant API already permits an ordering that needs no
new restart-visible core receipt: `complete()` is the transition that
permits core to retire its pending marker and revokes SQL write authority.

The SQL backend must commit a durable **owner-verified** archive state,
not a claim that core has acknowledged retirement. The SQL archive set and
ledger must be independently verified before calling `complete()`. The
existing core pending checkpoint remains in place throughout this work.

| Point of interruption | Required restart behavior |
| --- | --- |
| Before owner-verification commit | Original core checkpoint + SQL active/pending records hold ordinary startup. Reconcile the exact grant and full ledger. |
| Commit outcome uncertain or before checkpoint/readback | Never complete core; independent read-only classification must distinguish the actual durable SQL state before continuing. |
| After owner-verified commit and readback, before core complete | Core checkpoint is still pending. Under the same grant, verify the already-committed exact archive chain and final ledger; do not replay a write. |
| After core complete but before core marker deletion | Same recovery requirement; no SQL mutation may depend on a volatile acknowledgement. |
| After core marker deletion | The SQL archive is already verified, independent ledger readback succeeded before the core transition, and no SQL work remains. Ordinary startup still checks all receipt, schema, database identity and lease predicates. |

Use `DrawerSqlFinalizationGate` to enforce this ordering. The prior
prototype's archived-but-unacknowledged flag must be understood as
owner-verification-pending, not core-retirement-pending. For a same-grant
restart after owner verification but before core retirement, the SQL
implementation must retain sufficient durable grant/receipt-set/final-ledger
proof to validate the exact acknowledged chain. Never infer that proof
from the core marker's absence. A historical acknowledged archive must
not constrain unrelated legitimate future gameplay; only a fresh same-grant
recovery is eligible to use the previous final ledger.

## Qualification

The SQL pass and batch tables live in the existing main database. They are
created only during exclusive maintenance. A new pass and a resumed pass
both require a current grant, the same database identity, a verified archive
chain and a fresh complete semantic scan. Startup checks for either reserved
name before schema changes, journal replay and cache hydration. A partial or
unverified archive blocks startup. Historical payloads are validated against
their original receipt chain so later legitimate gameplay can change stock.
No per-tick SQL scan is installed.

The paired workflow reuses the exact v84 core at
`3cb1302d8965ab8142cd633b852faf8c93bfdbee` on Paper 26.3 build 273.
It tests separate seed, repair and restart JVMs on Ubuntu and Windows, including
the old serialized wire, maximum stock, portable balances, independent backup
and receipt retention. The Windows JDBC job also halts child JVMs on either side
of commit. A local Linux exercise of the SQL path and a prior Linux file pass
cannot qualify native Windows. Check both paired jobs on the exact candidate
before release.
