# SQLite-owned drawer receipt finalization: v84 Windows review

Baseline: Networks `a268535c304817e8c8e996a0f2cc20eb0918053c`, all 11
applicable jobs passed in [49413279323](https://github.com/wickidcow/SF_NetworksExp/actions/runs/49413279323).
The actual Paper 26.3 build 273 migration/restart proof is artifact 16819521427.
This proposal is not a Windows migration pass and must not replace the qualified
file-receipt backend before exact paired qualification.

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

No new SQL schema, writer or startup integration is activated by this
ordering-only review. Do not downgrade the file-receipt path or suppress
Windows directory force errors. Reconcile the actual detached SQL prototype
with the current qualified candidate, then exercise native Xerial JDBC
and abrupt exits on Windows and Linux, followed by the actual Paper
three-JVM migration/restart on both platforms. Publish only a fully
qualified final source and asset. The previous Linux proof is still useful
but cannot certify a changed backend.
