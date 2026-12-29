import IncidentTable from './IncidentTable.jsx';
import { useIncidents } from './useIncidents.js';

export default function App() {
  const { incidents, updatedAt, error } = useIncidents();

  return (
    <main>
      <header>
        <h1>Incidents</h1>
        {updatedAt && (
          <p>
            {incidents.length} {incidents.length === 1 ? 'incident' : 'incidents'}, updated {updatedAt.toLocaleTimeString()}
          </p>
        )}
      </header>

      {error && (
        <p className="error" role="alert">
          Cannot load incidents ({error}). Is monitor-service running on port 8083? Trying again every 5 seconds.
        </p>
      )}
      {!incidents && !error && <p>Loading…</p>}
      {incidents?.length === 0 && <p>No incidents since monitor-service started.</p>}
      {incidents?.length > 0 && <IncidentTable incidents={incidents} />}
    </main>
  );
}
