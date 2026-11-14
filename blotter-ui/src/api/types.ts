export type Side = 'BUY' | 'SELL';
export type OrderType = 'MARKET' | 'LIMIT';
export type TimeInForce = 'DAY' | 'IOC' | 'FOK' | 'GTC';
export type OrderState =
  | 'NEW'
  | 'PENDING_NEW'
  | 'WORKING'
  | 'PENDING_CANCEL'
  | 'PENDING_REPLACE'
  | 'PARTIALLY_FILLED'
  | 'FILLED'
  | 'CANCELED'
  | 'REJECTED'
  | 'EXPIRED';

export interface OrderView {
  id: string;
  clientOrderId: string;
  origClientOrderId: string | null;
  account: string;
  symbol: string;
  side: Side;
  orderType: OrderType;
  timeInForce: TimeInForce;
  qty: number;
  limitPrice: number | null;
  leavesQty: number;
  cumQty: number;
  avgPx: number;
  state: OrderState;
  rejectReason: string | null;
  venue: string | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface ExecutionView {
  id: string;
  execId: string;
  venue: string | null;
  execType: string;
  lastQty: number;
  lastPx: number;
  transactTime: string;
  rawFix: string | null;
}

export interface AuditView {
  id: number;
  at: string;
  actor: string;
  action: string;
  fromState: string | null;
  toState: string | null;
  detail: Record<string, unknown>;
}

export interface OrderDetailView {
  order: OrderView;
  executions: ExecutionView[];
  audit: AuditView[];
}

export interface PositionView {
  account: string;
  symbol: string;
  netQty: number;
  avgPx: number;
  realizedPnl: number;
  markPrice: number;
  unrealizedPnl: number;
}

export interface RiskLimitView {
  id: number;
  account: string;
  symbol: string | null;
  maxOrderNotional: number;
  maxPositionQty: number;
  maxOrderQty: number;
  fatFingerBps: number;
  enabled: boolean;
}

export interface KillSwitchState {
  global: boolean;
  accounts: string[];
}

export interface VenueView {
  id: string;
  sessionUp: boolean;
  quote: string;
  latencyMicros: number;
  rejectRate: string;
  capacity: string;
  sent: number;
  rejected: number;
}

export interface RejectSummary {
  total: number;
  byReason: Record<string, number>;
}

export interface AckLatency {
  count: number;
  p50Ms: number;
  p95Ms: number;
  p99Ms: number;
  maxMs: number;
  meanMs: number;
}

export interface MetricsSummary {
  time: string;
  ackLatency: AckLatency;
  rejectTotal: number;
  rejectsByReason: Record<string, number>;
  workingOrders: number;
  venues: Array<{ venue: string; sessionUp: boolean; sent: number; rejected: number }>;
  executions: number;
}

export interface NewOrderBody {
  clientOrderId: string;
  account: string;
  symbol: string;
  side: Side;
  orderType: OrderType;
  timeInForce: TimeInForce;
  qty: number;
  limitPrice: number | null;
  actor: string;
}

export interface OrderFilters {
  account?: string;
  symbol?: string;
  state?: string;
  since?: string;
  limit?: number;
}

export interface StreamOrderEvent {
  type: string;
  execType: string | null;
  order: OrderView;
  at: string;
}

export interface StreamKillSwitchEvent {
  type: 'KILL_SWITCH';
  global: boolean;
  accounts: string[];
  actor: string;
  at: string;
}
