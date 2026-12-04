<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRoute } from 'vue-router';
import Toast from './components/Toast.vue';
import OverlayScrollbars from './components/OverlayScrollbars.vue';
import WorkspaceNavigation from './components/WorkspaceNavigation.vue';

const route = useRoute();
const workspace = computed(() => !!route.meta.navKey && !route.meta.bare && !route.meta.public);
const motion = matchMedia('(prefers-reduced-motion: reduce)');
const reducedMotion = ref(motion.matches);
const syncMotion = () => { reducedMotion.value = motion.matches; };
onMounted(() => motion.addEventListener('change', syncMotion));
onBeforeUnmount(() => motion.removeEventListener('change', syncMotion));
</script>

<template>
  <WorkspaceNavigation v-if="workspace" />
  <div :class="{ 'workspace-route-stack': workspace }">
    <router-view v-slot="{ Component }">
      <Transition name="workspace-page" :css="workspace && !reducedMotion"
        :duration="workspace && !reducedMotion ? { enter: 280, leave: 320 } : 0">
        <component :is="Component" />
      </Transition>
    </router-view>
  </div>
  <Toast />
  <OverlayScrollbars />
</template>
