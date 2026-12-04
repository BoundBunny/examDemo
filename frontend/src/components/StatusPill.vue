<script setup lang="ts">
import { computed } from 'vue';

const props = withDefaults(
  defineProps<{ status?: string | null; label?: string; dot?: boolean }>(),
  { status: '', label: '', dot: true },
);

const MAP: Record<string, { label: string; cls: string }> = {
  // participant check-in / stage
  CHECKED_IN: { label: '已签到', cls: 'green' },
  NOT_CHECKED_IN: { label: '未签到', cls: 'gray' },
  WAITING: { label: '候场中', cls: 'amber' },
  ON_STAGE: { label: '正在上台', cls: 'gold' },
  DONE: { label: '已完成', cls: 'blue' },
  SKIPPED: { label: '已跳过', cls: 'gray' },
  NOT_QUEUED: { label: '未入场', cls: 'outline' },
  // event status
  ONGOING: { label: '进行中', cls: 'green' },
  PREPARING: { label: '筹备中', cls: 'amber' },
  ENDED: { label: '已结束', cls: 'gray' },
  DRAFT: { label: '草稿', cls: 'gray' },
  READY: { label: '待开始', cls: 'amber' },
  CLOSED: { label: '已结束', cls: 'gray' },
  ARCHIVED: { label: '已归档', cls: 'gray' },
  // approvals / generic
  PENDING: { label: '待审批', cls: 'amber' },
  APPROVED: { label: '已通过', cls: 'green' },
  REJECTED: { label: '已驳回', cls: 'red' },
  REVOKED: { label: '已撤销', cls: 'gray' },
  EXPIRED: { label: '已过期', cls: 'gray' },
  ACTIVE: { label: '正常', cls: 'green' },
  DISABLED: { label: '已停用', cls: 'gray' },
  SUSPENDED: { label: '已暂停', cls: 'red' },
  ENABLED: { label: '启用', cls: 'green' },
};

const info = computed(() => {
  const s = (props.status || '').toUpperCase();
  if (MAP[s]) return MAP[s];
  if (props.label) return { label: props.label, cls: 'gray' };
  return { label: props.status || '—', cls: 'gray' };
});
const text = computed(() => props.label || info.value.label);
</script>

<template>
  <span class="pill" :class="info.cls">
    <span v-if="dot" class="dot"></span>{{ text }}
  </span>
</template>
