<script setup lang="ts">
import { useRouter } from 'vue-router';
import Icon from '../components/Icon.vue';
import BrandLogo from '../components/BrandLogo.vue';

import { workspacePalette } from '../stores/palette';

const router = useRouter();
</script>

<template>
  <div class="nf-wrap workspace-theme" :data-palette="workspacePalette">
    <div class="nf-card">
      <div class="brand-mark brand-mark-sp" style="margin: 0 auto 18px"><BrandLogo compact /></div>
      <div class="nf-code">404</div>
      <h2>页面未找到</h2>
      <p class="muted">您访问的页面不存在或已被移动。</p>
      <div class="row" style="gap: 10px; justify-content: center; margin-top: 22px">
        <button class="btn ghost" @click="router.back()">返回上一页</button>
        <button class="btn gold" @click="router.push('/dashboard')"><Icon name="grid" />回到看板</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.nf-wrap {
  min-height: 100vh;
  display: grid;
  place-items: center;
  background: var(--bg, #f4f5fb);
  padding: 24px;
}
.nf-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: var(--r-lg);
  padding: 44px 40px;
  text-align: center;
  max-width: 420px;
  box-shadow: var(--shadow, 0 12px 40px rgba(20, 30, 40, 0.08));
}
.nf-code {
  font-family: var(--serif);
  font-size: 64px;
  line-height: 1;
  color: var(--gold);
  letter-spacing: 2px;
}
.nf-card h2 {
  margin: 12px 0 6px;
  font-size: 21px;
}
</style>
