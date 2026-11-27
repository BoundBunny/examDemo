/* ============================================================
   Toast composable — global reactive queue
   ============================================================ */
import { reactive } from 'vue';
import { ApiError } from '../api/client';

export type ToastKind = 'success' | 'error' | 'info' | 'warn';

export interface ToastItem {
  id: number;
  kind: ToastKind;
  message: string;
}

let seq = 0;

export const toasts = reactive<ToastItem[]>([]);

function push(kind: ToastKind, message: string, ttl = 3600) {
  const id = ++seq;
  toasts.push({ id, kind, message });
  if (ttl > 0) {
    setTimeout(() => dismiss(id), ttl);
  }
  return id;
}

export function dismiss(id: number) {
  const idx = toasts.findIndex((t) => t.id === id);
  if (idx >= 0) toasts.splice(idx, 1);
}

export const toast = {
  success: (m: string) => push('success', m),
  error: (m: string) => push('error', m, 5000),
  info: (m: string) => push('info', m),
  warn: (m: string) => push('warn', m, 4400),
};

/** show any thrown error as a Chinese toast using its normalized message */
export function toastError(err: unknown) {
  if (err instanceof ApiError) {
    toast.error(err.message || '操作失败');
  } else if (err instanceof Error) {
    toast.error(err.message || '操作失败');
  } else {
    toast.error('操作失败，请稍后重试');
  }
}

export function useToast() {
  return toast;
}
