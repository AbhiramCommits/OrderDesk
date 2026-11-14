import { useState } from 'react';
import type { KillSwitchState, RejectSummary, RiskLimitView } from '../api/types';
import { money, quantity } from '../lib/format';

interface Props {
  limits: RiskLimitView[];
  rejects: RejectSummary;
  killSwitch: KillSwitchState;
  onSetKillSwitch: (enabled: boolean) => Promise<void>;
}

export function RiskPanel({ limits, rejects, killSwitch, onSetKillSwitch }: Props): JSX.Element {
  const [confirming, setConfirming] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const confirm = async (): Promise<void> => {
    if (confirming === null) return;
    setBusy(true);
    setError(null);
    try {
      await onSetKillSwitch(confirming);
      setConfirming(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'kill switch update failed');
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="panel">
      <div className="panel-head">
        <h2>Risk</h2>
        <button
          type="button"
          className={killSwitch.global ? 'danger' : 'primary'}
          onClick={() => setConfirming(!killSwitch.global)}
          disabled={busy}
        >
          {killSwitch.global ? 'Release Global Kill Switch' : 'Activate Global Kill Switch'}
        </button>
      </div>

      <div className="risk-status">
        <span className={killSwitch.global ? 'state state-rejected' : 'state state-filled'}>
          {killSwitch.global ? 'GLOBAL BLOCK' : 'TRADING ENABLED'}
        </span>
        {killSwitch.accounts.length > 0 ? (
          <span className="muted">blocked accounts: {killSwitch.accounts.join(', ')}</span>
        ) : null}
        <span className="muted">total rejects: {rejects.total}</span>
      </div>
      {error ? <div className="error inline">{error}</div> : null}

      <div className="risk-columns">
        <div>
          <h3>Limits</h3>
          <table className="mini-table">
            <thead>
              <tr>
                <th>Account</th>
                <th>Symbol</th>
                <th>Max Qty</th>
                <th>Max Notional</th>
                <th>Max Pos</th>
                <th>Fat Finger</th>
              </tr>
            </thead>
            <tbody>
              {limits.map((limit) => (
                <tr key={limit.id}>
                  <td>{limit.account}</td>
                  <td>{limit.symbol ?? '*'}</td>
                  <td>{quantity(limit.maxOrderQty)}</td>
                  <td>{money(limit.maxOrderNotional)}</td>
                  <td>{quantity(limit.maxPositionQty)}</td>
                  <td>{limit.fatFingerBps} bps</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div>
          <h3>Rejects by reason</h3>
          {Object.keys(rejects.byReason).length === 0 ? (
            <div className="empty">No rejects since start.</div>
          ) : (
            <ul className="reason-list">
              {Object.entries(rejects.byReason).map(([reason, count]) => (
                <li key={reason}>
                  <span>{reason}</span>
                  <strong>{count}</strong>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>

      {confirming !== null ? (
        <div className="modal-backdrop" role="dialog" aria-modal="true">
          <div className="modal">
            <h3>{confirming ? 'Activate global kill switch?' : 'Release global kill switch?'}</h3>
            <p>
              {confirming
                ? 'All new orders from every account will be rejected by pre-trade risk until this is released.'
                : 'New orders will be accepted again, subject to the usual limits.'}
            </p>
            <div className="actions">
              <button type="button" className={confirming ? 'danger' : 'primary'} onClick={() => void confirm()}>
                Confirm
              </button>
              <button type="button" className="ghost" onClick={() => setConfirming(null)}>
                Cancel
              </button>
            </div>
          </div>
        </div>
      ) : null}
    </section>
  );
}
