# monitor-dashboard

Shows the incidents found by monitor-service as a table. React, built with Vite.

## Run

Needs Node.js 22.12 or newer, and monitor-service running on port 8083. From this folder:

    npm install       # first time only
    npm run dev

Open http://localhost:5173. The table refreshes every 5 seconds.

The dev server passes `/api` on to monitor-service. If that runs elsewhere, set `MONITOR_URL`, for example
`http://127.0.0.1:9000`. `npm run build` writes static files to `dist/`; whatever serves them must also pass on `/api`.
