<script setup lang="ts">
import { toasts, dismiss, type ToastKind } from '../composables/toast';
import Icon from './Icon.vue';

const iconFor: Record<ToastKind, string> = {
  success: 'checkCircle',
  error: 'warn',
  info: 'info',
  warn: 'warn',
};
</script>

<template>
  <div class="toast-stack">
    <transition-group name="toast">
      <div v-for="t in toasts" :key="t.id" class="toast-item" :class="t.kind" @click="dismiss(t.id)">
        <Icon :name="iconFor[t.kind]" />
        <span class="tm">{{ t.message }}</span>
        <button class="tx" @click.stop="dismiss(t.id)"><Icon name="x" /></button>
      </div>
    </transition-group>
  </div>
</template>

<style scoped>
.toast-stack {
  position: fixed;
  top: 18px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 2000;
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: min(92vw, 440px);
  pointer-events: none;
}
.toast-item {
  pointer-events: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  border-radius: 12px;
  background: #fff;
  box-shadow: var(--sh);
  border: 1px solid var(--line);
  font-size: 13.5px;
  color: var(--ink);
  cursor: pointer;
}
.toast-item :deep(.ic) {
  width: 18px;
  height: 18px;
  flex: none;
}
.toast-item.success {
  border-left: 4px solid var(--green);
}
.toast-item.success :deep(.ic) {
  color: var(--green);
}
.toast-item.error {
  border-left: 4px solid var(--red);
}
.toast-item.error :deep(.ic) {
  color: var(--red);
}
.toast-item.warn {
  border-left: 4px solid var(--amber);
}
.toast-item.warn :deep(.ic) {
  color: var(--amber);
}
.toast-item.info {
  border-left: 4px solid var(--blue);
}
.toast-item.info :deep(.ic) {
  color: var(--blue);
}
.tm {
  flex: 1;
  line-height: 1.45;
}
.tx {
  background: none;
  border: none;
  color: var(--muted-2);
  cursor: pointer;
  padding: 0;
  display: inline-flex;
}
.tx :deep(.ic) {
  width: 14px;
  height: 14px;
}
.toast-enter-active,
.toast-leave-active {
  transition: all 0.24s ease;
}
.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translateY(-10px);
}
</style>
