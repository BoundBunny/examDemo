<script setup lang="ts">
import { onMounted } from 'vue';
import { useRouter } from 'vue-router';
import { authState, roleHome } from '../stores/auth';

const router = useRouter();
onMounted(() => {
  router.replace(roleHome(authState.user?.sysRole));
});
</script>

<template>
  <div class="home-redirect">
    <div class="spinner"></div>
  </div>
</template>

<style scoped>
.home-redirect {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 60vh;
}
</style>
