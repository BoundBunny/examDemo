<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

const props = defineProps<{ progress: number; labels: string[]; experienceBoundary: number }>();
const emit = defineEmits<{ jump: [stop: number] }>();
const railRef = ref<HTMLElement | null>(null);
const trackRef = ref<HTMLElement | null>(null);
const layout = ref({ top: 0, bottom: 0, trackTop: 0, trackHeight: 0 });
let resizeObserver: ResizeObserver | null = null;
const lastStop = computed(() => Math.max(1, props.labels.length - 1));
const fraction = computed(() => Math.max(0, Math.min(1, props.progress / lastStop.value)));
const activeStop = computed(() => Math.round(props.progress));
// Each control follows the background directly behind it, including at the yellow/blue seam.
const isCool = (y: number) => y >= props.experienceBoundary;
const trackY = (position: number) => layout.value.trackTop + position * layout.value.trackHeight;
function measure() {
  const rail = railRef.value?.getBoundingClientRect();
  const track = trackRef.value?.getBoundingClientRect();
  if (rail && track) layout.value = { top: rail.top, bottom: rail.bottom, trackTop: track.top, trackHeight: track.height };
}
onMounted(() => {
  measure();
  resizeObserver = new ResizeObserver(measure);
  if (railRef.value) resizeObserver.observe(railRef.value);
  window.addEventListener('resize', measure, { passive: true });
});
onBeforeUnmount(() => {
  resizeObserver?.disconnect();
  window.removeEventListener('resize', measure);
});
</script>

<template>
  <nav ref="railRef" class="side-rail" aria-label="登录与体验页面导航">
    <button type="button" class="arrow-btn" :class="{ 'is-cool': isCool(layout.top + 14) }"
      :disabled="progress <= 0.001" aria-label="上一个页面位置"
      @click="emit('jump', Math.max(0, Math.ceil(progress - 0.001) - 1))">
      <svg viewBox="0 0 16 12" fill="none" aria-hidden="true">
        <path d="M2 9L8 3L14 9" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
      </svg>
    </button>

    <div ref="trackRef" class="track-wrap">
      <div class="dots-track" aria-hidden="true">
        <span v-for="i in 21" :key="i" class="track-dot"
          :class="{ lit: (i - 1) / 20 <= fraction + 0.01, 'is-cool': isCool(trackY((i - 1) / 20)) }"></span>
      </div>
      <div class="diamond-slider" :class="{ 'is-cool': isCool(trackY(fraction)) }"
        :style="{ transform: `translate3d(-50%, ${fraction * layout.trackHeight}px, 0)` }" aria-hidden="true">
        <span class="hollow-diamond"></span>
      </div>
      <button v-for="(label, idx) in labels" :key="idx" type="button" class="stop-hit"
        :style="{ top: `${idx / lastStop * 100}%` }"
        :class="{ active: activeStop === idx, 'is-login': idx === 0, 'is-cool': isCool(trackY(idx / lastStop)) }"
        :aria-current="activeStop === idx ? 'step' : undefined" :aria-label="label" @click="emit('jump', idx)">
        <span class="stop-tooltip">{{ label }}</span>
      </button>
    </div>

    <button type="button" class="arrow-btn" :class="{ 'is-cool': isCool(layout.bottom - 14) }"
      :disabled="progress >= lastStop - 0.001" aria-label="下一个页面位置"
      @click="emit('jump', Math.min(lastStop, Math.floor(progress + 0.001) + 1))">
      <svg viewBox="0 0 16 12" fill="none" aria-hidden="true">
        <path d="M2 3L8 9L14 3" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
      </svg>
    </button>
  </nav>
</template>

<style scoped>
.side-rail {
  --rail-ink: #f2f4fc;
  --rail-paper: #313866;
  position: fixed;
  right: clamp(10px, 1.2vw, 20px);
  top: 50%;
  transform: translateY(-50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 20px;
  z-index: 35;
  color: var(--rail-ink);
  font-family: var(--sans);
}
.is-cool { --rail-ink: #f2f4fc; --rail-paper: #313866; }
.side-rail button {
  appearance: none;
  border: 0;
  padding: 0;
  background: none;
  color: var(--rail-ink);
  font: inherit;
  cursor: pointer;
  border-radius: 0;
  box-shadow: none;
}
.side-rail button:focus-visible { outline: 1px solid currentColor; outline-offset: 4px; }
.track-wrap { position: relative; width: 28px; height: min(300px, 38svh); }
.dots-track { height: 100%; display: flex; flex-direction: column; align-items: center; justify-content: space-between; }
.track-dot { width: 2.5px; height: 2.5px; flex-shrink: 0; border-radius: 50%; background: var(--rail-ink); opacity: .28; }
.track-dot.lit { opacity: .72; }
.diamond-slider {
  position: absolute; top: 0; left: 50%; margin-top: -5.5px;
  pointer-events: none; will-change: transform;
}
.hollow-diamond {
  display: block; width: 11px; height: 11px;
  border: 1.6px solid var(--rail-ink); background: var(--rail-paper); transform: rotate(45deg);
}
.stop-hit {
  position: absolute; left: 50%; width: 28px; height: 28px;
  transform: translate(-50%, -50%); display: flex; align-items: center; justify-content: center;
}
.stop-tooltip {
  position: absolute; right: 26px; white-space: nowrap;
  font-size: 11px; letter-spacing: .06em; opacity: 0; transform: translateX(6px);
  transition: opacity .24s ease, transform .24s ease; pointer-events: none;
}
.stop-hit:hover .stop-tooltip, .stop-hit:focus-visible .stop-tooltip,
.stop-hit.active:not(.is-login) .stop-tooltip { opacity: .92; transform: translateX(0); }
.arrow-btn { width: 28px; height: 28px; display: inline-flex; align-items: center; justify-content: center; transition: opacity .2s, transform .2s; }
.arrow-btn svg { width: 14px; height: 10px; }
.arrow-btn:hover:not(:disabled) { transform: scale(1.14); }
.arrow-btn:disabled { opacity: .22; cursor: default; }
@media (max-width: 900px) {
  .side-rail { right: 10px; gap: 16px; }
  .stop-tooltip { display: none; }
}
@media (max-height: 500px) {
  .side-rail { gap: 12px; }
  .track-wrap { height: 32svh; }
}
@media (prefers-reduced-motion: reduce) { * { transition: none !important; } }
</style>
