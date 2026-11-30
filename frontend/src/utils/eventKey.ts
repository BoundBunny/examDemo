import { computed } from 'vue';
import { useRoute } from 'vue-router';
import { eventState } from '../stores/events';

/**
 * Event-scoped routes accept either the immutable UUID or the human-readable
 * event code (for example `grad2026`). API calls and realtime topics still use
 * the UUID; this helper resolves the route key to the canonical event id.
 */
export function useEventId() {
  const route = useRoute();
  return computed(() => {
    const raw = String(route.params.eventId ?? '');
    const event = eventState.list.find((e) => e.id === raw || e.code === raw);
    return event?.id || raw;
  });
}

export function eventRouteKey(event: { id: string; code?: string | null } | null | undefined): string {
  return event?.code || event?.id || '';
}
