const time = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'medium' });

export default function IncidentTable({ incidents }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>Status</th>
            <th>Logged by</th>
            <th>Error</th>
            <th>Root cause</th>
            <th>Root cause in</th>
            <th className="number">Occurrences</th>
            <th>First seen</th>
            <th>Last seen</th>
          </tr>
        </thead>
        <tbody>
          {incidents.map((incident) => (
            <tr key={incident.id}>
              <td>
                <span className={`status ${incident.status.toLowerCase()}`}>{incident.status}</span>
              </td>
              <td className="nowrap">{incident.service}</td>
              <td><LongText text={incident.error} /></td>
              <td><LongText text={incident.rootCause ?? (incident.problem && `Not analyzed: ${incident.problem}`)} /></td>
              <td>{incident.rootCauseService ?? '–'}</td>
              <td className="number">{incident.occurrences}</td>
              <td className="nowrap">{time.format(new Date(incident.firstSeen))}</td>
              <td className="nowrap">{time.format(new Date(incident.lastSeen))}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Shows three lines at most. The full text is in the tooltip. */
function LongText({ text }) {
  return text ? <div className="long-text" title={text}>{text}</div> : '–';
}
