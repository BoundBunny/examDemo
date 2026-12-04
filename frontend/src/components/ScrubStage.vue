<script setup lang="ts">
/* ============================================================
   ScrubStage · 滚动擦洗帧序列
   依据 design.md：外层 3-4×100vh，内层 sticky 100vh Canvas，
   在 rAF 中只读一次 scrollY（不读 getBoundingClientRect 布局），
   按滚动进度绘制程序化生成的“帧”。DPR 封顶 2。
   prefers-reduced-motion 时只画最终关键帧；关键文字在 canvas 外的 DOM。
   帧为 Canvas 程序化占位（可后续替换成真实 WebP 帧序列）。
   ============================================================ */
import { onBeforeUnmount, onMounted, ref, computed } from 'vue';

const props = withDefaults(
  defineProps<{
    /** 擦洗滚动总高度（vh 的倍数，建议 3–4） */
    length?: number;
    kicker?: string;
    title?: string;
    shadow?: string;
    subtitle?: string;
  }>(),
  {
    length: 3.6,
    kicker: 'THE MOMENT',
    title: '授位的那一刻，',
    shadow: '全场为你定格。',
    subtitle: '从签到入场到登台授位，signature pencil把每一位毕业生的高光时刻，稳稳接住。',
  },
);

const root = ref<HTMLElement | null>(null);
const canvas = ref<HTMLCanvasElement | null>(null);
const progress = ref(0);

let ctx: CanvasRenderingContext2D | null = null;
let raf = 0;
let dpr = 1;
let cssW = 0;
let cssH = 0;
let startTop = 0;
let scrollRange = 1;
let reduce = false;

const frames = 60; // 程序化帧总数

function resize() {
  const c = canvas.value;
  if (!c) return;
  dpr = Math.min(window.devicePixelRatio || 1, 2);
  cssW = c.clientWidth;
  cssH = c.clientHeight;
  c.width = Math.round(cssW * dpr);
  c.height = Math.round(cssH * dpr);
  ctx = c.getContext('2d');
  if (ctx) ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  measure();
  draw(p());
}

// 只在此处读取布局（resize / 挂载时），滚动期间不读
function measure() {
  const el = root.value;
  if (!el) return;
  const rect = el.getBoundingClientRect();
  startTop = rect.top + window.scrollY;
  scrollRange = Math.max(1, el.offsetHeight - window.innerHeight);
}

function p(): number {
  const sc = window.scrollY - startTop;
  return Math.min(1, Math.max(0, sc / scrollRange));
}

function draw(t: number) {
  const g = ctx;
  if (!g) return;
  const w = cssW;
  const h = cssH;
  g.clearRect(0, 0, w, h);

  // 纯黑底
  g.fillStyle = '#000000';
  g.fillRect(0, 0, w, h);

  // 电蓝辉光随进度漂移 / 呼吸
  const cx = w * (0.62 + 0.16 * Math.sin(t * Math.PI * 2));
  const cy = h * (0.46 + 0.10 * Math.cos(t * Math.PI * 2));
  const rad = Math.max(w, h) * (0.42 + 0.10 * t);
  const glow = g.createRadialGradient(cx, cy, 0, cx, cy, rad);
  glow.addColorStop(0, 'rgba(41,151,255,0.34)');
  glow.addColorStop(0.4, 'rgba(41,151,255,0.10)');
  glow.addColorStop(1, 'rgba(41,151,255,0)');
  g.fillStyle = glow;
  g.fillRect(0, 0, w, h);

  // 二维码网格：随进度逐格点亮（帧即“扫描进度”）
  const grid = 21;
  const size = Math.min(w, h) * 0.56;
  const cell = size / grid;
  const ox = w / 2 - size / 2;
  const oy = h / 2 - size / 2 + h * 0.02;
  const total = grid * grid;
  const lit = Math.floor(total * Math.min(1, t * 1.15));
  // 伪随机（确定性哈希，避免每帧抖动）
  const hash = (i: number) => {
    let x = (i * 2654435761) >>> 0;
    x ^= x >>> 13;
    x = (x * 1274126177) >>> 0;
    return (x & 0xffff) / 0xffff;
  };
  for (let i = 0; i < total; i++) {
    const r = Math.floor(i / grid);
    const c = i % grid;
    const inFinder =
      (r < 7 && c < 7) || (r < 7 && c >= grid - 7) || (r >= grid - 7 && c < 7);
    const base = inFinder ? 0.88 : hash(i) > 0.55 ? 0.55 : 0.12;
    const appear = Math.min(1, Math.max(0, (lit - i) / 6));
    const alpha = base * appear;
    if (alpha <= 0.01) continue;
    g.fillStyle = `rgba(245,245,247,${alpha.toFixed(3)})`;
    g.fillRect(ox + c * cell + 1, oy + r * cell + 1, cell - 2, cell - 2);
  }

  // 扫描光带
  const scanY = oy + size * ((t * 1.4) % 1);
  const band = g.createLinearGradient(0, scanY - 26, 0, scanY + 26);
  band.addColorStop(0, 'rgba(41,151,255,0)');
  band.addColorStop(0.5, 'rgba(41,151,255,0.55)');
  band.addColorStop(1, 'rgba(41,151,255,0)');
  g.fillStyle = band;
  g.fillRect(ox - 20, scanY - 26, size + 40, 52);
}

function onScroll() {
  if (raf) return;
  raf = requestAnimationFrame(() => {
    raf = 0;
    const t = reduce ? 1 : p();
    progress.value = p();
    // 只在变化时重绘（滚动中不读布局，只用缓存的 startTop/scrollRange）
    draw(t);
  });
}

function onResize() {
  measure();
  draw(p());
}

onMounted(() => {
  reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  resize();
  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('resize', onResize);
  // 调试/演示：?scrub=0.5 时挂载后滚到该比例；?scrubprog=0.5 直接渲染到该进度（无需滚动）
  const sp = new URLSearchParams(location.search).get('scrubprog');
  if (sp != null) {
    const force = Math.min(1, Math.max(0, parseFloat(sp) || 0));
    setTimeout(() => {
      window.scrollTo(0, startTop + scrollRange * force + 10);
      draw(force);
      progress.value = force;
    }, 120);
    return;
  }
  const q = new URLSearchParams(location.search).get('scrub');
  if (q != null) {
    const ratio = Math.min(1, Math.max(0, parseFloat(q) || 0));
    setTimeout(() => {
      window.scrollTo(0, startTop + scrollRange * ratio + 10);
      draw(ratio);
      progress.value = ratio;
    }, 120);
  }
});

onBeforeUnmount(() => {
  window.removeEventListener('scroll', onScroll);
  window.removeEventListener('resize', onResize);
  if (raf) cancelAnimationFrame(raf);
});

const hStyle = computed(() => ({ height: `${props.length * 100}vh` }));
</script>

<template>
  <section ref="root" class="kn kn-scrub" :style="hStyle">
    <div class="kn-scrub-sticky">
      <canvas ref="canvas" class="kn-scrub-canvas"></canvas>
      <div class="kn-scrub-overlay">
        <div class="kn-label">{{ kicker }}</div>
        <h2>{{ title }}<span class="kn-scrub-shadow">{{ shadow }}</span></h2>
        <p>{{ subtitle }}</p>
      </div>
      <div class="kn-scrub-progress"><i :style="{ width: (progress * 100).toFixed(1) + '%' }"></i></div>
    </div>
  </section>
</template>
