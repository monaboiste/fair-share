# Fair Share

Fair Share is an application for tracking shared expenses, splitting costs between group members, and calculating
settlements across multiple currencies.

## Prerequisites

- JDK 25 (see `.sdkmanrc`)
- SQLite CLI (`sqlite3`)
- Docker and Docker Compose (optional)

## Database migrations

Stop all application instances before migrating the database.

```bash
mkdir -p .data
./gradlew :application:migrateDatabase -PdatabasePath="$(pwd)/.data/fair-share.db"
sqlite3 .data/fair-share.db 'PRAGMA journal_mode=WAL;'
```

Verify that SQLite returns `wal`.

The application requires a migrated database and does not perform migrations on startup.

## Run locally

```bash
FAIRSHARE_PERSISTENCE_SQLITE_JDBCURL="jdbc:sqlite:$(pwd)/.data/fair-share.db" \
  ./gradlew :application:bootRun
```

## Run with Docker Compose

Provision the database first, then run:

```bash
./gradlew :application:bootJar
docker compose up --build -d
```

The application is available at <http://localhost:8080>.

## Tests and quality checks

```bash
./gradlew test
./gradlew verify
./gradlew qualityCheck
```

Run acceptance tests against an already running application:

```bash
./gradlew :acceptance-tests:acceptanceTest
```

Use `FAIR_SHARE_BASE_URL` to override the default application URL.

## Documentation

- [Architecture Decision Records](docs/adr/)
