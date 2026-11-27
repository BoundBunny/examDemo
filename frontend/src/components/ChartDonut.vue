<script setup lang="ts">
import { computed } from 'vue';

const props = withDefaults(
  defineProps<{
    segments: { value: number; color: string }[];
    center?: string;
    csub?: string;
    size?: number;
  }>(),
  { center: '', csub: '', size: 148 },
);

const background = computed(() => {
  const total = props.segments.reduce((a, b) => a + b.value, 0) || 1;
  let acc = 0;
  const parts = props.segments.map((s) => {
    const from = (acc / total) * 100;
    acc += s.value;
    const to = (acc / total) * 100;
    return `${s.color} ${from.toFixed(2)}% ${to.toFixed(2)}%`;
  });
  return `conic-gradient(${parts.join(',')})`;
});
</script>

<template>
  <div class="donut" :style="{ width: size + 'px', height: size + 'px', background }">
    <div class="d-hole"></div>
    <div class="d-center"><b>{{ center }}</b><span>{{ csub }}</span></div>
  </div>
</template>
