# Fair Share

Fair Share helps groups of people settle shared expenses in a simple and transparent way.

Imagine a group of friends going on a weekend trip to the mountains: one person pays for the accommodation, another for
groceries, someone else for fuel, and some expenses are shared only between part of the group. Fair Share keeps track of
who paid for what, applies the appropriate split rules, and calculates who owes whom at the end of the trip.

Expenses can also be made in different currencies, while preserving the exchange rate used at the time of each expense
so that historical settlements remain consistent.

## Backend

The backend has two production Gradle modules and an independent acceptance-test module:

| Module             | Responsibility                                                   |
| ------------------ | ---------------------------------------------------------------- |
| `domain`           | Domain models, business rules and domain events                  |
| `application`      | Spring Boot executable, use cases, ports and production adapters |
| `acceptance-tests` | Black-box HTTP tests of an externally running application        |

Keep domain framework-independent and organize it around business concepts and capabilities. Inside `application`,
`fairshare.application` groups use cases by feature, then by role: commands and queries are separate within a feature,
and outbound ports live with the capabilities that own them. `fairshare.infrastructure` groups adapters by technology
(such as REST and SQLite), then by feature. `fairshare.config` wires use cases and shared beans, such as the clock.
Adapter-specific configuration stays with its adapter. `fairshare.MainApplication` uses default component scanning. Use
cases use `spring-tx` for explicit `TransactionTemplate` use.

`POST /groups` calls `EstablishGroup` with an `EstablishGroupCommand` to establish a named Group with an explicit
Settlement currency. It returns `201 Created`, a `Location` header, and a JSON object containing only `groupId`, with no
ETag. Follow `Location` with GET to retrieve the Group representation and its strong ETag. Both operations are public.
The ETag identifies a committed snapshot, not a credential. GET supports revalidation with `If-None-Match`.

Give each REST operation its own controller and API interface. Declare the HTTP mapping on the interface and inject only
that operation's application use case into its controller. Discover controllers through REST package component scanning.
For new mutation endpoints, test requests with both argument conversion and body validation or precondition failures to
verify the operation's specified error precedence.

When establishing a Group, the application derives its initial state before opening a write transaction. The SQLite
event store encodes the batch as versioned Protobuf before the conditional append. In the same transaction, the command
projects the appended Group facts at the assigned revision. It returns the generated Group ID only after physical
commit, without reading back the projection. `StreamRevision` counts batches, with zero reserved for an expected missing
stream; sequences count individual events within a stream. Revision mismatches and confirmed pre-commit failures leave
the Group unchanged. A failed commit raises `UnknownCommitOutcomeException` and does not imply rollback. After a write
returns `500` or loses its response, inspect current state before considering resubmission. Neither clients nor the
backend should retry automatically.

Loading event history is a command-side concern for aggregate reconstruction, not a user-facing query. Event history
loads read metadata and ordered events in one snapshot, return `null` only for missing streams, and reject invalid
history.

`GetGroup` returns a `GroupView` with its stream revision from a single SQLite statement, without replay. A fresh read
after success sees that commit or a later one on any instance using the same local file. Matching revisions do not
validate event payloads. See [the Group views ADR](docs/adr/0004-synchronous-group-views-with-offline-rebuild.md) for
the consistency contract and planned offline rebuild.

The SQLite transaction manager requires unpooled physical connections. It closes them without restoring auto-commit:
restoring it after a failed rollback could commit partial writes. Rollback failures are suppressed on the original write
or commit failure.

The supported deployment uses local, file-backed SQLite with `synchronous=FULL` by default. Provision `WAL` before
starting the application. In WAL mode, the writable database directory must accommodate the adjacent `-wal` and `-shm`
files. Application connections do not set journal mode.

### Testing strategy

| Level       | Responsibility and dependencies                                                                                                              |
| ----------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| Domain      | Business rules, invariants, events and rehydration with real domain objects.                                                                 |
| Application | Use case orchestration, transaction coordination and failure propagation with small recording doubles for outbound ports.                    |
| Persistence | SQL, serialization, transactions, consistency and concurrent writes against real SQLite.                                                     |
| MVC         | Functional HTTP contracts, request validation and serialization through selected controllers, real use cases and production SQLite adapters. |
| Acceptance  | Black-box behavior of the deployed application running via Docker Compose.                                                                   |

Prefer inexpensive real components and assertions on observable outcomes. Assert call order or transaction state when it
protects an explicit application guarantee. Keep technical failure scenarios in application and persistence tests; use
dedicated exception handler tests for mapping, safe details and localization. Do not repeat the lower-level failure
matrix in MVC or acceptance tests. The full application context test checks production wiring.

Group MVC tests exercise only the HTTP contract through MockMvc, without an HTTP server. Prepare Groups through POST and
verify their representations through GET. Inspect recorded events and durable state in application and persistence
tests, not in MVC. Each MVC spec reuses its own Spring context and file-based SQLite database, provisioned once with the
production Liquibase changelog and removed when the context closes after the spec. Do not wrap MVC tests in an ambient
transaction: each request owns its actual transaction and commit.

In behavioral specs, prepare each independent scenario in Given, execute the operation in When, and assert in Then.
Mirror production feature and role packages in tests. Keep shared recording doubles and adapter fixtures in
`application/src/testFixtures`, and scenario-specific setup in the owning spec.

### Triage mutation failures

After a PIT run, list surviving and uncovered mutations from the existing reports:

```bash
python3 .github/scripts/quality_pr_summary.py mutation-triage --module :application --limit 20
```

Omit `--module` to include all modules. Triage does not rerun Gradle.

### Provision the SQLite event database

Stop all backend processes using the database. Using the JDK specified in `.sdkmanrc`, run:

```bash
database="$(pwd)/.data/fair-share.db"
mkdir -p "$(dirname "$database")"
./gradlew :application:migrateDatabase -PdatabasePath="$database"
sqlite3 "$database" 'PRAGMA journal_mode=WAL;'
```

`databasePath` must be an absolute path to a local SQLite file. Check that `sqlite3` prints `wal` before starting the
matching application version. Startup requires an explicit SQLite JDBC URL and fails if the file is missing or its
schema version is incompatible. It does not create or migrate the database. The migration from schema v1 requires empty
event tables; it does not convert legacy text payloads. The v3 to v4 migration converts existing Group views to JSON
without replaying events. It refuses to migrate if a Group stream or view is missing its counterpart, or if their
revisions differ. In that case, keep the backend stopped and recover a consistent database before retrying; the
migration does not rebuild missing or stale views. To opt into rollback journaling, use `PRAGMA journal_mode=DELETE;`
instead while all processes using the database are stopped.

Each Git worktree has its own `.data/` directory. Run the migration above for a fresh database. The current build cannot
replay streams written with the pre-release `group-created` event type, even if the SQLite schema is compatible. It does
not migrate or rewrite those events. To reuse compatible event history from another worktree, use SQLite's `.backup`
rather than sharing a live database or copying its `.db` file in WAL mode. From the destination worktree root, before
starting the backend:

```bash
mkdir -p .data
if [ ! -e .data/fair-share.db ]; then
    sqlite3 -readonly /absolute/path/to/source/.data/fair-share.db '.backup .data/fair-share.db'
fi
```

### Run locally

Use the same file as migration and the JDK specified in `.sdkmanrc`. The SQLite JDBC URL should identify the file only.
Do not pass connection settings, especially journal mode, as URL parameters.

```bash
FAIRSHARE_PERSISTENCE_SQLITE_JDBCURL="jdbc:sqlite:$database" ./gradlew :application:bootRun
```

In another terminal, establish a Group and follow the returned `Location`:

```bash
curl -i http://localhost:8080/groups \
  -H 'Content-Type: application/json' \
  -d '{"displayName":"Weekend trip","settlementCurrency":"PLN"}'
```

### Run in Docker Compose

Stop Compose before migrating or provisioning WAL for an existing deployment. Prepare the host file
`$(pwd)/.data/fair-share.db` as shown above, then build the matching Spring Boot JAR and start the application:

```bash
./gradlew :application:bootJar
docker compose up --build -d
```

The application listens on port 8080. Compose bind-mounts the worktree's `.data/` directory at `/data`. No separate
database container is needed.

### Run acceptance tests on demand

Start the application first (locally or with Docker Compose), then run:

```bash
./gradlew :acceptance-tests:acceptanceTest
```

Set `FAIR_SHARE_BASE_URL` to test a different running instance. The tests do not start or stop the application, build an
image, or access its database. They are disabled in ordinary Gradle test and quality runs unless `-Pacceptance` is
explicitly supplied.

Stop the Compose environment when finished:

```bash
docker compose down
```

The worktree's `.data/` directory is retained.
