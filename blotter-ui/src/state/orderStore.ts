import type { OrderView, StreamOrderEvent } from '../api/types';

export interface OrderStoreState {
  orders: OrderView[];
}

export type OrderStoreAction =
  | { type: 'snapshot'; orders: OrderView[] }
  | { type: 'upsert'; order: OrderView }
  | { type: 'event'; event: StreamOrderEvent }
  | { type: 'clear' };

export function orderReducer(state: OrderStoreState, action: OrderStoreAction): OrderStoreState {
  switch (action.type) {
    case 'snapshot':
      return { orders: mergeAll([], action.orders) };
    case 'upsert':
      return { orders: mergeAll(state.orders, [action.order]) };
    case 'event':
      return { orders: mergeAll(state.orders, [action.event.order]) };
    case 'clear':
      return { orders: [] };
    default:
      return state;
  }
}

export function mergeAll(existing: OrderView[], incoming: OrderView[]): OrderView[] {
  const byId = new Map<string, OrderView>();
  for (const order of existing) {
    byId.set(order.id, order);
  }
  for (const order of incoming) {
    const current = byId.get(order.id);
    byId.set(order.id, current ? newer(current, order) : order);
  }
  return Array.from(byId.values());
}

function newer(current: OrderView, next: OrderView): OrderView {
  if (next.version !== current.version) {
    return next.version > current.version ? next : current;
  }
  return next.updatedAt >= current.updatedAt ? next : current;
}
