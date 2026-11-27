<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue';
import Icon from './Icon.vue';
import { fetchAuthorizedBlob, participantApi } from '../api/client';

const props = withDefaults(
  defineProps<{
    eventId: string;
    participantId: string;
    size?: number;
    alt?: string;
  }>(),
  { size: 220, alt: '签到二维码' },
);

const url = ref<string | null>(null);
const loading = ref(false);
const failed = ref(false);

function release() {
  if (url.value) {
    URL.revokeObjectURL(url.value);
    url.value = null;
  }
}

async function load() {
  if (!props.eventId || !props.participantId) return;
  loading.value = true;
  failed.value = false;
  release();
  try {
    const objUrl = await fetchAuthorizedBlob(participantApi.qrUrl(props.eventId, props.participantId, props.size * 2));
    url.value = objUrl;
  } catch {
    failed.value = true;
  } finally {
    loading.value = false;
  }
}

watch(() => [props.eventId, props.participantId, props.size], load, { immediate: true });
onBeforeUnmount(release);

defineExpose({ reload: load });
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
