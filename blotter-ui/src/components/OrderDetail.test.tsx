import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { amendOrder, cancelOrder, getOrder } from '../api/client';
import type { OrderDetailView, OrderView } from '../api/types';
import { OrderDetail } from './OrderDetail';

vi.mock('../api/client', () => ({
  getOrder: vi.fn(),
  cancelOrder: vi.fn(),
  amendOrder: vi.fn(),
  ApiError: class ApiError extends Error {
    readonly status: number;
    readonly reason: string;

    constructor(status: number, reason: string) {
      super(reason);
      this.status = status;
      this.reason = reason;
    }
  },
}));

const order: OrderView = {
  id: 'order-1',
  clientOrderId: 'CO-TEST',
  origClientOrderId: null,
  account: 'ACC-1',
  symbol: 'AAPL',
  side: 'BUY',
  orderType: 'LIMIT',
  timeInForce: 'DAY',
  qty: 100,
  limitPrice: 100.5,
  leavesQty: 10,
  cumQty: 90,
  avgPx: 100.2,
  state: 'PARTIALLY_FILLED',
  rejectReason: null,
  venue: 'VENUE-C',
  createdAt: '2026-01-01T10:00:00Z',
  updatedAt: '2026-01-01T10:00:01Z',
  version: 3,
};

const detail: OrderDetailView = {
  order,
  executions: [
    {
      id: 'e1',
      execId: 'VENUE-C-1',
      venue: 'VENUE-C',
      execType: 'PARTIAL_FILL',
      lastQty: 90,
      lastPx: 100.2,
      transactTime: '2026-01-01T10:00:01Z',
      rawFix: '8=FIX.4.4|35=8|150=1|',
    },
  ],
  audit: [
    {
      id: 1,
      at: '2026-01-01T10:00:00Z',
      actor: 'ui:trader',
      action: 'NEW',
      fromState: null,
      toState: 'NEW',
      detail: { symbol: 'AAPL' },
    },
  ],
};

describe('OrderDetail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(getOrder).mockResolvedValue(detail);
    vi.mocked(cancelOrder).mockResolvedValue({ ...order, state: 'PENDING_CANCEL' });
    vi.mocked(amendOrder).mockResolvedValue({ ...order, qty: 120, limitPrice: 100.5 });
  });

  it('loads the audit trail and executions', async () => {
    render(<OrderDetail orderId="order-1" onUpdated={vi.fn()} onClose={vi.fn()} />);

    expect(await screen.findByText(/CO-TEST/)).toBeInTheDocument();
    expect(screen.getByText('PARTIAL_FILL')).toBeInTheDocument();
    expect(screen.getAllByText('90').length).toBeGreaterThan(0);
    await waitFor(() => expect(screen.getByLabelText('amend quantity')).toHaveValue('10'));
  });

  it('cancels through the REST client and reports the update', async () => {
    const onUpdated = vi.fn();
    const user = userEvent.setup();
    render(<OrderDetail orderId="order-1" onUpdated={onUpdated} onClose={vi.fn()} />);

    const cancel = await screen.findByRole('button', { name: 'Cancel Order' });
    await user.click(cancel);

    await waitFor(() => expect(cancelOrder).toHaveBeenCalledWith('order-1', 'ui:trader'));
    expect(onUpdated).toHaveBeenCalledWith(expect.objectContaining({ state: 'PENDING_CANCEL' }));
  });

  it('amends quantity and price through the REST client', async () => {
    const user = userEvent.setup();
    render(<OrderDetail orderId="order-1" onUpdated={vi.fn()} onClose={vi.fn()} />);

    const qty = await screen.findByLabelText('amend quantity');
    await user.clear(qty);
    await user.type(qty, '120');
    const price = screen.getByLabelText('amend limit price');
    await user.clear(price);
    await user.type(price, '100.5');
    await user.click(screen.getByRole('button', { name: 'Amend' }));

    await waitFor(() => expect(amendOrder).toHaveBeenCalledWith('order-1', 120, 100.5, 'ui:analyst'));
  });

  it('shows the risk reject reason inline when cancel is blocked', async () => {
    vi.mocked(cancelOrder).mockRejectedValue(new Error('RISK_REJECT KILL_SWITCH_GLOBAL: blocked'));
    const user = userEvent.setup();
    render(<OrderDetail orderId="order-1" onUpdated={vi.fn()} onClose={vi.fn()} />);

    const cancel = await screen.findByRole('button', { name: 'Cancel Order' });
    await user.click(cancel);

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('RISK_REJECT KILL_SWITCH_GLOBAL');
  });
});
