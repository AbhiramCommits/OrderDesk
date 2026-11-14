import { useMemo, useRef, useState } from 'react';
import { useVirtualizer } from '@tanstack/react-virtual';
import type { OrderView } from '../api/types';
import { money, quantity, stateClass, time } from '../lib/format';

type SortKey = 'clientOrderId' | 'symbol' | 'side' | 'qty' | 'state' | 'updatedAt';

interface Props {
  orders: OrderView[];
  selectedId: string | null;
  onSelect: (id: string) => void;
}

const COLUMNS = '1.3fr 0.7fr 0.6fr 0.7fr 0.7fr 0.7fr 0.8fr 1fr 0.8fr 0.8fr';

export function OrderBlotter({ orders, selectedId, onSelect }: Props): JSX.Element {
  const [search, setSearch] = useState('');
  const [stateFilter, setStateFilter] = useState('');
  const [accountFilter, setAccountFilter] = useState('');
  const [sort, setSort] = useState<{ key: SortKey; dir: 'asc' | 'desc' }>({
    key: 'updatedAt',
    dir: 'desc',
  });
  const scrollRef = useRef<HTMLDivElement>(null);

  const accounts = useMemo(
    () => Array.from(new Set(orders.map((order) => order.account))).sort(),
    [orders],
  );

  const filtered = useMemo(() => {
    const rows = orders.filter((order) => {
      if (stateFilter && order.state !== stateFilter) return false;
      if (accountFilter && order.account !== accountFilter) return false;
      if (search) {
        const needle = search.toLowerCase();
        const haystack = `${order.clientOrderId} ${order.symbol} ${order.venue ?? ''}`.toLowerCase();
        if (!haystack.includes(needle)) return false;
      }
      return true;
    });
    return [...rows].sort((a, b) => {
      let comparison: number;
      switch (sort.key) {
        case 'clientOrderId':
          comparison = a.clientOrderId.localeCompare(b.clientOrderId);
          break;
        case 'symbol':
          comparison = a.symbol.localeCompare(b.symbol);
          break;
        case 'side':
          comparison = a.side.localeCompare(b.side);
          break;
        case 'qty':
          comparison = a.qty - b.qty;
          break;
        case 'state':
          comparison = a.state.localeCompare(b.state);
          break;
        default:
          comparison = a.updatedAt.localeCompare(b.updatedAt);
      }
      return sort.dir === 'asc' ? comparison : -comparison;
    });
  }, [orders, search, stateFilter, accountFilter, sort]);

  const virtualizer = useVirtualizer({
    count: filtered.length,
    getScrollElement: () => scrollRef.current,
    estimateSize: () => 36,
    overscan: 10,
  });

  const toggleSort = (key: SortKey): void => {
    setSort((current) =>
      current.key === key
        ? { key, dir: current.dir === 'asc' ? 'desc' : 'asc' }
        : { key, dir: 'asc' },
    );
  };

  const header = (key: SortKey, label: string): JSX.Element => (
    <button type="button" className="col-header" onClick={() => toggleSort(key)}>
      {label}
      {sort.key === key ? (sort.dir === 'asc' ? ' ^' : ' v') : ''}
    </button>
  );

  return (
    <section className="panel blotter">
      <div className="panel-head">
        <h2>Order Blotter</h2>
        <div className="filters">
          <input
            aria-label="search orders"
            placeholder="search clOrdId / symbol / venue"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
          <select
            aria-label="account filter"
            value={accountFilter}
            onChange={(event) => setAccountFilter(event.target.value)}
          >
            <option value="">all accounts</option>
            {accounts.map((account) => (
              <option key={account} value={account}>
                {account}
              </option>
            ))}
          </select>
          <select
            aria-label="state filter"
            value={stateFilter}
            onChange={(event) => setStateFilter(event.target.value)}
          >
            <option value="">all states</option>
            {['PENDING_NEW', 'WORKING', 'PARTIALLY_FILLED', 'PENDING_CANCEL', 'PENDING_REPLACE',
              'FILLED', 'CANCELED', 'REJECTED', 'EXPIRED'].map((state) => (
              <option key={state} value={state}>
                {state}
              </option>
            ))}
          </select>
          <span className="muted">{filtered.length} orders</span>
        </div>
      </div>

      <div className="blotter-grid header-row" style={{ gridTemplateColumns: COLUMNS }}>
        {header('clientOrderId', 'Client Order ID')}
        {header('symbol', 'Symbol')}
        {header('side', 'Side')}
        {header('qty', 'Qty')}
        <span className="col-header">Leaves</span>
        <span className="col-header">Cum</span>
        <span className="col-header">Avg Px</span>
        {header('state', 'State')}
        <span className="col-header">Venue</span>
        {header('updatedAt', 'Updated')}
      </div>

      <div className="blotter-scroll" ref={scrollRef}>
        {filtered.length === 0 ? (
          <div className="empty">No orders yet — send one from the ticket or FIX.</div>
        ) : (
          <div style={{ height: virtualizer.getTotalSize(), position: 'relative' }}>
            {virtualizer.getVirtualItems().map((virtualRow) => {
              const order = filtered[virtualRow.index];
              return (
                <div
                  key={order.id}
                  className={`blotter-grid blotter-row ${selectedId === order.id ? 'selected' : ''}`}
                  style={{
                    gridTemplateColumns: COLUMNS,
                    position: 'absolute',
                    top: 0,
                    left: 0,
                    width: '100%',
                    height: virtualRow.size,
                    transform: `translateY(${virtualRow.start}px)`,
                  }}
                  onClick={() => onSelect(order.id)}
                  role="row"
                  tabIndex={0}
                  onKeyDown={(event) => {
                    if (event.key === 'Enter') onSelect(order.id);
                  }}
                >
                  <span className="mono">{order.clientOrderId}</span>
                  <span>{order.symbol}</span>
                  <span className={order.side === 'BUY' ? 'buy' : 'sell'}>{order.side}</span>
                  <span>{quantity(order.qty)}</span>
                  <span>{quantity(order.leavesQty)}</span>
                  <span>{quantity(order.cumQty)}</span>
                  <span>{money(order.avgPx)}</span>
                  <span className={stateClass(order.state)}>{order.state}</span>
                  <span>{order.venue ?? '-'}</span>
                  <span className="muted">{time(order.updatedAt)}</span>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </section>
  );
}
