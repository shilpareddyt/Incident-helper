# monitor-service

An AI agent that watches the logs of the other services. When one logs an `ERROR`, Grok investigates
that service's code and logs and writes a root cause report. Java 21, Spring Boot. Runs on port 8083.

## Run

Needs JDK 21 and an xAI API key from https://console.x.ai, which is billed per use. Set it in the terminal
you start the service from, and never write it into a file in this repository:

    export XAI_API_KEY=your-key   # PowerShell: $env:XAI_API_KEY="your-key"

Then, from this folder:

    ./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run
    ./mvnw test                   # no key needed, nothing is billed

## How it works

1. Every 2 seconds it reads what was added to each service's log, also across the 10 MB rollover.
2. Repeats of the same error are counted on one incident. After an hour a repeat opens a new one.
3. The agent gets the error and up to 30 earlier entries. It can list, search and read files, and search logs.
   It cannot change files, run commands or read anything outside the folders in `application.yml`.
4. The report goes to `LOGS/monitor-service/incidents/` as Markdown and to the API below.

It reacts to `ERROR` entries only, so a failed login (`WARN`) is not an incident. Errors logged while it is
stopped are skipped, unless it is started with `MONITOR_SCAN_EXISTING=true`. The incident list is kept in
memory and is empty after a restart; the report files stay.

## Endpoints

Only reachable from this machine.

| Method and path | Purpose |
|---|---|
| `GET /api/v1/incidents` | All incidents, newest first |
| `GET /api/v1/incidents/{id}` | One incident with its log entries and report |
| `POST /api/v1/incidents/{id}/analyze` | Analyze again, for example after `FAILED` or `SKIPPED` |

## What is sent to xAI

Log entries, including usernames and IP addresses, and the source files the agent opens. Common forms of
passwords and keys are masked first, but masking cannot recognize every secret, so do not log or commit any.
Requests ask xAI not to store them (`store: false`). Without a key, nothing is sent.

## Settings

Services, folders and limits are under `monitor` in `application.yml`. To watch another service, add it to
`monitor.services`; its log must use Spring Boot's default format.

| Variable | Default |
|---|---|
| `XAI_API_KEY` | none |
| `XAI_BASE_URL` | `https://api.grok.com/v1` |
| `MONITOR_MODEL` | `grok-4.7` |
| `MONITOR_SCAN_EXISTING` | `false` |
| `MONITOR_ROOT` | `..`, relative to the folder the service is started from |
| `SERVER_PORT` | `8083` |
| `LOG_DIR` | `../LOGS/monitor-service` |

At most 10 incidents per hour are analyzed, each with at most 25 requests to Grok.
