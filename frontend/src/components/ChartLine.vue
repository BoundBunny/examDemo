<script setup lang="ts">
import { computed } from 'vue';

const props = withDefaults(
  defineProps<{ series: number[]; labels?: string[]; height?: number }>(),
  { labels: () => [], height: 220 },
);

const W = 640;
const PADL = 34;
const PADR = 12;
const PADT = 14;
const PADB = 26;

const H = computed(() => props.height);
const max = computed(() => Math.max(...props.series, 1) * 1.18);

function x(i: number): number {
  const n = props.series.length;
  return PADL + (W - PADL - PADR) * (n === 1 ? 0.5 : i / (n - 1));
}
function y(v: number): number {
  const h = H.value;
  return PADT + (h - PADT - PADB) * (1 - v / max.value);
}

const gridRows = computed(() => {
  const rows: { yy: number; label: number }[] = [];
  const h = H.value;
  for (let r = 0; r <= 4; r++) {
    const yy = PADT + ((h - PADT - PADB) * r) / 4;
    rows.push({ yy, label: Math.round(max.value * (1 - r / 4)) });
  }
  return rows;
});

const linePath = computed(() =>
  props.series.map((v, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)} ${y(v).toFixed(1)}`).join(' '),
);

const areaPath = computed(() => {
  if (!props.series.length) return '';
  const n = props.series.length;
  const top = props.series.map((v, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)} ${y(v).toFixed(1)}`).join(' ');
  return `M${x(0).toFixed(1)} ${y(0).toFixed(1)} L${top.slice(1)} L${x(n - 1).toFixed(1)} ${y(0).toFixed(1)} Z`;
});

const points = computed(() => props.series.map((v, i) => ({ cx: x(i), cy: y(v) })));

const xLabels = computed(() =>
  props.labels.map((l, i) => ({ x: x(i), label: l, show: i < props.series.length })),
);
</script>

<template>
  <svg class="chart" :viewBox="`0 0 ${W} ${H}`" preserveAspectRatio="none">
    <defs>
      <linearGradient id="areaGold" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0" stop-color="#f5df40" stop-opacity=".42" />
        <stop offset="1" stop-color="#f5df40" stop-opacity="0" />
      </linearGradient>
    </defs>
    <template v-for="(r, i) in gridRows" :key="'g' + i">
      <line class="grid-line" :x1="PADL" :y1="r.yy" :x2="W - PADR" :y2="r.yy" />
      <text class="axis" :x="PADL - 8" :y="r.yy + 3.5" text-anchor="end">{{ r.label }}</text>
    </template>
    <path class="area" :d="areaPath" />
    <path class="line" :d="linePath" />
    <circle v-for="(p, i) in points" :key="'p' + i" class="pt" :cx="p.cx" :cy="p.cy" r="3.6" />
    <template v-for="(l, i) in xLabels" :key="'x' + i">
      <text v-if="l.show" class="axis" :x="l.x" :y="H - 6" text-anchor="middle">{{ l.label }}</text>
    </template>
  </svg>
</template>
