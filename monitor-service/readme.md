# monitor-service

An AI agent that watches the logs of the other services. When one logs an `ERROR` or `WARN`, an AI model on Groq investigates
that service's code and logs and writes a root cause report. Java 21, Spring Boot. Runs on port 8083.

## Run

Needs JDK 21 and a Groq API key from https://console.groq.com/keys; the free plan is enough. Set it in the terminal
you start the service from, and never write it into a file in this repository:

    export GROQ_API_KEY=your-key   # PowerShell: $env:GROQ_API_KEY="your-key"

Then, from this folder:

    ./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run
    ./mvnw test                   # no key needed, nothing is billed

## How it works

1. Every 2 seconds it reads what was added to each service's log, also across the 10 MB rollover.
2. Repeats of the same problem are counted on one incident. After an hour a repeat opens a new one.
   Everything a service logs about a lost database connection counts as one problem.
   All timeouts one class logs also count as one problem.
   A `WARN` is analyzed after 45 seconds, so that an `ERROR` that follows from it is included. An `ERROR` is
   analyzed at once, unless it is a timeout, also when it joins an incident that so far had only warnings.
3. The agent gets the error and up to 30 earlier entries. It can list, search and read files, and search logs.
   It cannot change files, run commands or read anything outside the folders in `application.yml`.
   It is also shown what the other services logged within two minutes of the error.
4. The report goes to `LOGS/monitor-service/incidents/` as Markdown and to the API below.

### Timeouts and slow services

When service A times out because service B is slow, the report names B under "Root cause in", with A under
"Logged by". The evidence comes from the `Slow request` and `Slow query` lines that B logs, so a new service should
log these too; copy `SlowRequestFilter` from audit-service. A `Slow request` alone opens no incident; remove it from
`monitor.ignore` to change that. A request that never ends logs nothing, which the report can only infer.

Which levels open an incident is set by `monitor.levels`; known harmless messages are listed in `monitor.ignore`. Failed logins are `WARN`, so the first one in an hour
opens an incident and later ones, for any user, are counted on it. Entries logged while it is
stopped are skipped, unless it is started with `MONITOR_SCAN_EXISTING=true`. The incident list is kept in
memory and is empty after a restart; the report files stay.

## Endpoints

Only reachable from this machine.

| Method and path | Purpose |
|---|---|
| `GET /api/v1/incidents` | All incidents, newest first |
| `GET /api/v1/incidents/{id}` | One incident with its log entries and report |
| `POST /api/v1/incidents/{id}/analyze` | Analyze again, for example after `FAILED` or `SKIPPED` |

## What is sent to Groq

Log entries, including usernames and IP addresses, and the source files the agent opens. Common forms of
passwords and keys are masked first, but masking cannot recognize every secret, so do not log or commit any.
By default Groq does not keep requests: https://console.groq.com/docs/your-data. Without a key, nothing is sent.

## Settings

Services, folders and limits are under `monitor` in `application.yml`. To watch another service, add it to
`monitor.services`; its log must use Spring Boot's default format.

| Variable | Default |
|---|---|
| `GROQ_API_KEY` | none |
| `GROQ_BASE_URL` | `https://api.groq.com/openai/v1` |
| `MONITOR_MODEL` | `openai/gpt-oss-120b` |
| `MONITOR_SCAN_EXISTING` | `false` |
| `MONITOR_ROOT` | `..`, relative to the folder the service is started from |
| `SERVER_PORT` | `8083` |
| `LOG_DIR` | `../LOGS/monitor-service` |

## Limits

At most 5 incidents per hour are analyzed, each with at most 10 requests. Two of the five are reserved for `ERROR`.
Incidents above the limit are listed as `SKIPPED`.

The defaults fit a limit of 8,000 tokens per minute and 200,000 per day. The first real analysis used roughly
20,000 tokens, so expect up to about ten a day. Each takes a few minutes because the agent waits for the per-minute limit. Your own limits are at
https://console.groq.com/settings/limits. To stay below them, older tool results are shortened in the conversation.
With higher limits, raise `max-input-tokens`, `max-turns` and `max-analyses-per-hour`; that gives better reports.
