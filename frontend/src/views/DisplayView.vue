<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import Icon from '../components/Icon.vue';
import { setAccessToken, stageApi } from '../api/client';
import type { StageState } from '../api/types';
import { fmtClock } from '../utils/format';
import { useRealtime } from '../composables/useRealtime';

const route = useRoute();
const eventId = computed(() => route.params.eventId as string);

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
  topic: () => (tenantId.value ? `/topic/tenant/${tenantId.value}/event/${eventId.value}/stage.current` : null),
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
  <div class="display">
    <div class="disp-top">
      <div class="ev">
        <div class="brand-mark">礼</div>
        <div>
          <b>{{ current?.college || '展望未来学院' }}</b>
          <span>{{ state ? '毕业典礼 · 授位进行中' : '毕业典礼大屏' }}</span>
        </div>
      </div>
      <div class="row" style="gap: 16px">
        <div class="disp-clock">{{ clock }}</div>
        <div class="disp-status"><span class="live" :class="{ off: !online }"></span>{{ online ? '已连接 · DISPLAY 设备' : '等待连接' }}</div>
      </div>
    </div>

    <div class="disp-body">
      <div class="disp-main">
        <div class="disp-kicker">Now On Stage · 正在登台</div>
        <div class="disp-name">{{ current?.name || '等待叫号' }}</div>
        <div class="disp-sub">
          <span>{{ current?.college || '—' }}</span><span class="sep"></span>
          <span>{{ current?.program || '—' }}</span><span class="sep"></span>
          <span>第 {{ current?.stageRound || 1 }} 轮</span>
        </div>
        <div class="disp-code">
          <span class="badge">{{ current?.code || '—' }}</span>
          <span>公开编号 · 请按此核验</span>
        </div>
      </div>

      <div class="disp-side">
        <div class="ds-head">接下来 · 候场队列</div>
        <div class="disp-queue">
          <div v-for="(q, i) in preview" :key="q.queueItemId" class="disp-q">
            <span class="qn">{{ String(i + 1).padStart(2, '0') }}</span>
            <div class="qi"><b>{{ q.name }}</b><span>{{ q.college }} · {{ q.program || '—' }}</span></div>
            <span class="qs">{{ q.status === 'WAITING' ? '候场中' : '等待中' }}</span>
          </div>
          <div v-if="!preview.length" class="disp-q" style="opacity: 0.6">
            <span class="qn">—</span>
            <div class="qi"><b>暂无候场</b><span>队列为空</span></div>
            <span class="qs">—</span>
          </div>
        </div>
        <div style="margin-top: auto; display: flex; align-items: center; gap: 10px; font-size: 12px; color: #7e92a8; letter-spacing: 1px">
          <Icon name="users" />候场 {{ state?.waitingTotal ?? 0 }} 人 · 已完成 {{ state?.completedTotal ?? 0 }} 人
        </div>
      </div>
    </div>

    <div class="disp-foot">
      <div class="disp-verse">— 铭记今日 · 奔向更远的明天 —</div>
      <div class="tick"><Icon name="clock" />{{ clock }} · 启航大礼堂</div>
    </div>
  </div>
</template>

<style scoped>
.disp-body {
  grid-template-columns: 1.65fr 1fr;
}
.disp-clock {
  font-family: var(--serif);
  font-size: 16px;
  color: #c9d6e3;
  letter-spacing: 2px;
  font-variant-numeric: tabular-nums;
}
.disp-status .live.off {
  background: #b06a5a;
}
</style>
