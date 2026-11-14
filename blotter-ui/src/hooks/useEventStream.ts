import { useEffect, useRef, useState } from 'react';
import type { StreamKillSwitchEvent, StreamOrderEvent } from '../api/types';

export interface StreamHandlers {
  onOrder: (event: StreamOrderEvent) => void;
  onKillSwitch: (event: StreamKillSwitchEvent) => void;
}

export function useEventStream(handlers: StreamHandlers): { connected: boolean } {
  const handlersRef = useRef(handlers);
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    handlersRef.current = handlers;
  }, [handlers]);

  useEffect(() => {
    let source: EventSource | null = null;
    let retryTimer: number | undefined;
    let attempt = 0;
    let disposed = false;

    const connect = (): void => {
      if (disposed) return;
      source = new EventSource('/api/stream/events');

      source.onopen = () => {
        attempt = 0;
        setConnected(true);
      };

      source.onerror = () => {
        setConnected(false);
        source?.close();
        const delay = Math.min(30_000, 1_000 * 2 ** attempt);
        attempt += 1;
        retryTimer = window.setTimeout(connect, delay);
      };

      source.addEventListener('order', (raw: MessageEvent<string>) => {
        handlersRef.current.onOrder(JSON.parse(raw.data) as StreamOrderEvent);
      });

      source.addEventListener('risk', (raw: MessageEvent<string>) => {
        handlersRef.current.onOrder(JSON.parse(raw.data) as StreamOrderEvent);
      });

      source.addEventListener('kill-switch', (raw: MessageEvent<string>) => {
        handlersRef.current.onKillSwitch(JSON.parse(raw.data) as StreamKillSwitchEvent);
      });
    };

    connect();
    return () => {
      disposed = true;
      source?.close();
      if (retryTimer !== undefined) {
        window.clearTimeout(retryTimer);
      }
    };
  }, []);

  return { connected };
}
