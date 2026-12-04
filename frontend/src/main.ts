import { createApp } from 'vue';
import App from './App.vue';
import router from './router';
import './styles/app.css';
import './styles/keynote.css';
import './styles/pencil.css';
import './styles/workspace.css';
import { loadStoredToken, clearAuth } from './stores/auth';
import { setUnauthorizedHandler } from './api/client';

// restore bearer token early so the first request can carry it
loadStoredToken();

// when a refresh finally fails, drop auth and bounce to login
setUnauthorizedHandler(() => {
  clearAuth();
  const loginPath = location.pathname.startsWith('/student') ? '/student/login' : '/login';
  if (location.pathname !== loginPath) {
    location.href = `${loginPath}?redirect=${encodeURIComponent(location.pathname + location.search)}`;
  }
});

// 版本更新兜底：发布新构建后，浏览器可能仍持有旧的 index.html / 旧 chunk 引用。
// 若某个懒加载路由组件（动态 import）因旧资源已删除而加载失败，自动整页重载一次，
// 拿到最新的 index.html 与资源，避免“登录成功却卡在登录页”之类的假死。
const RELOAD_FLAG = 'sp-chunk-reload-at';
window.addEventListener('vite:preloadError', () => autoReloadForNewVersion());
window.addEventListener('error', (e) => {
  const msg = (e?.message || String(e?.error || '')) + ' ' + ((e?.target as any)?.src || '');
  if (/dynamically imported module|Importing a module script failed|Failed to fetch dynamically|Loading chunk \d+ failed/i.test(msg)) {
    autoReloadForNewVersion();
  }
}, true);

function autoReloadForNewVersion(): void {
  const last = Number(sessionStorage.getItem(RELOAD_FLAG) || 0);
  // 30 秒内只自动重载一次，防止资源真的缺失时陷入无限刷新
  if (Date.now() - last < 30_000) return;
  sessionStorage.setItem(RELOAD_FLAG, String(Date.now()));
  location.reload();
}

createApp(App).use(router).mount('#app');
