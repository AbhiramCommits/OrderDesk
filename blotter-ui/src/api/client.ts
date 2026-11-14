import type {
  KillSwitchState,
  MetricsSummary,
  NewOrderBody,
  OrderDetailView,
  OrderFilters,
  OrderView,
  PositionView,
  RejectSummary,
  RiskLimitView,
  VenueView,
} from './types';

export class ApiError extends Error {
  readonly status: number;
  readonly reason: string;

  constructor(status: number, reason: string) {
    super(reason);
    this.name = 'ApiError';
    this.status = status;
    this.reason = reason;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers);
  if (init?.body !== undefined) {
    headers.set('Content-Type', 'application/json');
  }
  const response = await fetch(`/api${path}`, { ...init, headers });
  if (!response.ok) {
    let reason = response.statusText;
    try {
      const body = (await response.json()) as { reason?: string; error?: string };
      reason = body.reason ?? body.error ?? reason;
    } catch {
      // response had no JSON body
    }
    throw new ApiError(response.status, reason);
  }
  return (await response.json()) as T;
}

export function listOrders(filters: OrderFilters = {}): Promise<OrderView[]> {
  const params = new URLSearchParams();
  if (filters.account) params.set('account', filters.account);
  if (filters.symbol) params.set('symbol', filters.symbol);
  if (filters.state) params.set('state', filters.state);
  if (filters.since) params.set('since', filters.since);
  if (filters.limit) params.set('limit', String(filters.limit));
  const query = params.toString();
  return request<OrderView[]>(`/orders${query ? `?${query}` : ''}`);
}

export function getOrder(id: string): Promise<OrderDetailView> {
  return request<OrderDetailView>(`/orders/${id}`);
}

export function createOrder(body: NewOrderBody): Promise<OrderView> {
  return request<OrderView>('/orders', { method: 'POST', body: JSON.stringify(body) });
}

export function cancelOrder(id: string, actor: string): Promise<OrderView> {
  return request<OrderView>(`/orders/${id}/cancel`, {
    method: 'POST',
    body: JSON.stringify({ actor, reason: 'blotter cancel' }),
  });
}

export function amendOrder(
  id: string,
  qty: number,
  limitPrice: number,
  actor: string,
): Promise<OrderView> {
  return request<OrderView>(`/orders/${id}/amend`, {
    method: 'POST',
    body: JSON.stringify({ qty, limitPrice, actor }),
  });
}

export function getPositions(): Promise<PositionView[]> {
  return request<PositionView[]>('/positions');
}

export function getRiskLimits(): Promise<RiskLimitView[]> {
  return request<RiskLimitView[]>('/risk/limits');
}

export function getRejectSummary(): Promise<RejectSummary> {
  return request<RejectSummary>('/risk/rejects');
}

export function getKillSwitch(): Promise<KillSwitchState> {
  return request<KillSwitchState>('/risk/kill-switch');
}

export function setKillSwitch(body: {
  scope: 'GLOBAL' | 'ACCOUNT';
  account?: string;
  enabled: boolean;
  actor: string;
}): Promise<KillSwitchState> {
  return request<KillSwitchState>('/risk/kill-switch', { method: 'POST', body: JSON.stringify(body) });
}

export function getVenues(): Promise<VenueView[]> {
  return request<VenueView[]>('/venues');
}

export function getMetricsSummary(): Promise<MetricsSummary> {
  return request<MetricsSummary>('/metrics/summary');
}
