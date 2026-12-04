<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue';

const props = defineProps<{ active?: boolean }>();
const emit = defineEmits<{
  (e: 'detected', text: string): void;
  (e: 'error', message: string): void;
}>();

const videoEl = ref<HTMLVideoElement | null>(null);
const running = ref(false);
const starting = ref(false);
const message = ref('');

let stream: MediaStream | null = null;
let frame = 0;
let generation = 0;
// eslint-disable-next-line @typescript-eslint/no-explicit-any
let detector: any = null;
// eslint-disable-next-line @typescript-eslint/no-explicit-any
let jsqrFn: any = null;

async function ensureDecoder() {
  if (typeof window !== 'undefined' && 'BarcodeDetector' in window) {
    try {
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      detector = new (window as any).BarcodeDetector({ formats: ['qr_code'] });
      return;
    } catch {
      detector = null;
    }
  }
  if (!jsqrFn) {
    const mod = await import('jsqr');
    jsqrFn = (mod as { default?: unknown }).default ?? mod;
  }
}

async function start() {
  if (running.value || starting.value) return;
  starting.value = true;
  message.value = '';
  const gen = ++generation;
  try {
    await ensureDecoder();
    if (!navigator.mediaDevices?.getUserMedia) {
      throw new Error('当前浏览器不支持摄像头');
    }
    const media = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: false,
    });
    if (gen !== generation) {
      media.getTracks().forEach((t) => t.stop());
      return;
    }
    stream = media;
    if (videoEl.value) {
      videoEl.value.srcObject = media;
      await videoEl.value.play();
    }
    running.value = true;
    tick(gen);
  } catch (e) {
    const err = e as { name?: string; message?: string };
    message.value =
      err?.name === 'NotAllowedError'
        ? '摄像头权限被拒绝，可改用手动输入编号'
        : `摄像头启动失败：${err?.message || err}`;
    emit('error', message.value);
  } finally {
    starting.value = false;
  }
}

function stop() {
  generation++;
  running.value = false;
  cancelAnimationFrame(frame);
  if (stream) {
    stream.getTracks().forEach((t) => t.stop());
    stream = null;
  }
  if (videoEl.value) videoEl.value.srcObject = null;
}

async function tick(gen: number) {
  if (!running.value || gen !== generation) return;
  const v = videoEl.value;
  if (v && v.readyState >= 2 && v.videoWidth > 0) {
    try {
      let text = '';
      if (detector) {
        const codes = await detector.detect(v);
        text = codes?.[0]?.rawValue || '';
      } else if (jsqrFn) {
        const canvas = document.createElement('canvas');
        canvas.width = v.videoWidth;
        canvas.height = v.videoHeight;
        const ctx = canvas.getContext('2d', { willReadFrequently: true });
        if (ctx) {
          ctx.drawImage(v, 0, 0, canvas.width, canvas.height);
          const img = ctx.getImageData(0, 0, canvas.width, canvas.height);
          const res = jsqrFn(img.data, img.width, img.height, { inversionAttempts: 'dontInvert' });
          text = res?.data || '';
        }
      }
      if (text) {
        stop();
        emit('detected', text);
        return;
      }
    } catch {
      // 单帧解码失败不中断扫描
    }
  }
  frame = requestAnimationFrame(() => tick(gen));
}

watch(
  () => props.active,
  (v) => {
    if (v === false) stop();
  },
);

onBeforeUnmount(stop);

defineExpose({ start, stop });
</script>

<template>
  <div class="camera-scanner">
    <div class="scan-frame" style="height: 300px; background: radial-gradient(circle at 50% 45%, #373a30, #0b1826 78%)">
      <video
        ref="videoEl"
        class="camera-video"
        :class="{ on: running }"
        playsinline
        muted
        autoplay
      ></video>
      <div class="corners"><span></span><span></span><span></span><span></span></div>
      <div v-if="running" class="scan-line"></div>
      <div v-if="!running && $slots.default" class="camera-scene"><slot /></div>
      <svg
        v-else-if="!running"
        class="qrghost"
        style="width: 150px; height: 150px"
        viewBox="0 0 100 100"
        fill="none"
        stroke="#dcc188"
        stroke-width="3"
      >
        <rect x="14" y="14" width="20" height="20" rx="3" />
        <rect x="66" y="14" width="20" height="20" rx="3" />
        <rect x="14" y="66" width="20" height="20" rx="3" />
        <path d="M60 60h8v8M80 60v20H60M60 80h.01M70 70h.01" />
      </svg>
    </div>
    <div class="row" style="gap: 10px; margin-top: 12px; position: relative">
      <button v-if="!running" class="btn gold grow" :disabled="starting" @click="start">
        {{ starting ? '启动中…' : '开启摄像头扫码' }}
      </button>
      <button v-else class="btn ghost grow" @click="stop">停止扫描</button>
    </div>
    <div v-if="message" class="fs12" style="position: relative; margin-top: 8px; color: #f0b8a8">{{ message }}</div>
    <div v-else class="fs12" style="position: relative; margin-top: 8px; color: #b9c1a7">
      摄像头在 HTTPS 或 localhost 下可用；识别失败可直接手动输入编号。
    </div>
  </div>
</template>

<style scoped>
.camera-scene { position:absolute; inset:0; pointer-events:none; }
.camera-video {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  opacity: 0;
  transition: opacity 0.2s ease;
}
.camera-video.on {
  opacity: 1;
}
</style>
