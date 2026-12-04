<script setup lang="ts">
withDefaults(defineProps<{ inverse?: boolean; compact?: boolean }>(), { inverse:false, compact:false });
</script>
<template>
  <span class="pencil-logo" :class="{ inverse, compact }" aria-label="signature pencil">
    <svg viewBox="0 0 42 30" aria-hidden="true"><path d="M2 15Q21-8 40 15Q21 38 2 15Z" fill="currentColor"/><circle cx="21" cy="15" r="8" fill="var(--pencil-yellow,#f5df40)"/><circle cx="21" cy="15" r="4" fill="currentColor"/></svg>
    <span class="pencil-logo-name">signature<br/><b>pencil</b></span>
  </span>
</template>
<style scoped>
.pencil-logo{display:inline-flex;align-items:center;gap:12px;color:#272720;font-family:Arial,'Microsoft YaHei',sans-serif;flex-shrink:0}
.pencil-logo svg{width:42px;height:32px;flex-shrink:0;overflow:visible}
.pencil-logo-name{font-size:23px;line-height:.9;letter-spacing:-.7px;font-weight:400}.pencil-logo-name b{font-weight:400}
.pencil-logo.inverse{color:#f7f4e9}.pencil-logo.compact{gap:9px}.pencil-logo.compact svg{width:31px;height:25px}.pencil-logo.compact .pencil-logo-name{font-size:17px}
</style>
