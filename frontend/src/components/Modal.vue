<script setup lang="ts">
import { watch } from 'vue';
import Icon from './Icon.vue';

const props = withDefaults(
  defineProps<{
    modelValue: boolean;
    title?: string;
    subtitle?: string;
    width?: number;
    icon?: string;
  }>(),
  { title: '', subtitle: '', width: 520, icon: '' },
);
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>();

function close() {
  emit('update:modelValue', false);
}

watch(
  () => props.modelValue,
  (v) => {
    if (typeof document !== 'undefined') {
      document.body.style.overflow = v ? 'hidden' : '';
    }
  },
);
</script>

<template>
  <transition name="modal">
    <div v-if="modelValue" class="modal-mask" @click.self="close">
      <div class="modal-card" :style="{ maxWidth: width + 'px' }">
        <div class="modal-head">
          <div class="mh-title">
            <span v-if="icon" class="mh-ico"><Icon :name="icon" /></span>
            <div>
              <h3>{{ title }}</h3>
              <p v-if="subtitle">{{ subtitle }}</p>
            </div>
          </div>
          <button class="icon-btn bare" @click="close"><Icon name="x" /></button>
        </div>
        <div class="modal-body">
          <slot />
        </div>
        <div v-if="$slots.footer" class="modal-foot">
          <slot name="footer" />
        </div>
      </div>
    </div>
  </transition>
</template>

<style scoped>
.modal-mask {
  position: fixed;
  inset: 0;
  background: rgba(20, 30, 45, 0.46);
  z-index: 1500;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}
.modal-card {
  width: 100%;
  background: var(--paper);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-lg);
  max-height: 90vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.modal-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: 20px 22px 14px;
  border-bottom: 1px solid var(--line);
}
.mh-title {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.mh-ico {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--gold-wash);
  color: var(--gold);
  display: grid;
  place-items: center;
  flex: none;
}
.mh-title h3 {
  font-size: 17px;
  font-weight: 700;
}
.mh-title p {
  font-size: 12.5px;
  color: var(--muted);
  margin-top: 2px;
}
.modal-body {
  padding: 20px 22px;
  overflow-y: auto;
}
.modal-foot {
  padding: 14px 22px;
  border-top: 1px solid var(--line);
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  background: rgba(255, 255, 255, 0.5);
}
.modal-enter-active,
.modal-leave-active {
  transition: opacity 0.2s ease;
}
.modal-enter-from,
.modal-leave-to {
  opacity: 0;
}
.modal-enter-active .modal-card,
.modal-leave-active .modal-card {
  transition: transform 0.22s ease;
}
.modal-enter-from .modal-card,
.modal-leave-to .modal-card {
  transform: translateY(14px) scale(0.985);
}
</style>
