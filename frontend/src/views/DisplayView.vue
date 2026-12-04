<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import QrStageCanvas from '../components/QrStageCanvas.vue';
import { workspacePalette } from '../stores/palette';
import Icon from '../components/Icon.vue';
import BrandLogo from '../components/BrandLogo.vue';
import { getAccessToken, setAccessToken, stageApi } from '../api/client';
import type { StageState } from '../api/types';
import { fmtClock } from '../utils/format';
import { useRealtime } from '../composables/useRealtime';

const route = useRoute();
const eventId = useEventId();

// A display device may arrive with its own token (?token=); use it before any request/WS.
const deviceKey = `lixu_display_${eventId.value}`;
const qToken = new URLSearchParams(location.hash.slice(1)).get('token') || (route.query.token as string) || sessionStorage.getItem(deviceKey) || '';
const previousToken = getAccessToken();
if (qToken) {
  setAccessToken(qToken);
  sessionStorage.setItem(deviceKey, qToken);
  sessionStorage.setItem(`lixu_display_${route.params.eventId}`, qToken);
}
if (qToken) history.replaceState(null, '', location.pathname);

const state = ref<StageState | null>(null);
const displayPulse = ref(0);
watch(state, (next, previous) => {
  if (next?.current && previous && next.eventId === previous.eventId && next.current.queueItemId !== previous.current?.queueItemId) displayPulse.value++;
});
const clock = ref(fmtClock(new Date()));
const online = ref(false);
const lastUpdated = ref<number | null>(null);
const now = ref(Date.now());
let timer: ReturnType<typeof setInterval> | null = null;
let poll: ReturnType<typeof setInterval> | null = null;
let loading = false;
let generation = 0;
const stale = computed(() => !lastUpdated.value || now.value - lastUpdated.value > 15000);
const age = computed(() => lastUpdated.value ? Math.max(0, Math.floor((now.value - lastUpdated.value) / 1000)) : 0);

const tenantId = computed(() => state.value?.tenantId || '');
const current = computed(() => state.value?.current || null);
const preview = computed(() => (state.value?.preview || []).slice(0, 4));

const rt = useRealtime({
  topic: () => {
    const event = state.value?.eventId || eventId.value;
    return tenantId.value && event ? `/topic/tenant/${tenantId.value}/event/${event}/stage.current` : null;
  },
});

async function load() {
  if (loading) return;
  loading = true;
  const requestedEvent = eventId.value;
  const requestedGeneration = generation;
  try {
    const snapshot = await stageApi.current(requestedEvent);
    if (requestedGeneration !== generation || requestedEvent !== eventId.value) return;
    state.value = snapshot;
    lastUpdated.value = Date.now();
    online.value = true;
  } catch {
    online.value = false;
  } finally {
    loading = false;
  }
}

watch(() => rt.connected.value, (connected) => { if (connected) void load(); });
watch(eventId, () => {
  generation++;
  state.value = null;
  lastUpdated.value = null;
  online.value = false;
  void load();
});

watch(
  () => rt.lastMessage.value,
  () => {
    void load();
  },
);

onMounted(() => {
  void load();
  timer = setInterval(() => {
    clock.value = fmtClock(new Date());
    now.value = Date.now();
  }, 1000);
  poll = setInterval(() => void load(), 5000);
});

onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
  if (poll) clearInterval(poll);
  generation++;
  if (qToken) setAccessToken(previousToken);
});
</script>

<template>
  <div class="kn kn-display workspace-theme display-workspace" :data-palette="workspacePalette">
    <div class="display-stage-background" aria-hidden="true"><QrStageCanvas :progress="3" :mode="current ? 1 : 0" :pulse="displayPulse" label="典礼舞台背景" /></div>
    <header class="kn-top">
      <div class="kn-ev">
        <BrandLogo inverse compact />
        <div class="kn-ev-meta">
          <b>{{ current?.college || '毕业典礼现场' }}</b>
          <span>{{ state ? '毕业典礼 · 授位进行中' : '毕业典礼大屏' }}</span>
        </div>
      </div>
      <div class="kn-live">
        <span class="dot" :class="{ off: !online || stale }"></span>
        {{ online && !stale ? '状态已同步' : '连接中断，请核对现场状态' }}
        <span v-if="lastUpdated"> · 最后更新 {{ age }} 秒前</span>
      </div>
    </header>

    <main class="kn-main">
      <section class="kn-now">
        <div class="kn-label kn-kicker">Now On Stage · 正在登台</div>
        <h1 class="kn-bigname" :class="{ idle: !current }">{{ current?.name || '等待叫号' }}</h1>
        <div class="kn-nowsub" v-if="current">
          <span>{{ current.college || '—' }}</span>
          <span class="sep"></span>
          <span>{{ current.program || '—' }}</span>
          <span class="sep"></span>
          <span>第 {{ current.stageRound || 1 }} 轮</span>
        </div>
        <div class="kn-code" v-if="current">
          <span class="badge">{{ current.code || '—' }}</span>
          <span>公开编号 · 请按此核验</span>
        </div>
      </section>

      <aside class="kn-side">
        <div class="kn-sidehead">接下来 · 候场队列</div>
        <div class="kn-queue">
          <div v-for="(q, i) in preview" :key="q.queueItemId" class="kn-q">
            <span class="qn">{{ String(i + 1).padStart(2, '0') }}</span>
            <div class="qi">
              <b>{{ q.name }}</b>
              <span>{{ q.college }} · {{ q.program || '—' }}</span>
            </div>
            <span class="qs">{{ q.status === 'WAITING' ? '候场中' : '等待中' }}</span>
          </div>
          <div v-if="!preview.length" class="kn-empty">队列为空 · 暂无候场毕业生</div>
        </div>
        <div class="kn-sidefoot">
          <Icon name="users" />候场 {{ state?.waitingTotal ?? 0 }} 人 · 已完成 {{ state?.completedTotal ?? 0 }} 人
        </div>
      </aside>
    </main>

    <footer class="kn-foot">
      <div class="verse">— 铭记今日 · 奔向更远的明天 —</div>
      <div class="tick"><Icon name="clock" />{{ clock }} · 启航大礼堂</div>
    </footer>
  </div>
</template>

<style scoped>
.display-workspace .kn-top {
  gap: 24px;
  flex-wrap: wrap;
  flex-shrink: 0;
}
.display-workspace .kn-ev {
  min-width: 0;
}
.kn-ev-meta {
  min-width: 0;
}
.display-workspace .kn-live {
  flex-wrap: wrap;
  row-gap: 4px;
}
.display-workspace .kn-live .dot {
  flex-shrink: 0;
}
</style>
