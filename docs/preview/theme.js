(() => {
  'use strict';
  const key = 'ai-running-studio-preview-theme';
  const root = document.documentElement;
  let theme = 'light';
  try {
    const saved = localStorage.getItem(key);
    if (saved === 'light' || saved === 'dark') theme = saved;
  } catch { /* Browsers that block storage still support theme switching. */ }
  root.dataset.theme = theme;

  document.addEventListener('DOMContentLoaded', () => {
    const toggle = document.getElementById('theme-toggle');
    const label = document.getElementById('theme-label');
    function applyTheme(next) {
      root.dataset.theme = next;
      const text = next === 'dark' ? '切换到亮色模式' : '切换到暗色模式';
      toggle.setAttribute('aria-label', text);
      toggle.setAttribute('title', text);
      toggle.setAttribute('aria-pressed', String(next === 'dark'));
      label.textContent = next === 'dark' ? '亮色模式' : '暗色模式';
    }
    applyTheme(theme);
    toggle.addEventListener('click', () => {
      const next = root.dataset.theme === 'dark' ? 'light' : 'dark';
      applyTheme(next);
      try { localStorage.setItem(key, next); } catch { /* Optional persistence. */ }
    });

    const button = document.getElementById('health-check');
    const badge = document.getElementById('health-status');
    const feedback = document.getElementById('health-feedback');
    async function checkHealth() {
      button.disabled = true;
      badge.className = 'tag tag-neutral';
      badge.textContent = '检查中';
      feedback.textContent = '正在检查辅助页服务…';
      try {
        const response = await fetch('/health', { cache: 'no-store', signal: AbortSignal.timeout(5000) });
        const health = await response.json();
        if (!response.ok || health.service !== 'ai-running-studio-batch001-preview' || health.status !== 'UP') throw new Error('Unexpected health response');
        badge.className = 'tag tag-ok';
        badge.textContent = '运行正常';
        feedback.textContent = 'HTTP 200 · 检查于 ' + new Date().toLocaleTimeString('zh-CN', { hour12: false });
      } catch {
        badge.className = 'tag tag-warn';
        badge.textContent = '检查失败';
        feedback.textContent = '辅助页健康检查失败，请确认服务运行后重试。';
      } finally { button.disabled = false; }
    }
    button.addEventListener('click', checkHealth);
    checkHealth();
  });
})();
