import { onBeforeUnmount, ref, watch } from 'vue';
import { fetchAuthorizedBlob } from '../api/client';

export const QR_REFRESH_INTERVAL_MS = 60_000;

/** Refresh displayed QR images without issuing or rotating credentials. */
export function useQrImage(source: () => string) {
  const url = ref('');
  const loading = ref(false);
  const failed = ref(false);
  let generation = 0;
  let disposed = false;
  let lastAttemptAt = 0;
  let pending: Promise<void> | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;

  function release() {
    if (url.value) URL.revokeObjectURL(url.value);
    url.value = '';
  }

  function stopTimer() {
    if (timer !== undefined) clearTimeout(timer);
    timer = undefined;
  }

  function reload(): Promise<void> {
    const endpoint = source();
    if (disposed || !endpoint) return Promise.resolve();
    if (pending) return pending;
    stopTimer();
    const requestGeneration = generation;
    lastAttemptAt = Date.now();
    loading.value = true;
    failed.value = false;
    // Bypass image caches while keeping the existing credential unchanged.
    const requestUrl = `${endpoint}${endpoint.includes('?') ? '&' : '?'}_refresh=${lastAttemptAt}`;
    pending = (async () => {
      try {
        const image = await fetchAuthorizedBlob(requestUrl);
        if (disposed || requestGeneration !== generation) {
          URL.revokeObjectURL(image);
          return;
        }
        // Keep the previous image visible until its replacement is available.
        release();
        url.value = image;
      } catch {
        if (!disposed && requestGeneration === generation) {
          release();
          failed.value = true;
        }
      } finally {
        if (!disposed && requestGeneration === generation) {
          loading.value = false;
          pending = undefined;
          timer = setTimeout(() => {
            timer = undefined;
            if (document.visibilityState === 'visible') void reload();
          }, QR_REFRESH_INTERVAL_MS);
        }
      }
    })();
    return pending;
  }

  function onVisibilityChange() {
    if (document.visibilityState === 'visible' && Date.now() - lastAttemptAt >= QR_REFRESH_INTERVAL_MS) {
      void reload();
    }
  }

  watch(source, () => {
    generation++;
    stopTimer();
    pending = undefined;
    loading.value = false;
    failed.value = false;
    release();
    void reload();
  }, { immediate: true, flush: 'sync' });
  document.addEventListener('visibilitychange', onVisibilityChange);
  onBeforeUnmount(() => {
    disposed = true;
    generation++;
    stopTimer();
    document.removeEventListener('visibilitychange', onVisibilityChange);
    release();
  });

  return { url, loading, failed, reload };
}
