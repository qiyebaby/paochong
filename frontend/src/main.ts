import { createApp } from 'vue';
import { createPinia } from 'pinia';
import 'ant-design-vue/dist/reset.css';
import './styles/theme.css';
import './styles/typography.css';
import App from './App.vue';
import { router } from './router';

// 管理端一键登录：从 URL hash 接收令牌存入本标签页 sessionStorage 后立即清除 hash
try {
  const match = location.hash.match(/impersonate=([A-Za-z0-9_-]+)/);
  if (match) {
    sessionStorage.setItem('paochong-impersonate-token', match[1]);
    history.replaceState(null, '', location.pathname + location.search);
  }
} catch { /* storage restricted */ }

router.afterEach(() => {
  try { if (location.hash.includes('impersonate=')) history.replaceState(null, '', location.pathname + location.search); } catch { /* ignore */ }
});
createApp(App).use(createPinia()).use(router).mount('#app');
