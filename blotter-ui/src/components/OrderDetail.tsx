import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, amendOrder, cancelOrder, getOrder } from '../api/client';
import type { OrderDetailView, OrderView } from '../api/types';
import { isTerminal, money, quantity, stateClass, time } from '../lib/format';

interface Props {
  orderId: string;
  onUpdated: (order: OrderView) => void;
  onClose: () => void;
}

export function OrderDetail({ orderId, onUpdated, onClose }: Props): JSX.Element {
  const [detail, setDetail] = useState<OrderDetailView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [amendQty, setAmendQty] = useState('');
  const [amendPrice, setAmendPrice] = useState('');
  const initialised = useRef(false);

  useEffect(() => {
    initialised.current = false;
    setDetail(null);
    setActionError(null);
  }, [orderId]);

  const load = useCallback(async (): Promise<void> => {
    try {
      const result = await getOrder(orderId);
      setDetail(result);
      setError(null);
      if (!initialised.current) {
        initialised.current = true;
        setAmendQty(String(result.order.leavesQty));
        setAmendPrice(result.order.limitPrice === null ? '' : String(result.order.limitPrice));
      }
      onUpdated(result.order);
    } catch (e) {
      setError(e instanceof ApiError ? e.reason : e instanceof Error ? e.message : 'load failed');
    }
  }, [orderId, onUpdated]);

  useEffect(() => {
    void load();
    const timer = window.setInterval(() => void load(), 2_000);
    return () => window.clearInterval(timer);
  }, [load]);

  const doCancel = async (): Promise<void> => {
    if (!detail) return;
    setBusy(true);
    setActionError(null);
    try {
      const updated = await cancelOrder(detail.order.id, 'ui:trader');
      onUpdated(updated);
      await load();
    } catch (e) {
      setActionError(e instanceof ApiError ? e.reason : e instanceof Error ? e.message : 'cancel failed');
    } finally {
      setBusy(false);
    }
  };

  const doAmend = async (event: React.FormEvent): Promise<void> => {
    event.preventDefault();
    if (!detail) return;
    const qty = Number(amendQty);
    const price = Number(amendPrice);
    if (!Number.isFinite(qty) || qty <= 0) {
      setActionError('amend quantity must be positive');
      return;
    }
    if (detail.order.orderType === 'LIMIT' && (!Number.isFinite(price) || price <= 0)) {
      setActionError('amend limit price must be positive');
      return;
    }
    setBusy(true);
    setActionError(null);
    try {
      const updated = await amendOrder(detail.order.id, qty, price, 'ui:analyst');
      onUpdated(updated);
      await load();
    } catch (e) {
      setActionError(e instanceof ApiError ? e.reason : e instanceof Error ? e.message : 'amend failed');
    } finally {
      setBusy(false);
    }
  };

  const order = detail?.order;
  const terminal = order ? isTerminal(order.state) : true;
  const amendable = order?.state === 'WORKING' || order?.state === 'PARTIALLY_FILLED';
  const cancelable = amendable || order?.state === 'PENDING_REPLACE';

  return (
    <aside className="drawer" aria-label="order detail">
      <div className="drawer-head">
        <div>
          <h2>Order Detail</h2>
          {order ? (
            <div className="muted mono">
              {order.clientOrderId} · {order.account} · {order.symbol}
            </div>
          ) : null}
        </div>
        <button type="button" className="ghost" onClick={onClose} aria-label="close detail">
          Close
        </button>
      </div>

      {error ? <div className="error inline">{error}</div> : null}
      {!order ? (
        <div className="empty">Loading order...</div>
      ) : (
        <>
          <div className="summary-grid">
            <div>
              <span className="label">State</span>
              <span className={stateClass(order.state)}>{order.state}</span>
            </div>
            <div>
              <span className="label">Qty / Leaves / Cum</span>
              <span>
                {quantity(order.qty)} / {quantity(order.leavesQty)} / {quantity(order.cumQty)}
              </span>
            </div>
            <div>
              <span className="label">Avg Px</span>
              <span>{money(order.avgPx)}</span>
            </div>
            <div>
              <span className="label">Limit</span>
              <span>{money(order.limitPrice)}</span>
            </div>
            <div>
              <span className="label">Venue</span>
              <span>{order.venue ?? '-'}</span>
            </div>
            <div>
              <span className="label">Created</span>
              <span>{time(order.createdAt)}</span>
            </div>
          </div>

          {order.rejectReason ? <div className="error inline">{order.rejectReason}</div> : null}
          {actionError ? <div className="error inline" role="alert">{actionError}</div> : null}

          <div className="actions">
            <button type="button" onClick={() => void doCancel()} disabled={!cancelable || busy}>
              Cancel Order
            </button>
            <form onSubmit={(event) => void doAmend(event)} className="amend-form">
              <input
                aria-label="amend quantity"
                value={amendQty}
                onChange={(event) => setAmendQty(event.target.value)}
                placeholder="qty"
              />
              <input
                aria-label="amend limit price"
                value={amendPrice}
                onChange={(event) => setAmendPrice(event.target.value)}
                placeholder="limit px"
              />
              <button type="submit" disabled={!amendable || busy}>
                Amend
              </button>
            </form>
          </div>
          {terminal ? <div className="muted">Terminal order — no further actions.</div> : null}

          <h3>Executions</h3>
          {detail.executions.length === 0 ? (
            <div className="empty">No executions yet.</div>
          ) : (
            <table className="mini-table">
              <thead>
                <tr>
                  <th>Time</th>
                  <th>Venue</th>
                  <th>Type</th>
                  <th>Qty</th>
                  <th>Px</th>
                  <th>Exec ID</th>
                </tr>
              </thead>
              <tbody>
                {detail.executions.map((execution) => (
                  <tr key={execution.id + execution.execId} title={execution.rawFix ?? ''}>
                    <td>{time(execution.transactTime)}</td>
                    <td>{execution.venue ?? '-'}</td>
                    <td>{execution.execType}</td>
                    <td>{quantity(execution.lastQty)}</td>
                    <td>{money(execution.lastPx)}</td>
                    <td className="mono small">{execution.execId}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}

          <h3>Audit Trail</h3>
          <ol className="timeline">
            {detail.audit.map((entry) => (
              <li key={entry.id}>
                <div className="timeline-head">
                  <span className="mono small">{time(entry.at)}</span>
                  <span>{entry.actor}</span>
                  <strong>{entry.action}</strong>
                  <span className="muted">
                    {entry.fromState ?? '—'} → {entry.toState ?? '—'}
                  </span>
                </div>
                {Object.keys(entry.detail).length > 0 ? (
                  <pre className="detail-json">{JSON.stringify(entry.detail)}</pre>
                ) : null}
              </li>
            ))}
          </ol>
        </>
      )}
    </aside>
  );
}
