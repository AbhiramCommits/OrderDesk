import { useCallback, useEffect, useReducer, useState } from 'react';
import {
  getKillSwitch,
  getMetricsSummary,
  getPositions,
  getRejectSummary,
  getRiskLimits,
  getVenues,
  listOrders,
  setKillSwitch as updateKillSwitch,
} from './api/client';
import type {
  KillSwitchState,
  MetricsSummary,
  OrderView,
  PositionView,
  RejectSummary,
  RiskLimitView,
  StreamKillSwitchEvent,
  StreamOrderEvent,
  VenueView,
} from './api/types';
import { HealthBar } from './components/HealthBar';
import { OrderBlotter } from './components/OrderBlotter';
import { OrderDetail } from './components/OrderDetail';
import { OrderTicket } from './components/OrderTicket';
import { PositionsPanel } from './components/PositionsPanel';
import { RiskPanel } from './components/RiskPanel';
import { useEventStream } from './hooks/useEventStream';
import { isTerminal } from './lib/format';
import { orderReducer } from './state/orderStore';

const emptyRejects: RejectSummary = { total: 0, byReason: {} };

export default function App(): JSX.Element {
  const [store, dispatch] = useReducer(orderReducer, { orders: [] });
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [positions, setPositions] = useState<PositionView[]>([]);
  const [limits, setLimits] = useState<RiskLimitView[]>([]);
  const [rejects, setRejects] = useState<RejectSummary>(emptyRejects);
  const [killSwitch, setKillSwitch] = useState<KillSwitchState>({ global: false, accounts: [] });
  const [venues, setVenues] = useState<VenueView[]>([]);
  const [metrics, setMetrics] = useState<MetricsSummary | null>(null);
  const [banner, setBanner] = useState<string | null>(null);

  const refreshAux = useCallback(async (): Promise<void> => {
    const [positionResult, limitResult, rejectResult, killResult, venueResult, metricResult] =
      await Promise.allSettled([
        getPositions(),
        getRiskLimits(),
        getRejectSummary(),
        getKillSwitch(),
        getVenues(),
        getMetricsSummary(),
      ]);
    if (positionResult.status === 'fulfilled') setPositions(positionResult.value);
    if (limitResult.status === 'fulfilled') setLimits(limitResult.value);
    if (rejectResult.status === 'fulfilled') setRejects(rejectResult.value);
    if (killResult.status === 'fulfilled') setKillSwitch(killResult.value);
    if (venueResult.status === 'fulfilled') setVenues(venueResult.value);
    if (metricResult.status === 'fulfilled') setMetrics(metricResult.value);
    setBanner(positionResult.status === 'rejected' ? 'Unable to reach the order service API.' : null);
  }, []);

  useEffect(() => {
    void refreshAux();
    const timer = window.setInterval(() => void refreshAux(), 4_000);
    return () => window.clearInterval(timer);
  }, [refreshAux]);

  useEffect(() => {
    listOrders({ limit: 500 })
      .then((orders) => dispatch({ type: 'snapshot', orders }))
      .catch(() => setBanner('Unable to load orders.'));
  }, []);

  const onOrderEvent = useCallback((event: StreamOrderEvent): void => {
    dispatch({ type: 'event', event });
  }, []);

  const onKillSwitchEvent = useCallback((event: StreamKillSwitchEvent): void => {
    setKillSwitch({ global: event.global, accounts: event.accounts });
  }, []);

  const stream = useEventStream({ onOrder: onOrderEvent, onKillSwitch: onKillSwitchEvent });

  const onCreated = useCallback((order: OrderView): void => {
    dispatch({ type: 'upsert', order });
    setSelectedId(order.id);
  }, []);

  const onUpdated = useCallback((order: OrderView): void => {
    dispatch({ type: 'upsert', order });
  }, []);

  const onSetKillSwitch = useCallback(
    async (enabled: boolean): Promise<void> => {
      const state = await updateKillSwitch({ scope: 'GLOBAL', enabled, actor: 'ui:risk' });
      setKillSwitch(state);
      await refreshAux();
    },
    [refreshAux],
  );

  const working = store.orders.filter((order) => !isTerminal(order.state)).length;
  const fills = store.orders.filter((order) => order.state === 'FILLED').length;

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark">OD</span>
          <div>
            <h1>OrderDesk</h1>
            <span className="muted">FIX 4.4 execution &amp; risk blotter</span>
          </div>
        </div>
        <div className="top-stats">
          <div>
            <span className="label">working</span>
            <strong>{working}</strong>
          </div>
          <div>
            <span className="label">filled</span>
            <strong>{fills}</strong>
          </div>
          <div>
            <span className="label">rejects</span>
            <strong>{rejects.total}</strong>
          </div>
        </div>
        <HealthBar venues={venues} metrics={metrics} connected={stream.connected} />
      </header>

      {banner ? <div className="banner">{banner}</div> : null}

      <div className={`workspace ${selectedId ? 'with-drawer' : ''}`}>
        <div className="main-column">
          <OrderBlotter orders={store.orders} selectedId={selectedId} onSelect={setSelectedId} />
          <div className="panel-row">
            <OrderTicket onCreated={onCreated} />
            <PositionsPanel positions={positions} />
          </div>
          <RiskPanel
            limits={limits}
            rejects={rejects}
            killSwitch={killSwitch}
            onSetKillSwitch={onSetKillSwitch}
          />
        </div>
        {selectedId ? (
          <OrderDetail orderId={selectedId} onUpdated={onUpdated} onClose={() => setSelectedId(null)} />
        ) : null}
      </div>
    </div>
  );
}
