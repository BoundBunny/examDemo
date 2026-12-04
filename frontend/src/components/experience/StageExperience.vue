<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';
import EditorialOverlay from './EditorialOverlay.vue';
import { SceneRenderer } from './engine/sceneRenderer.js';

const emit = defineEmits<{ 'sign-in': [] }>();
const sectionRef = ref<HTMLElement | null>(null);
const viewportRef = ref<HTMLElement | null>(null);
const canvasRef = ref<HTMLCanvasElement | null>(null);
const currentScene = ref(0), activeScene = ref(0), phoneStep = ref(0), stageMode = ref(0);
const animating = ref(false), rendererFailed = ref(false);
let renderer: SceneRenderer | null = null;
let observer: IntersectionObserver | null = null;
let resizeObserver: ResizeObserver | null = null;
let motionQuery: MediaQueryList | null = null;
let visible = false, timeline = 0;
const sceneStops = [0, 1, 2, 5];
const clamp = (value: number, min: number, max: number) => Math.min(max, Math.max(min, value));
const sceneProgress = (stop: number) => stop <= 2 ? stop : stop < 4 ? 2 : stop - 2;

// Six scroll stops preserve the donor's four scenes and all three phone steps.
// Native page scrolling also lets touch users leave the section without a scroll trap.
function onScroll() {
  const section = sectionRef.value, viewport = viewportRef.value;
  if (!section || !viewport) return;
  const travel = section.offsetHeight - viewport.offsetHeight;
  timeline = clamp(-section.getBoundingClientRect().top / Math.max(1, travel) * 5, 0, 5);
  const progress = sceneProgress(timeline);
  currentScene.value = Math.round(progress);
  const step = clamp(Math.round(timeline - 2), 0, 2);
  if (step !== phoneStep.value) {
    phoneStep.value = step;
    renderer?.setPhoneStep(step);
  }
  renderer?.setTargetProgress(progress);
  if (!renderer) activeScene.value = currentScene.value;
}

function goToStop(stop: number) {
  const section = sectionRef.value, viewport = viewportRef.value;
  if (!section || !viewport) return;
  const top = window.scrollY + section.getBoundingClientRect().top;
  const travel = section.offsetHeight - viewport.offsetHeight;
  window.scrollTo({
    top: top + clamp(stop, 0, 5) / 5 * travel,
    behavior: motionQuery?.matches ? 'instant' : 'smooth',
  });
}
function jumpToScene(scene: number) { goToStop(sceneStops[clamp(scene, 0, 3)]!); }
function getScrollState() {
  const section = sectionRef.value, viewport = viewportRef.value;
  if (!section || !viewport) return null;
  const offset = section.getBoundingClientRect().top;
  const travel = section.offsetHeight - viewport.offsetHeight;
  return { top: window.scrollY + offset, progress: sceneProgress(clamp(-offset / Math.max(1, travel) * 5, 0, 5)) };
}
defineExpose({ jumpToScene, getScrollState });
function setPhoneStep(step: number) { goToStop(2 + clamp(step, 0, 2)); }
function setStageMode(mode: number) {
  stageMode.value = mode;
  renderer?.setStageMode(mode);
  if (!animating.value) renderer?.render();
}
function onPointerMove(event: PointerEvent) {
  if (event.pointerType === 'touch' || motionQuery?.matches) return;
  const rect = viewportRef.value?.getBoundingClientRect();
  if (rect) renderer?.setPointer((event.clientX - rect.left) / rect.width * 2 - 1, (event.clientY - rect.top) / rect.height * 2 - 1);
}
function onPointerLeave() { renderer?.setPointer(0, 0); }
function onKeyDown(event: KeyboardEvent) {
  if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return;
  const target = event.target as HTMLElement;
  if (target.closest('button, a, input, textarea, select, [contenteditable="true"]')) return;
  if (['ArrowDown', 'ArrowRight', ' ', 'ArrowUp', 'ArrowLeft'].includes(event.key)) {
    event.preventDefault();
    const direction = ['ArrowUp', 'ArrowLeft'].includes(event.key) || (event.key === ' ' && event.shiftKey) ? -1 : 1;
    goToStop(Math.round(timeline) + direction);
  } else if (/^[1-4]$/.test(event.key)) {
    event.preventDefault();
    jumpToScene(Number(event.key) - 1);
  }
}
function syncPlayback() {
  const shouldAnimate = !!renderer && visible && !document.hidden && !motionQuery?.matches;
  animating.value = shouldAnimate;
  if (shouldAnimate) renderer?.start();
  else { renderer?.stop(); if (!visible) renderer?.settle(); }
}
function onMotionChange() {
  renderer?.setReducedMotion(!!motionQuery?.matches);
  syncPlayback();
}
function onResize() {
  renderer?.resize();
  onScroll();
  if (!animating.value) renderer?.settle();
}

onMounted(() => {
  motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (canvasRef.value) {
    try {
      renderer = new SceneRenderer(canvasRef.value);
      renderer.onActiveSceneChange = scene => { activeScene.value = scene; };
      renderer.setReducedMotion(motionQuery.matches);
      onScroll();
      renderer.settle();
    } catch {
      rendererFailed.value = true;
    }
  }
  if (viewportRef.value) {
    observer = new IntersectionObserver(entries => {
      visible = entries.some(entry => entry.isIntersecting && entry.intersectionRatio >= 0.1);
      syncPlayback();
    }, { threshold: [0, 0.1] });
    observer.observe(viewportRef.value);
    resizeObserver = new ResizeObserver(onResize);
    resizeObserver.observe(viewportRef.value);
  }
  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('resize', onResize, { passive: true });
  document.addEventListener('visibilitychange', syncPlayback);
  motionQuery.addEventListener('change', onMotionChange);
});

onBeforeUnmount(() => {
  observer?.disconnect();
  resizeObserver?.disconnect();
  window.removeEventListener('scroll', onScroll);
  window.removeEventListener('resize', onResize);
  document.removeEventListener('visibilitychange', syncPlayback);
  motionQuery?.removeEventListener('change', onMotionChange);
  renderer?.stop();
  if (renderer) { renderer.onRailProgress = null; renderer.onActiveSceneChange = null; }
  renderer = null;
});
</script>

<template>
  <section id="experience" ref="sectionRef" class="stage-experience" aria-label="从二维码到舞台的互动体验">
    <div ref="viewportRef" class="experience-viewport" tabindex="0" role="group"
      aria-label="向下滚动体验，也可聚焦此区域后使用方向键或数字一至四切换场景"
      :data-scene="currentScene" :data-phone-step="phoneStep" :data-stage-mode="stageMode"
      :data-animation="animating ? 'running' : 'paused'"
      @pointermove="onPointerMove" @pointerleave="onPointerLeave" @keydown="onKeyDown">
      <canvas ref="canvasRef" class="stage-canvas" aria-hidden="true"></canvas>
      <EditorialOverlay :active-scene="activeScene" :phone-step="phoneStep" :stage-mode="stageMode"
        @update-phone-step="setPhoneStep" @update-stage-mode="setStageMode" @jump="jumpToScene" />
      <footer class="experience-foot">
        <button type="button" @click="emit('sign-in')">返回登录 ↑</button>
      </footer>
      <p v-if="rendererFailed" class="experience-fallback" role="status">当前浏览器暂不支持三维画面，可继续滚动查看体验介绍。</p>
    </div>
  </section>
</template>

<style scoped>
/* Unlike hidden, clip does not create a scroll container that breaks sticky on mobile. */
:global(html:has(.stage-experience)), :global(body:has(.stage-experience)) { overflow-x: clip; }
.stage-experience {
  --experience-bg: #313866;
  --experience-white: #f2f4fc;
  --experience-muted: #a5addc;
  --experience-accent: #e73d4f;
  --experience-serif: Georgia, 'Noto Serif SC', 'Songti SC', serif;
  position: relative;
  height: 500svh;
  width: 100%;
  scroll-margin-top: 0;
  color: var(--experience-white);
  background: var(--experience-bg);
  font-family: var(--sans);
}
.experience-viewport { position: sticky; top: 0; height: 100svh; width: 100%; overflow: hidden; isolation: isolate; }
.experience-viewport:focus-visible { outline: 2px solid #a5addc; outline-offset: -4px; }
.stage-canvas { position: absolute; inset: 0; width: 100%; height: 100%; display: block; }
.experience-foot { position: absolute; left: 4.2%; right: 4.2%; display: flex; align-items: center; justify-content: space-between; gap: 16px; z-index: 25; font-size: 9px; letter-spacing: .14em; color: #b8bfe4; }
.experience-foot { bottom: 24px; justify-content: flex-end; }
.stage-experience :deep(button) { font: inherit; color: inherit; background: none; border: none; padding: 0; cursor: pointer; }
.stage-experience :deep(button:focus-visible) { outline: 2px solid #c1c9f2; outline-offset: 5px; }
.stage-experience :deep(.stage-cta) { border: 1px solid #e73d4fa6; background: #e73d4f24; padding: 9px 18px; }
.experience-foot button { font-size: 11px; letter-spacing: .06em; padding: 8px 0; }
.experience-foot button:hover { color: white; }
.experience-fallback { position: absolute; top: 125px; left: 7%; right: 7%; font-size: 12px; text-align: center; color: #c1c9f2; }
@media (max-width: 900px) {
  .experience-foot { left: 7%; right: 7%; bottom: 20px; font-size: 8px; }
}
@media (max-height: 600px) { .experience-foot { bottom: 10px; } }
</style>
