# auth-service

Checks usernames and passwords, and reports every success and failure to audit-service.
Java 21, Spring Boot, Oracle. Runs on port 8081.

## Run

Needs JDK 21. Set up the database first (see below), and start audit-service so that events are recorded.

    ./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run
    ./mvnw test                   # no database needed

## Database setup

From the repository root, in Git Bash. The first command needs database admin rights and runs once.

    export MSYS_NO_PATHCONV=1
    docker exec -i oracle-free sqlplus -s / as sysdba < db/admin-setup.sql
    docker exec -i oracle-free sqlplus -s appuser/AppPass123@//localhost:1521/FREEPDB1 < db/schema.sql

## Endpoints

| Method and path | Credentials | Result |
|---|---|---|
| `POST /api/v1/auth/register` | none | 201, 400 bad input, 409 username taken |
| `POST /api/v1/auth/login` | JSON body | 200, 401 wrong credentials, 503 database unavailable |
| `GET /api/v1/auth/me` | HTTP Basic | 200, 401 |

`register` and `login` both take:

    {"username": "alice", "password": "correct-horse"}

`login` only checks the credentials. It does not issue a token or session.

## Audit events

Events are sent in the background, so logins still work when audit-service is down.
Events that cannot be delivered are written to the error log and are not retried.

## Login log

Every attempt is also written to the service log, without the password: successes as `INFO`
(`Login succeeded: ...`), failures as `WARN` (`Login failed: ...`) with the reason.

## Settings

| Variable | Default |
|---|---|
| `SERVER_PORT` | `8081` |
| `DB_URL` | `jdbc:oracle:thin:@//localhost:1521/FREEPDB1` |
| `DB_USERNAME`, `DB_PASSWORD` | local development account |
| `AUDIT_BASE_URL` | `http://localhost:8082` |
| `AUDIT_API_KEY` | local development key; must match audit-service |
| `LOG_DIR` | `../LOGS/auth-service`, relative to the folder the service is started from |

## Logs

The current log is `LOGS/auth-service/auth-service.log`. At 10 MB, or when the date changes, it is renamed to
`auth-service.<date>.<number>.log` and a new file is started. Renamed files are deleted after 30 days.

Requests that take 2 seconds or longer are logged as `Slow request: ...` (`WARN`) when they finish, and SQL that takes
over 1 second as `Slow query ...` (`INFO`). monitor-service uses these to trace a timeout to the service that was slow.
