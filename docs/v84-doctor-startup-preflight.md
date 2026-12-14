# v84 Networks drawer startup safety check (unreleased review work)

The published v84 candidate core has an exact, three-state read-only API:
`ResourcePackDoctorService.getNetworksMaintenanceStatus(Plugin)`. Its statuses are
`NO_PENDING_CHECKPOINT`, `PENDING` and `UNAVAILABLE`.

The older `isNetworksMaintenancePending(Plugin)` boolean can return `false`
when the current owner is ineligible or the checkpoint is unavailable. It is
**not** proof of a clean checkpoint. For v84, never use that boolean as a
database-opening safety check.

This review change adds a preflight to `Networks.onEnable` **before**
`QueryQueue.startThread()` and `new DataSource()`. If the v84
three-state result is PENDING or UNAVAILABLE, or the advertised API is
incompatible/unreadable, it refuses to start drawer SQL and preserves
the original database and Doctor receipts. No startup hydration or
maintenance SQL is attempted by this guard. Cores without this API or
a Networks drawer grant are treated as older cores; that does not
authorize any numeric repair on those cores.

## Limitations — do not publish as a paired v84 repair

This is a startup **refusal/observation** safeguard only, not a
`registerNetworksDrawerMaintenance` implementation and not a mutation
capability. The existing full-chain drawer migration classes are still
not connected to a production-safe pre-hydration owner/worker. The
published Networks 1.0.70 remains the correct immutable stable pin in
r160 and does not qualify the new Slimefun v84 numeric Doctor pass.

Before publishing a new stable Networks version, implement a safe
exclusive lease plus Doctor callback and independent receipt and
restart verification; keep gameplay sealed until that handoff succeeds.
Run a real exact-v84-core native test with historical drawer templates,
amounts, reload/retirement, and interruption on Paper/Purpur. In particular,
a clear startup status is **not** permission to run a later numeric pass
against already-open live SQL.

Do not delete or rewrite pending Doctor checkpoint files. Never run a
numeric Doctor confirm/resume on production while it reports an unavailable
drawer owner.

## Connection-boundary lifecycle fence (development only)

The test branch also holds a single-use `DrawerDoctorLifecycle` in the Networks
plugin instance. The exact three-state checkpoint preflight must succeed before
it can enter `DATABASE_STARTING`; `DataSource.connect()` checks that state
**before** any data-directory, lease, backup or JDBC work. A successful
recovery/startup may then enter `GAMEPLAY_ADMITTED`. Disable/startup failure
permanently revokes the instance. The state machine rejects double startup,
stale admission and treating a live database as unopened maintenance.

This is **not** registration of `registerNetworksDrawerMaintenance` and does
not cure the visible v84 Doctor warning. The future exclusive database owner
must still implement a real pre-hydration or fully quiesced handoff, live
callback, journal/retirement reconciliation, and exact stock preservation.
Do not use it as authority for an in-world numeric repair or release v1.0.71.
