<script setup lang="ts">
import Toast from './components/Toast.vue';
</script>

<template>
  <router-view v-slot="{ Component }">
    <component :is="Component" />
  </router-view>
  <Toast />
</template>
