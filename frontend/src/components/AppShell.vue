<script setup lang="ts">
import { workspacePalette } from '../stores/palette';

// Keep the existing view API while the navigation lives across route changes.
defineProps<{ crumb?: string; activeKey?: string }>();
</script>

<template>
  <div class="app workspace-app workspace-theme" :data-palette="workspacePalette">
    <div class="main">
      <main id="workspace-content" class="content" tabindex="-1"><slot /></main>
    </div>
  </div>
</template>
