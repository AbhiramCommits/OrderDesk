import { describe, expect, it } from 'vitest';
import type { OrderView } from '../api/types';
import { mergeAll, orderReducer } from './orderStore';

const base: OrderView = {
  id: 'order-1',
  clientOrderId: 'CO-1',
  origClientOrderId: null,
  account: 'ACC-1',
  symbol: 'AAPL',
  side: 'BUY',
  orderType: 'LIMIT',
  timeInForce: 'DAY',
  qty: 100,
  limitPrice: 100.05,
  leavesQty: 100,
  cumQty: 0,
  avgPx: 0,
  state: 'PENDING_NEW',
  rejectReason: null,
  venue: null,
  createdAt: '2026-01-01T10:00:00Z',
  updatedAt: '2026-01-01T10:00:00Z',
  version: 1,
};

function order(overrides: Partial<OrderView>): OrderView {
  return { ...base, ...overrides };
}

describe('orderReducer', () => {
  it('loads a snapshot', () => {
    const state = orderReducer({ orders: [] }, { type: 'snapshot', orders: [base] });
    expect(state.orders).toHaveLength(1);
    expect(state.orders[0].clientOrderId).toBe('CO-1');
  });

  it('upserts a newer version and keeps unrelated orders', () => {
    const other = order({ id: 'order-2', clientOrderId: 'CO-2' });
    const working = order({ state: 'WORKING', updatedAt: '2026-01-01T10:00:01Z', version: 2 });
    const state = orderReducer({ orders: [base, other] }, { type: 'upsert', order: working });

    expect(state.orders).toHaveLength(2);
    expect(state.orders.find((o) => o.id === 'order-1')?.state).toBe('WORKING');
  });

  it('ignores an older snapshot for the same order', () => {
    const working = order({ state: 'WORKING', updatedAt: '2026-01-01T10:00:05Z', version: 4 });
    const state = orderReducer({ orders: [working] }, { type: 'upsert', order: base });

    expect(state.orders[0].state).toBe('WORKING');
    expect(state.orders[0].version).toBe(4);
  });

  it('applies an SSE order event', () => {
    const filled = order({ state: 'FILLED', cumQty: 100, leavesQty: 0, version: 5 });
    const state = orderReducer({ orders: [base] }, {
      type: 'event',
      event: { type: 'EXECUTION', execType: 'FILL', order: filled, at: '2026-01-01T10:00:02Z' },
    });

    expect(state.orders[0].state).toBe('FILLED');
    expect(state.orders[0].leavesQty).toBe(0);
  });

  it('merges batches without dropping existing rows', () => {
    const merged = mergeAll([base], [order({ id: 'order-3', clientOrderId: 'CO-3', version: 1 })]);
    expect(merged.map((o) => o.id)).toEqual(['order-1', 'order-3']);
  });

  it('clears the blotter', () => {
    expect(orderReducer({ orders: [base] }, { type: 'clear' }).orders).toHaveLength(0);
  });
});
