# audit-service

Stores and searches the authentication events sent by auth-service.
Java 21, Spring Boot, Oracle. Runs on port 8082.

## Run

Needs JDK 21. Set up the database first, as described in [auth-service](../auth-service/readme.md#database-setup).

    ./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run
    ./mvnw test                   # no database needed

## Endpoints

Every request needs the `X-Api-Key` header.

| Method and path | Purpose |
|---|---|
| `POST /api/v1/audit-logs` | Store one event |
| `GET /api/v1/audit-logs` | Search, newest first. Optional: `username`, `eventType`, `page`, `size` (max 200) |

`eventType` is `AUTH_SUCCESS` or `AUTH_FAILURE`.

    curl -H "X-Api-Key: local-dev-audit-key" "http://localhost:8082/api/v1/audit-logs?eventType=AUTH_FAILURE"

## Settings

| Variable | Default |
|---|---|
| `SERVER_PORT` | `8082` |
| `DB_URL` | `jdbc:oracle:thin:@//localhost:1521/FREEPDB1` |
| `DB_USERNAME`, `DB_PASSWORD` | local development account |
| `AUDIT_API_KEY` | local development key; must match auth-service |
| `LOG_DIR` | `../LOGS/audit-service`, relative to the folder the service is started from |

## Logs

The current log is `LOGS/audit-service/audit-service.log`. At 10 MB, or when the date changes, it is renamed to
`audit-service.<date>.<number>.log` and a new file is started. Renamed files are deleted after 30 days.

Requests that take 2 seconds or longer are logged as `Slow request: ...` (`WARN`) when they finish, and SQL that takes
over 1 second as `Slow query ...` (`INFO`). monitor-service uses these to trace a timeout to the service that was slow.
