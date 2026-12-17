import { defineStore } from 'pinia';
import { ref } from 'vue';

export const useThemeStore = defineStore('theme', () => {
  const theme = ref<'light' | 'dark'>(document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light');
  function toggle() {
    theme.value = theme.value === 'dark' ? 'light' : 'dark';
    document.documentElement.dataset.theme = theme.value;
    try { localStorage.setItem('ai-running-studio-preview-theme', theme.value); } catch { /* Themes work when storage is restricted. */ }
  }
  return { theme, toggle };
});
