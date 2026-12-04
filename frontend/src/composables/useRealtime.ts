/* ============================================================
   STOMP realtime composable
   Connects to /ws with the bearer token, subscribes to a topic,
   auto-reconnects. Degrades gracefully (reports connected=false)
   when the backend socket is unavailable.
   ============================================================ */
import { onBeforeUnmount, ref, shallowRef, toValue, watch, type MaybeRefOrGetter } from 'vue';
import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs';
import { getAccessToken } from '../api/client';

export interface RealtimeOptions {
  /** A topic string, or a getter/ref resolved when (re)subscribing. */
  topic: MaybeRefOrGetter<string | null>;
  autoConnect?: boolean;
}

export function useRealtime<T = unknown>(opts: RealtimeOptions) {
  const connected = ref(false);
  const lastMessage = shallowRef<T | null>(null);
  const error = ref<string | null>(null);

  let client: Client | null = null;
  let sub: StompSubscription | null = null;

  function resolveTopic(): string | null {
    return toValue(opts.topic) || null;
  }

  function wsUrl(): string {
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${proto}//${location.host}/ws`;
  }

  function subscribe() {
    const topic = resolveTopic();
    if (sub) {
      try {
        sub.unsubscribe();
      } catch {
        /* ignore */
      }
      sub = null;
    }
    lastMessage.value = null;
    if (!client || !client.connected || !topic) return;
    const activeClient = client;
    sub = client.subscribe(topic, (msg: IMessage) => {
      if (client !== activeClient || resolveTopic() !== topic) return;
      try {
        lastMessage.value = JSON.parse(msg.body) as T;
      } catch {
        lastMessage.value = msg.body as unknown as T;
      }
    });
  }

  function connect() {
    if (client) {
      if (client.connected) subscribe();
      return;
    }
    client = new Client({
      brokerURL: wsUrl(),
      beforeConnect: () => {
        const token = getAccessToken();
        if (client) client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {};
      },
      reconnectDelay: 4000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      debug: () => {},
      onConnect: () => {
        connected.value = true;
        error.value = null;
        subscribe();
      },
      onDisconnect: () => {
        connected.value = false;
      },
      onWebSocketClose: () => {
        connected.value = false;
      },
      onStompError: (frame) => {
        error.value = frame.headers['message'] || 'STOMP error';
      },
    });
    try {
      client.activate();
    } catch (e) {
      error.value = (e as Error).message;
    }
  }

  function disconnect() {
    try {
      sub?.unsubscribe();
    } catch {
      /* ignore */
    }
    sub = null;
    if (client) {
      client.deactivate();
      client = null;
    }
    connected.value = false;
  }

  // Re-subscribe whenever the resolved topic changes and we're connected.
  watch(
    () => resolveTopic(),
    (topic) => {
      if (connected.value) subscribe();
    },
  );

  if (opts.autoConnect !== false) connect();
  onBeforeUnmount(disconnect);

  return { connected, lastMessage, error, connect, disconnect };
}
