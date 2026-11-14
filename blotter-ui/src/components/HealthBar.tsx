import type { MetricsSummary, VenueView } from '../api/types';

interface Props {
  venues: VenueView[];
  metrics: MetricsSummary | null;
  connected: boolean;
}

export function HealthBar({ venues, metrics, connected }: Props): JSX.Element {
  const latency = metrics?.ackLatency;
  return (
    <div className="healthbar">
      <div className={`stream ${connected ? 'up' : 'down'}`}>
        <span className="dot" />
        SSE {connected ? 'connected' : 'reconnecting'}
      </div>
      <div className="health-item">
        <span className="label">p50 ack</span>
        <strong>{latency ? latency.p50Ms.toFixed(2) : '0.00'} ms</strong>
      </div>
      <div className="health-item">
        <span className="label">p99 ack</span>
        <strong>{latency ? latency.p99Ms.toFixed(2) : '0.00'} ms</strong>
      </div>
      <div className="health-item">
        <span className="label">acks</span>
        <strong>{latency?.count ?? 0}</strong>
      </div>
      <div className="health-item">
        <span className="label">executions</span>
        <strong>{metrics?.executions ?? 0}</strong>
      </div>
      <div className="venues">
        {venues.map((venue) => (
          <span key={venue.id} className={`venue ${venue.sessionUp ? 'up' : 'down'}`}>
            <span className="dot" />
            {venue.id}
          </span>
        ))}
      </div>
    </div>
  );
}
