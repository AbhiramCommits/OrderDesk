import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { StreamKillSwitchEvent, StreamOrderEvent } from '../api/types';
import { useEventStream } from './useEventStream';

type Listener = (event: MessageEvent<string>) => void;

class MockEventSource {
  static instances: MockEventSource[] = [];

  readonly url: string;
  onopen: (() => void) | null = null;
  onerror: (() => void) | null = null;
  closed = false;
  private readonly listeners = new Map<string, Listener>();

  constructor(url: string) {
    this.url = url;
    MockEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: Listener): void {
    this.listeners.set(type, listener);
  }

  close(): void {
    this.closed = true;
  }

  open(): void {
    this.onopen?.();
  }

  fail(): void {
    this.onerror?.();
  }

  emit(type: string, payload: unknown): void {
    const listener = this.listeners.get(type);
    listener?.(new MessageEvent('message', { data: JSON.stringify(payload) }));
  }

  static reset(): void {
    MockEventSource.instances = [];
  }
}

describe('useEventStream', () => {
  beforeEach(() => {
    MockEventSource.reset();
    vi.stubGlobal('EventSource', MockEventSource);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it('parses order and kill-switch events', () => {
    const onOrder = vi.fn();
    const onKillSwitch = vi.fn();
    const { result } = renderHook(() => useEventStream({ onOrder, onKillSwitch }));

    const source = MockEventSource.instances[0];
    expect(source.url).toBe('/api/stream/events');

    act(() => source.open());
    expect(result.current.connected).toBe(true);

    const event: StreamOrderEvent = {
      type: 'EXECUTION',
      execType: 'FILL',
      order: {
        id: 'o1',
        clientOrderId: 'CO-1',
        origClientOrderId: null,
        account: 'ACC-1',
        symbol: 'AAPL',
        side: 'BUY',
        orderType: 'LIMIT',
        timeInForce: 'DAY',
        qty: 100,
        limitPrice: 100,
        leavesQty: 0,
        cumQty: 100,
        avgPx: 100,
        state: 'FILLED',
        rejectReason: null,
        venue: 'VENUE-A',
        createdAt: '2026-01-01T10:00:00Z',
        updatedAt: '2026-01-01T10:00:01Z',
        version: 3,
      },
      at: '2026-01-01T10:00:01Z',
    };
    const kill: StreamKillSwitchEvent = {
      type: 'KILL_SWITCH',
      global: true,
      accounts: [],
      actor: 'ui:risk',
      at: '2026-01-01T10:00:02Z',
    };

    act(() => {
      source.emit('order', event);
      source.emit('risk', event);
      source.emit('kill-switch', kill);
    });

    expect(onOrder).toHaveBeenCalledTimes(2);
    expect(onOrder).toHaveBeenCalledWith(event);
    expect(onKillSwitch).toHaveBeenCalledWith(kill);
  });

  it('reconnects with exponential backoff after an error', () => {
    vi.useFakeTimers();
    renderHook(() => useEventStream({ onOrder: vi.fn(), onKillSwitch: vi.fn() }));

    const first = MockEventSource.instances[0];
    act(() => first.fail());
    expect(first.closed).toBe(true);

    act(() => {
      vi.advanceTimersByTime(1_000);
    });
    expect(MockEventSource.instances).toHaveLength(2);

    const second = MockEventSource.instances[1];
    act(() => second.fail());
    act(() => {
      vi.advanceTimersByTime(2_000);
    });
    expect(MockEventSource.instances).toHaveLength(3);
  });

  it('closes the stream on unmount', () => {
    const { unmount } = renderHook(() => useEventStream({ onOrder: vi.fn(), onKillSwitch: vi.fn() }));
    const source = MockEventSource.instances[0];

    unmount();
    expect(source.closed).toBe(true);
  });
});
