# Materialize Group views in the event commit transaction

Keep the Group event stream authoritative. `GetGroup` reads the materialized Group view through the application-owned
`LoadGroupView` port. Both use the query-owned `GroupView`, without reconstructing the aggregate or loading events.
Synchronous projection makes reads independent of history length without introducing asynchronous lag. The trade-off is
an extra write in every Group event commit and a recovery procedure for derived data.

## Commands and queries

- Keep `LoadEvents` command-side. For existing Groups, application reconstructs the aggregate as specified in
  [ADR 0001](0001-immutable-event-sourced-aggregates-with-explicit-reconstruction.md) before checking the precondition
  and invoking a business operation. The aggregate applies and records the facts it raises. Application drains those
  facts and prepares their metadata before starting the write transaction. Replay validates recorded facts and
  historical consistency, not current command acceptance rules. Never run Pricing during replay.
- Each command use case uses Spring's `TransactionTemplate` directly as specified in
  [ADR 0002](0002-application-use-cases-with-explicit-failure-semantics-and-conditional-event-commits.md). It calls
  `AppendEvents` first and calls `GroupReadModelProjector` only after a successful append, in the same writable
  transaction against the same data source. There is no production Group append-only entry point. Shared writers,
  generic command pipelines, event dispatch, and asynchronous projection are deferred until concrete use cases need
  them.
- The projector consumes the Group ID, ordered Group domain events, and the positive `StreamRevision` assigned to the
  whole appended batch. It interprets recorded facts, not command outcomes or snapshots built by commands. A
  `GroupEstablished` event inserts the initial view; an unexpected existing view fails rather than being overwritten.
  Future incremental projections must treat a missing row or unexpected previous revision as inconsistent rather than
  silently repairing it.
- Commands return independent outcomes without reloading the projection. SQLite materializes the Group representation as
  valid JSON text during projection. `GroupView` carries that document alongside the Group ID and positive stream
  revision. GET returns the stored JSON unchanged without revalidating its fields against domain rules. REST derives the
  ETag from the revision. See [ADR 0005](0005-group-revision-etags-and-no-op-writes.md) for HTTP semantics.
- SQLite reads the view and checks stream-header existence and revision in the same SQL statement. Neither present means
  not found; one present or different revisions means internal consistency failure. Reject ambient transactions for
  normal query loads so an earlier snapshot cannot be reused. A read racing a commit sees one complete old or new state;
  a read starting after success sees that revision or later even on another instance using the same file.
- Matching revisions show revision consistency, not historical validity or full view correctness. `GetGroup` does not
  scan event payloads and cannot detect corruption that leaves the revision unchanged. Commands and explicit replay,
  such as rebuild, reject invalid history rather than producing partial results. Surface detected consistency failures
  through the existing generic internal error, with diagnostic detail only on the server.

## Rebuild and schema evolution

- Provide `rebuild-group-views` as an explicit non-web application invocation using the normal SQLite configuration and
  schema compatibility check. Stop all application instances using the database before invoking it. Use narrow
  administrative ports to enumerate Group IDs from authoritative stream headers and clear views. In one transaction
  clear and repopulate the views using `LoadEvents` and `Group.rehydrate()`, retaining each stream's revision. Keep any
  full-view replacement needed for rebuild separate from live projection. Write no events and never modify or delete
  history. This repairs missing or stale views, removes orphans, and is repeatable. Invalid history or a confirmed
  failure leaves the prior views unchanged; an uncertain commit is not proof of rollback. No failure can publish a
  partial replacement. Report failure with a nonzero exit.
- Liquibase changes that invalidate existing views mark them as requiring a rebuild in the migration transaction.
  Compatible changes need no marker. Normal startup refuses to serve while the marker is present; the admin invocation
  may proceed with the marker but may not bypass schema compatibility. Clear the marker in the same transaction that
  publishes the rebuilt views. Never rebuild automatically on startup or query miss. Document the actual invocation and
  recovery procedure with the first slice.
- Offline rebuild and its downtime are temporary MVP limitations. Stopping writers lets one transaction replace all
  views without managing simultaneous commits or catch-up. Operators must schedule downtime for recovery or an
  incompatible view migration and keep the service stopped until recovery succeeds. The intended direction is rebuilding
  while the service remains operational. Concurrent writes, catch-up, and atomic publication of a replacement generation
  belong to
  [Design and implement online Group read model rebuilding](https://github.com/monaboiste/fair-share/issues/45), not a
  blocker for this slice.

This ADR revises the command orchestration and live view maintenance portions of
[Query consistency and read model strategy (#32)](https://github.com/monaboiste/fair-share/issues/32).
The query consistency and offline rebuild decisions still apply.
