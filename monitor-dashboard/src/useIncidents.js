import { useEffect, useState } from 'react';

const REFRESH_MS = 5000;

/** Loads the incidents and keeps them up to date. After a failed refresh the last known list stays. */
export function useIncidents() {
  const [state, setState] = useState({ incidents: null, updatedAt: null, error: null });

  useEffect(() => {
    const controller = new AbortController();
    let timer;

    async function load() {
      try {
        const response = await fetch('/api/v1/incidents', { signal: controller.signal });
        if (!response.ok) {
          throw new Error(`HTTP ${response.status}`);
        }
        const incidents = await response.json();
        setState({ incidents, updatedAt: new Date(), error: null });
      } catch (error) {
        if (controller.signal.aborted) {
          return;
        }
        setState((previous) => ({ ...previous, error: error.message }));
      }
      if (!controller.signal.aborted) {
        timer = setTimeout(load, REFRESH_MS);
      }
    }

    load();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, []);

  return state;
}
