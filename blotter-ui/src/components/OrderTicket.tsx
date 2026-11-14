import { useState } from 'react';
import { ApiError, createOrder } from '../api/client';
import type { OrderType, OrderView, Side, TimeInForce } from '../api/types';
import { stateClass } from '../lib/format';

interface Props {
  onCreated: (order: OrderView) => void;
}

interface FormState {
  account: string;
  symbol: string;
  side: Side;
  orderType: OrderType;
  timeInForce: TimeInForce;
  qty: string;
  limitPrice: string;
}

const initial: FormState = {
  account: 'ACC-1',
  symbol: 'AAPL',
  side: 'BUY',
  orderType: 'LIMIT',
  timeInForce: 'DAY',
  qty: '100',
  limitPrice: '100.05',
};

export function OrderTicket({ onCreated }: Props): JSX.Element {
  const [form, setForm] = useState<FormState>(initial);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<OrderView | null>(null);
  const [busy, setBusy] = useState(false);

  const update = <K extends keyof FormState>(key: K, value: FormState[K]): void => {
    setForm((current) => ({ ...current, [key]: value }));
  };

  const validate = (): string | null => {
    if (!form.account.trim()) return 'account is required';
    if (!form.symbol.trim()) return 'symbol is required';
    const qty = Number(form.qty);
    if (!Number.isFinite(qty) || qty <= 0) return 'quantity must be positive';
    if (form.orderType === 'LIMIT') {
      const price = Number(form.limitPrice);
      if (!Number.isFinite(price) || price <= 0) return 'limit price must be positive';
    }
    return null;
  };

  const submit = async (event: React.FormEvent): Promise<void> => {
    event.preventDefault();
    const validation = validate();
    if (validation) {
      setError(validation);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const order = await createOrder({
        clientOrderId: `UI-${Date.now().toString(36).toUpperCase()}`,
        account: form.account.trim(),
        symbol: form.symbol.trim().toUpperCase(),
        side: form.side,
        orderType: form.orderType,
        timeInForce: form.timeInForce,
        qty: Number(form.qty),
        limitPrice: form.orderType === 'LIMIT' ? Number(form.limitPrice) : null,
        actor: 'ui:trader',
      });
      setResult(order);
      onCreated(order);
    } catch (e) {
      setError(e instanceof ApiError ? e.reason : e instanceof Error ? e.message : 'order failed');
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="panel ticket">
      <div className="panel-head">
        <h2>Order Ticket</h2>
      </div>
      <form onSubmit={(event) => void submit(event)}>
        <div className="form-grid">
          <label>
            Account
            <input value={form.account} onChange={(e) => update('account', e.target.value)} />
          </label>
          <label>
            Symbol
            <input value={form.symbol} onChange={(e) => update('symbol', e.target.value.toUpperCase())} />
          </label>
          <label>
            Side
            <select value={form.side} onChange={(e) => update('side', e.target.value as Side)}>
              <option value="BUY">BUY</option>
              <option value="SELL">SELL</option>
            </select>
          </label>
          <label>
            Type
            <select value={form.orderType} onChange={(e) => update('orderType', e.target.value as OrderType)}>
              <option value="LIMIT">LIMIT</option>
              <option value="MARKET">MARKET</option>
            </select>
          </label>
          <label>
            TIF
            <select
              value={form.timeInForce}
              onChange={(e) => update('timeInForce', e.target.value as TimeInForce)}
            >
              <option value="DAY">DAY</option>
              <option value="IOC">IOC</option>
              <option value="FOK">FOK</option>
              <option value="GTC">GTC</option>
            </select>
          </label>
          <label>
            Quantity
            <input value={form.qty} onChange={(e) => update('qty', e.target.value)} inputMode="decimal" />
          </label>
          <label>
            Limit Price
            <input
              value={form.limitPrice}
              onChange={(e) => update('limitPrice', e.target.value)}
              inputMode="decimal"
              disabled={form.orderType !== 'LIMIT'}
            />
          </label>
        </div>
        <button type="submit" className="primary" disabled={busy}>
          {busy ? 'Sending...' : 'Send Order'}
        </button>
        {error ? <div className="error inline">{error}</div> : null}
        {result ? (
          <div className="ticket-result">
            <span className="mono">{result.clientOrderId}</span>
            <span className={stateClass(result.state)}>{result.state}</span>
            {result.rejectReason ? <div className="error">{result.rejectReason}</div> : null}
          </div>
        ) : null}
      </form>
    </section>
  );
}
