import { createApp } from 'vue';
import App from './App.vue';
import router from './router';
import './styles/app.css';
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

createApp(App).use(router).mount('#app');
