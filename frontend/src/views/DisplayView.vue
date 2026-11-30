<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import Icon from '../components/Icon.vue';
import { setAccessToken, stageApi } from '../api/client';
import type { StageState } from '../api/types';
import { fmtClock } from '../utils/format';
import { useRealtime } from '../composables/useRealtime';

const route = useRoute();
const eventId = useEventId();

// A display device may arrive with its own token (?token=); use it before any request/WS.
const qToken = (route.query.token as string) || '';
if (qToken) setAccessToken(qToken);

const state = ref<StageState | null>(null);
const clock = ref(fmtClock(new Date()));
const online = ref(false);
let timer: ReturnType<typeof setInterval> | null = null;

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
  try {
    state.value = await stageApi.current(eventId.value);
    online.value = true;
  } catch {
    online.value = false;
  }
}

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
  }, 1000);
});

onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
});
</script>

<template>
  <div class="kn kn-display">
    <header class="kn-top">
      <div class="kn-ev">
        <div class="mk">礼</div>
        <div>
          <b>{{ current?.college || '毕业典礼现场' }}</b>
          <span>{{ state ? '毕业典礼 · 授位进行中' : '毕业典礼大屏' }}</span>
        </div>
      </div>
      <div class="kn-live">
        <span class="dot" :class="{ off: !online }"></span>
        {{ online ? '已连接 · DISPLAY 设备' : '等待连接' }}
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
