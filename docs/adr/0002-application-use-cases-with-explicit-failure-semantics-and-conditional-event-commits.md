# Application use cases with explicit failure semantics and conditional event commits

Use one concrete, constructor-injected Kotlin use case per operation, wired in the composition root. Writes take typed
commands; simple reads take typed parameters. Inbound adapters construct validated domain values without duplicating
domain rules. This keeps orchestration explicit without a handler framework or a growing Group service.

Organize application packages by feature, with commands and queries separated within each feature. Colocate outbound
ports with their owning capability: `groups.commands` contains `EstablishGroup`, `EstablishGroupCommand`, and
`GroupReadModelProjector`; `groups.queries` contains `GetGroup`, `LoadGroupView`, and `GroupView`. Event history loading
supports aggregate reconstruction rather than serving a read model, so `LoadEvents` belongs in `events.commands`
alongside `AppendEvents` and `AppendResult`.

Delegate business operations and event generation to the domain aggregate as specified in
[ADR 0001](0001-immutable-event-sourced-aggregates-with-explicit-reconstruction.md). Commands return operation-specific
outcomes: `EstablishGroup` returns the new `GroupId`, not a representation. Queries return dedicated read models. Use
cases return success directly and preserve semantic, typed domain exceptions for expected business rule violations.
Expected application failures also use semantic exceptions with structured reasons and stable identifiers. This avoids
repeating outcome variants in each use case, at the cost of documenting and testing exceptions rather than enforcing
exhaustive handling in Kotlin. Technical port failures propagate unchanged; confirmed non-commit and unknown commit
outcomes are distinct, and neither triggers automatic recovery. HTTP translation stays in the adapter.

Use `StreamRevision` across domain, application, and infrastructure. `INITIAL` denotes a stream not yet created and is
not a valid existing-Group precondition. An existing-Group write rehydrates the aggregate from one stream snapshot
before checking its positive expected revision, accepting replay cost so stale requests cannot mask invalid history.
Business operations apply the facts they raise to the aggregate. Application drains pending events and prepares metadata
for a nonempty batch before starting the write transaction. The conditional append uses the aggregate's base revision to
check the precondition again. Return the write outcome only after confirmed commit. Do not reload the aggregate or a
projection to construct that outcome: a later writer could otherwise change what this operation returns. Discard the
aggregate regardless of the outcome. If there are no pending events, complete without starting a write transaction, as
specified in [ADR 0005](0005-group-revision-etags-and-no-op-writes.md).

## Transaction boundary

Application uses `spring-tx` directly as a deliberate exception to framework independence. The Group write path uses a
constructor-injected `TransactionTemplate`, without `@Transactional`, component annotations, scanning, or a custom
transaction abstraction. Domain remains framework-independent. Infrastructure configures the
`PlatformTransactionManager` and transaction-participating persistence adapters; bootstrap wires them.

Reject ambient transactions at command entry. Require the write callback to own a new physical transaction, not join or
suspend a caller's transaction. The conditional append is the first database operation. `AppendEvents` participates in
the active writable transaction instead of opening or committing one; `Appended(StreamRevision)` means the batch was
written in that transaction, not that it is durable. Each command use case calls `GroupReadModelProjector` with the
appended facts and assigned revision in the same transaction and against the same data source. Return success only after
the template completes. On revision mismatch skip projection, roll back, and report the existing application failure
only after successful rollback. An append or projection failure rolls back both writes. Preserve the original failure
diagnostics if rollback also fails. Infrastructure classifies uncertain commit for the entire transaction; do not report
success or automatically retry.

Decision: [Application use case organization and error model](https://github.com/monaboiste/fair-share/issues/29),
amended by [Query consistency and read model strategy](https://github.com/monaboiste/fair-share/issues/32). See
[ADR 0004](0004-synchronous-group-views-with-offline-rebuild.md) for view maintenance and queries and
[ADR 0005](0005-group-revision-etags-and-no-op-writes.md) for HTTP preconditions.
