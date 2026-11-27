/* ============================================================
   Selected-event store (route-param driven, persisted)
   ============================================================ */
import { reactive } from 'vue';
import type { EventSummary } from '../api/types';

const STORAGE_KEY = 'lixu_event_id';

export const eventState = reactive<{ selectedId: string | null; list: EventSummary[] }>({
  selectedId: localStorage.getItem(STORAGE_KEY),
  list: [],
});

export function syncEventList(list: EventSummary[]) {
  eventState.list = list;
  // keep selected valid
  if (eventState.selectedId && !list.some((e) => e.id === eventState.selectedId)) {
    eventState.selectedId = list[0]?.id ?? null;
    persistSelected();
  }
  if (!eventState.selectedId && list.length) {
    eventState.selectedId = list[0]?.id ?? null;
    persistSelected();
  }
}

export function selectEvent(id: string | null) {
  eventState.selectedId = id;
  persistSelected();
}

function persistSelected() {
  if (eventState.selectedId) localStorage.setItem(STORAGE_KEY, eventState.selectedId);
  else localStorage.removeItem(STORAGE_KEY);
}

export function findEvent(id: string | null | undefined): EventSummary | undefined {
  if (!id) return undefined;
  return eventState.list.find((e) => e.id === id);
}
