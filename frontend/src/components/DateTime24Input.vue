<script setup lang="ts">
import { computed, ref, watchEffect } from 'vue';

const props = defineProps<{
  id: string;
  label: string;
  modelValue: string;
  min?: string;
}>();
const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>();
const dateInput = ref<HTMLInputElement | null>(null);
const date = computed(() => props.modelValue.split('T')[0] || '');
const hour = computed(() => props.modelValue.split('T')[1]?.slice(0, 2) || '00');
const minute = computed(() => props.modelValue.split('T')[1]?.slice(3, 5) || '00');
const hours = Array.from({ length: 24 }, (_, i) => String(i).padStart(2, '0'));
const minutes = Array.from({ length: 60 }, (_, i) => String(i).padStart(2, '0'));

function updateDate(event: Event) {
  const value = (event.target as HTMLInputElement).value;
  emit('update:modelValue', value ? `${value}T${hour.value}:${minute.value}` : '');
}

function updateTime(part: 'hour' | 'minute', event: Event) {
  if (!date.value) return;
  const value = (event.target as HTMLSelectElement).value;
  emit('update:modelValue', `${date.value}T${part === 'hour' ? value : hour.value}:${part === 'minute' ? value : minute.value}`);
}

watchEffect(() => {
  const earlierThanMin = props.modelValue && props.min && props.modelValue < props.min;
  dateInput.value?.setCustomValidity(earlierThanMin ? '结束时间不能早于开始时间' : '');
});
</script>

<template>
  <div class="datetime24" role="group" :aria-label="label">
    <input
      :id="id"
      ref="dateInput"
      class="input"
      type="date"
      :value="date"
      :min="min?.split('T')[0] || undefined"
      :aria-label="`${label}日期`"
      @input="updateDate"
    />
    <div class="datetime24-clock">
      <select :id="`${id}-hour`" class="input" :value="hour" :disabled="!date" :aria-label="`${label}小时（00–23）`" @change="updateTime('hour', $event)">
        <option v-for="value in hours" :key="value" :value="value">{{ value }}</option>
      </select>
      <span aria-hidden="true">:</span>
      <select :id="`${id}-minute`" class="input" :value="minute" :disabled="!date" :aria-label="`${label}分钟（00–59）`" @change="updateTime('minute', $event)">
        <option v-for="value in minutes" :key="value" :value="value">{{ value }}</option>
      </select>
    </div>
  </div>
</template>

<style scoped>
.datetime24 {
  display: grid;
  gap: 8px;
  min-width: 0;
}
.datetime24-clock {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: 8px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.datetime24 .input { min-width: 0; }
.datetime24-clock .input { text-align: center; }
.datetime24-clock .input:disabled { opacity: .5; }
</style>
