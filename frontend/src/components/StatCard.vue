<script setup lang="ts">
import Icon from './Icon.vue';

withDefaults(
  defineProps<{
    label: string;
    value: string | number;
    icon?: string;
    accent?: boolean;
    foot?: string;
    sub?: string;
    tone?: string;
  }>(),
  { icon: '', accent: false, foot: '', sub: '', tone: '' },
);
</script>

<template>
  <div class="kpi" :class="{ accent }">
    <div class="k-top">
      <span>{{ label }}</span>
      <span v-if="icon" class="k-ico" :class="tone"><Icon :name="icon" /></span>
    </div>
    <div class="k-val">{{ value }}</div>
    <div v-if="sub" class="k-sub">{{ sub }}</div>
    <div v-if="foot" class="k-foot">{{ foot }}</div>
  </div>
</template>

<style scoped>
.k-sub {
  font-size: 12px;
  color: var(--muted);
  margin-top: 2px;
}
</style>
