<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { SceneRenderer } from '../engine/qrStage/sceneRenderer';
import { palettes } from '../engine/qrStage/palettes';
import { workspacePalette } from '../stores/palette';

const props = withDefaults(defineProps<{
  celebrate?: boolean; progress?: number; pulse?: string | number; mode?: number; label?: string; caption?: string;
}>(), { progress: 0, pulse: 0, mode: 0, label: '典礼进度', caption: '' });
const host = ref<HTMLElement | null>(null);
const canvas = ref<HTMLCanvasElement | null>(null);
const failed = ref(false);
let renderer: SceneRenderer | undefined;
let resize: ResizeObserver | undefined;
let intersection: IntersectionObserver | undefined;
let visible = false;
let reduced = false;
let motion: MediaQueryList | undefined;
function synchronize() {
  if (!renderer) return;
  renderer.stop();
  if (document.hidden || !visible) return;
  if (reduced) { renderer.setProgress(props.progress, true); renderer.render(); }
  else renderer.start();
}
function motionChange() { reduced = !!motion?.matches; synchronize(); }
function renderStatic() { if (reduced && visible && !document.hidden) renderer?.render(); }
function setProgress(value: number) {
  if (!renderer) return;
  renderer.setProgress(value, reduced);
  renderStatic();
}
function triggerBurst() { if (!reduced) renderer?.triggerBurst(); }
watch(() => props.progress, setProgress);
watch(() => props.pulse, (value, old) => { if (value !== old) triggerBurst(); });
watch(() => props.mode, value => { renderer?.setStageMode(value); renderStatic(); });
watch(workspacePalette, value => {
  if (!renderer) return;
  renderer.palette = { ...palettes[value] }; renderer.resize();
  renderStatic();
});
function pointer(event: PointerEvent) {
  if (!host.value || reduced) return;
  const rect = host.value.getBoundingClientRect();
  renderer?.setPointer((event.clientX-rect.left)/rect.width*2-1, (event.clientY-rect.top)/rect.height*2-1);
}
onMounted(() => {
  if (!canvas.value || !host.value) return;
  try {
    renderer = new SceneRenderer(canvas.value, palettes[workspacePalette.value]);
    renderer.setProgress(props.progress, true); renderer.setStageMode(props.mode); renderer.render();
    if (props.celebrate && !matchMedia('(prefers-reduced-motion: reduce)').matches) renderer.triggerBurst();
    motion = matchMedia('(prefers-reduced-motion: reduce)'); reduced = motion.matches;
    motion.addEventListener('change', motionChange);
    resize = new ResizeObserver(() => { renderer?.resize(); renderStatic(); });
    resize.observe(host.value);
    intersection = new IntersectionObserver(([entry]) => { visible = !!entry?.isIntersecting; synchronize(); });
    intersection.observe(host.value);
    document.addEventListener('visibilitychange', synchronize);
  } catch { failed.value = true; renderer?.stop(); }
});
onBeforeUnmount(() => {
  renderer?.stop(); resize?.disconnect(); intersection?.disconnect();
  motion?.removeEventListener('change', motionChange);
  document.removeEventListener('visibilitychange', synchronize);
});
defineExpose({ setProgress, triggerBurst });
</script>
<template>
  <figure ref="host" class="qr-stage-canvas" @pointermove="pointer" @pointerleave="renderer?.setPointer(0, 0)">
    <canvas v-if="!failed" ref="canvas" role="img" :aria-label="label" />
    <div v-else class="qr-stage-fallback"><span aria-hidden="true">◇</span>{{ label }}</div>
    <figcaption v-if="caption"><span class="qr-stage-live" aria-hidden="true"></span>{{ caption }}</figcaption>
  </figure>
</template>
<style scoped>
.qr-stage-canvas{position:relative;overflow:hidden;margin:0;min-width:0;width:100%;height:clamp(230px,27vw,340px);background:var(--dark-stage,#2a315c);border-radius:20px;isolation:isolate}
canvas{display:block;width:100%;height:100%}
figcaption{position:absolute;bottom:16px;left:20px;right:20px;display:flex;align-items:center;gap:8px;color:#dce2ff;font-size:11px;letter-spacing:.08em;pointer-events:none}
.qr-stage-live{width:5px;height:5px;border-radius:50%;background:var(--accent,#e73d4f)}
.qr-stage-fallback{height:100%;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:20px;color:#dce2ff}.qr-stage-fallback span{font-size:64px}
@media print{.qr-stage-canvas{display:none}}
</style>
