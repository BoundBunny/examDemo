<script setup lang="ts">
import { onBeforeUnmount, onMounted, shallowRef } from 'vue';

type Axis = 'x' | 'y';
interface Rail {
  key: string;
  controls: string;
  element: HTMLElement;
  axis: Axis;
  start: number;
  cross: number;
  length: number;
  thumb: number;
  offset: number;
  max: number;
  value: number;
  viewport: number;
}

// Only the overlay is custom: the original elements remain native scrollports.
const rails = shallowRef<Rail[]>([]);
const ids = new WeakMap<HTMLElement, number>();
const recentlyScrolled = new Map<HTMLElement, number>();
const assignedIds = new Map<HTMLElement, string>();
let nextId = 0;
let frame = 0;
let fadeTimer: ReturnType<typeof setTimeout> | undefined;
let observer: MutationObserver | undefined;
let resizeObserver: ResizeObserver | undefined;
let observed: HTMLElement[] = [];
let pointer: { x: number; y: number } | null = null;
let hovered: HTMLElement | null = null;
let focused: HTMLElement | null = null;
let drag: { rail: Rail; pointer: number; start: number } | null = null;
const root = () => document.scrollingElement as HTMLElement;
const suppressed = (element: HTMLElement) => element.matches('.liquid-links, .nav, .entry-body, [data-scrollbar="hidden"]');

function schedule() {
  if (!frame) frame = requestAnimationFrame(update);
}

function addAncestors(element: HTMLElement | null, candidates: Set<HTMLElement>, includeRoot = true) {
  while (element && element !== document.body && element !== root()) {
    candidates.add(element);
    element = element.parentElement;
  }
  if (includeRoot) candidates.add(root());
}

function update() {
  frame = 0;
  const candidates = new Set<HTMLElement>();
  if (pointer && !drag) {
    const hit = document.elementFromPoint(pointer.x, pointer.y);
    if (!hit?.closest('[data-scrollbar-overlay]')) hovered = hit instanceof HTMLElement ? hit : hit?.parentElement || null;
  }
  // The viewport track appears near its edge, while scrolling, or on keyboard focus.
  addAncestors(hovered, candidates, !!pointer && (pointer.x > innerWidth - 24 || pointer.y > innerHeight - 24));
  if (focused?.isConnected) addAncestors(focused, candidates);
  if (drag) candidates.add(drag.rail.element);
  const now = performance.now();
  for (const [element, until] of recentlyScrolled) {
    if (until > now && element.isConnected) candidates.add(element);
    else recentlyScrolled.delete(element);
  }
  const modal = Array.from(document.querySelectorAll<HTMLElement>('.modal-mask')).at(-1);
  const next: Rail[] = [];
  for (const element of candidates) {
    if (!element?.isConnected || suppressed(element) || (modal && !modal.contains(element))) continue;
    const viewport = element === root();
    const style = getComputedStyle(element);
    const bodyStyle = viewport ? getComputedStyle(document.body) : null;
    const box = viewport ? { left: 0, top: 0, right: innerWidth, bottom: innerHeight } : element.getBoundingClientRect();
    const scaleX = viewport ? 1 : (element.getBoundingClientRect().width / element.offsetWidth || 1);
    const scaleY = viewport ? 1 : (element.getBoundingClientRect().height / element.offsetHeight || 1);
    let left = viewport ? 0 : box.left + element.clientLeft * scaleX;
    let top = viewport ? 0 : box.top + element.clientTop * scaleY;
    let right = viewport ? innerWidth : left + element.clientWidth * scaleX;
    let bottom = viewport ? innerHeight : top + element.clientHeight * scaleY;
    for (let parent = element.parentElement; !viewport && parent && parent !== document.body; parent = parent.parentElement) {
      const parentStyle = getComputedStyle(parent);
      const parentBox = parent.getBoundingClientRect();
      if (/auto|scroll|hidden|clip/.test(parentStyle.overflowX)) {
        left = Math.max(left, parentBox.left);
        right = Math.min(right, parentBox.right);
      }
      if (/auto|scroll|hidden|clip/.test(parentStyle.overflowY)) {
        top = Math.max(top, parentBox.top);
        bottom = Math.min(bottom, parentBox.bottom);
      }
    }
    left = Math.max(0, left); top = Math.max(0, top);
    right = Math.min(innerWidth, right); bottom = Math.min(innerHeight, bottom);
    if (right - left < 24 || bottom - top < 24) continue;
    if (!ids.has(element)) ids.set(element, ++nextId);
    if (!element.id) {
      let id = `overlay-scrollport-${ids.get(element)}`;
      while (document.getElementById(id)) id += '-scroll';
      element.id = id;
      assignedIds.set(element, id);
    }
    for (const axis of ['y', 'x'] as const) {
      const vertical = axis === 'y';
      const overflow = vertical ? style.overflowY : style.overflowX;
      const bodyOverflow = vertical ? bodyStyle?.overflowY : bodyStyle?.overflowX;
      if (viewport ? /hidden|clip/.test(overflow) || /hidden|clip/.test(bodyOverflow || '') : !/auto|scroll|overlay/.test(overflow)) continue;
      const client = vertical ? element.clientHeight : element.clientWidth;
      const extent = vertical ? element.scrollHeight : element.scrollWidth;
      const max = extent - client;
      if (max <= 1) continue;
      const length = Math.max(0, (vertical ? bottom - top : right - left) - 8);
      if (length < 24) continue;
      const thumb = Math.min(length, Math.max(28, length * client / extent));
      const value = Math.max(0, Math.min(max, vertical ? element.scrollTop : element.scrollLeft));
      next.push({ key: `${ids.get(element)}-${axis}`, controls: element.id, element, axis,
        start: (vertical ? top : left) + 4, cross: (vertical ? right : bottom) - 11,
        length, thumb, offset: (length - thumb) * value / max, max, value, viewport: client });
    }
  }
  rails.value = next;
  for (const [element, id] of assignedIds) {
    if (!element.isConnected) {
      if (element.id === id) element.removeAttribute('id');
      assignedIds.delete(element);
    }
  }
  const elements = [...new Set(next.map(rail => rail.element))];
  if (elements.length !== observed.length || elements.some((element, i) => element !== observed[i])) {
    resizeObserver?.disconnect();
    resizeObserver?.observe(document.documentElement);
    for (const element of elements) if (element !== root()) resizeObserver?.observe(element);
    observed = elements;
  }
  clearTimeout(fadeTimer);
  if (recentlyScrolled.size) fadeTimer = setTimeout(schedule, Math.max(16, Math.min(...recentlyScrolled.values()) - now + 20));
}

function onPointerMove(event: PointerEvent) {
  if (event.pointerType === 'touch') return;
  pointer = { x: event.clientX, y: event.clientY };
  if (drag) {
    const distance = (drag.rail.axis === 'y' ? event.clientY : event.clientX) - drag.pointer;
    setPosition(drag.rail, drag.start + distance * drag.rail.max / Math.max(1, drag.rail.length - drag.rail.thumb));
  }
  schedule();
}
function onPointerLeave() { pointer = null; hovered = null; schedule(); }
function onFocus(event: FocusEvent) {
  const target = event.target;
  const track = target instanceof HTMLElement ? target.closest<HTMLElement>('[data-scrollbar-key]') : null;
  focused = track
    ? rails.value.find(rail => rail.key === track.dataset.scrollbarKey)?.element || null
    : target instanceof HTMLElement && target.matches(':focus-visible') ? target : null;
  schedule();
}
function onFocusOut() { focused = null; schedule(); }
function onScroll(event: Event) {
  const element = event.target === document ? root() : event.target;
  if (element instanceof HTMLElement && !element.closest('[data-scrollbar-overlay]')) {
    recentlyScrolled.set(element, performance.now() + 900);
    schedule();
  }
}
function setPosition(rail: Rail, value: number) {
  const position = Math.max(0, Math.min(rail.max, value));
  if (rail.axis === 'y') rail.element.scrollTop = position;
  else rail.element.scrollLeft = position;
  schedule();
}
function beginDrag(event: PointerEvent, rail: Rail) {
  if (event.button !== 0) return;
  event.preventDefault();
  const track = event.currentTarget as HTMLElement;
  track.focus({ preventScroll: true });
  track.setPointerCapture(event.pointerId);
  const coordinate = rail.axis === 'y' ? event.clientY : event.clientX;
  if (!(event.target as HTMLElement).classList.contains('overlay-scrollbar-thumb')) {
    setPosition(rail, (coordinate - rail.start - rail.thumb / 2) * rail.max / Math.max(1, rail.length - rail.thumb));
  }
  drag = { rail, pointer: coordinate, start: rail.axis === 'y' ? rail.element.scrollTop : rail.element.scrollLeft };
  schedule();
}
function endDrag() {
  if (drag) recentlyScrolled.set(drag.rail.element, performance.now() + 900);
  drag = null; schedule();
}
function onKey(event: KeyboardEvent, rail: Rail) {
  let value = rail.axis === 'y' ? rail.element.scrollTop : rail.element.scrollLeft;
  if (event.key === 'Home') value = 0;
  else if (event.key === 'End') value = rail.max;
  else if (event.key === 'PageDown' || event.key === ' ') value += rail.viewport * (event.shiftKey ? -1 : 1);
  else if (event.key === 'PageUp') value -= rail.viewport;
  else if (event.key === (rail.axis === 'y' ? 'ArrowDown' : 'ArrowRight')) value += 40;
  else if (event.key === (rail.axis === 'y' ? 'ArrowUp' : 'ArrowLeft')) value -= 40;
  else return;
  event.preventDefault(); setPosition(rail, value);
}
function onWheel(event: WheelEvent, rail: Rail) {
  event.preventDefault();
  const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? rail.viewport : 1;
  const delta = rail.axis === 'y' ? event.deltaY : event.deltaX || event.deltaY;
  setPosition(rail, (rail.axis === 'y' ? rail.element.scrollTop : rail.element.scrollLeft) + delta * unit);
}

onMounted(() => {
  document.addEventListener('pointermove', onPointerMove, { passive: true });
  document.documentElement.addEventListener('pointerleave', onPointerLeave);
  document.addEventListener('pointerup', endDrag);
  document.addEventListener('pointercancel', endDrag);
  document.addEventListener('focusin', onFocus);
  document.addEventListener('focusout', onFocusOut);
  document.addEventListener('scroll', onScroll, { capture: true, passive: true });
  document.addEventListener('transitionend', schedule, true);
  window.addEventListener('resize', schedule);
  window.visualViewport?.addEventListener('resize', schedule);
  observer = new MutationObserver(mutations => {
    if (mutations.some(mutation => !(mutation.target instanceof Element && mutation.target.closest('[data-scrollbar-overlay]')))) schedule();
  });
  observer.observe(document.body, { subtree: true, childList: true, attributes: true, attributeFilter: ['class', 'style'] });
  resizeObserver = new ResizeObserver(schedule);
  resizeObserver.observe(document.documentElement);
});
onBeforeUnmount(() => {
  cancelAnimationFrame(frame); clearTimeout(fadeTimer); observer?.disconnect(); resizeObserver?.disconnect();
  document.removeEventListener('pointermove', onPointerMove);
  document.documentElement.removeEventListener('pointerleave', onPointerLeave);
  document.removeEventListener('pointerup', endDrag);
  document.removeEventListener('pointercancel', endDrag);
  document.removeEventListener('focusin', onFocus);
  document.removeEventListener('focusout', onFocusOut);
  document.removeEventListener('scroll', onScroll, true);
  document.removeEventListener('transitionend', schedule, true);
  window.removeEventListener('resize', schedule);
  window.visualViewport?.removeEventListener('resize', schedule);
  for (const [element, id] of assignedIds) if (element.id === id) element.removeAttribute('id');
  assignedIds.clear();
});
</script>

<template>
  <Teleport to="body">
    <div data-scrollbar-overlay class="overlay-scrollbars">
      <div v-for="rail in rails" :key="rail.key" class="overlay-scrollbar" :class="[rail.axis, { dragging: drag?.rail.key === rail.key }]"
        :style="rail.axis === 'y' ? { top: rail.start + 'px', left: rail.cross + 'px', height: rail.length + 'px' } : { top: rail.cross + 'px', left: rail.start + 'px', width: rail.length + 'px' }"
        role="scrollbar" tabindex="0" :aria-controls="rail.controls" :data-scrollbar-key="rail.key" :aria-label="rail.axis === 'y' ? '垂直滚动' : '水平滚动'" :aria-orientation="rail.axis === 'y' ? 'vertical' : 'horizontal'"
        :aria-valuemin="0" :aria-valuemax="Math.round(rail.max)" :aria-valuenow="Math.round(rail.value)"
        @pointerdown="beginDrag($event, rail)" @lostpointercapture="endDrag" @keydown="onKey($event, rail)" @wheel="onWheel($event, rail)">
        <span class="overlay-scrollbar-thumb" :style="rail.axis === 'y' ? { height: rail.thumb + 'px', transform: `translateY(${rail.offset}px)` } : { width: rail.thumb + 'px', transform: `translateX(${rail.offset}px)` }"></span>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.overlay-scrollbars{position:fixed;inset:0;z-index:2000;pointer-events:none;contain:layout style;--thumb-color:var(--overlay-scrollbar-color,#a39d91)}
.overlay-scrollbar{position:absolute;pointer-events:auto;touch-action:none;border-radius:8px;outline-offset:1px}
.overlay-scrollbar.y{width:8px}
.overlay-scrollbar.x{height:8px}
.overlay-scrollbar-thumb{display:block;border-radius:8px;background:var(--thumb-color);opacity:.65;transition:opacity .15s;min-width:4px;min-height:4px}
.y .overlay-scrollbar-thumb{width:4px;margin-inline:2px}
.x .overlay-scrollbar-thumb{height:4px;margin-block:2px}
.overlay-scrollbar:hover .overlay-scrollbar-thumb,.overlay-scrollbar:focus-visible .overlay-scrollbar-thumb,.overlay-scrollbar.dragging .overlay-scrollbar-thumb{opacity:1}
.overlay-scrollbar:focus-visible{outline:2px solid var(--thumb-color)}
@media(prefers-reduced-motion:reduce){.overlay-scrollbar-thumb{transition:none}}
@media print{.overlay-scrollbars{display:none}}
</style>
