<script setup lang="ts">
import Icon from './Icon.vue';
import { participantApi } from '../api/client';
import { useQrImage } from '../composables/useQrImage';

const props = withDefaults(
  defineProps<{
    eventId: string;
    participantId: string;
    size?: number;
    alt?: string;
  }>(),
  { size: 220, alt: '签到二维码' },
);

const { url, loading, reload } = useQrImage(() =>
  props.eventId && props.participantId
    ? participantApi.qrUrl(props.eventId, props.participantId, props.size * 2)
    : '',
);

defineExpose({ reload });
</script>

<template>
  <div class="qr-image" :style="{ width: size + 'px', height: size + 'px' }">
    <img v-if="url" :src="url" :alt="alt" :width="size" :height="size" />
    <div v-else-if="loading" class="qr-ph"><span class="spinner"></span></div>
    <div v-else class="qr-ph error">
      <Icon name="qr" />
      <span>二维码加载失败</span>
    </div>
  </div>
</template>

<style scoped>
.qr-image {
  background: #fff;
  border-radius: 12px;
  display: grid;
  place-items: center;
  overflow: hidden;
}
.qr-image img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.qr-ph {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  color: var(--muted-2);
  font-size: 12px;
}
.qr-ph.error :deep(.ic) {
  width: 34px;
  height: 34px;
  color: var(--muted-2);
}
.spinner {
  width: 26px;
  height: 26px;
  border: 3px solid var(--line);
  border-top-color: var(--gold);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
