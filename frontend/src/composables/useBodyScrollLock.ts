import { watch } from 'vue';

const locks = new Set<symbol>();
let previousOverflow = '';
let previousPriority = '';

/** Keep the page locked until the last open modal closes or unmounts. */
export function useBodyScrollLock(isLocked: () => boolean) {
  const owner = Symbol('body-scroll-lock');
  watch(isLocked, (locked, _previous, onCleanup) => {
    if (!locked || typeof document === 'undefined') return;
    const body = document.body;
    if (!locks.size) {
      previousOverflow = body.style.getPropertyValue('overflow');
      previousPriority = body.style.getPropertyPriority('overflow');
    }
    locks.add(owner);
    body.style.setProperty('overflow', 'hidden');
    // Vue also runs watcher cleanup when the modal's owning view unmounts.
    onCleanup(() => {
      locks.delete(owner);
      if (!locks.size) {
        if (previousOverflow) body.style.setProperty('overflow', previousOverflow, previousPriority);
        else body.style.removeProperty('overflow');
      }
    });
  }, { immediate: true, flush: 'sync' });
}
