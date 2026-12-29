import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The browser only talks to this server, which passes /api on to monitor-service.
const proxy = { '/api': process.env.MONITOR_URL ?? 'http://127.0.0.1:8083' };

export default defineConfig({
  plugins: [react()],
  server: { port: 5173, strictPort: true, proxy },
  preview: { port: 5173, strictPort: true, proxy },
});
