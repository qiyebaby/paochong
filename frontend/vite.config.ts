import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig({
  plugins: [vue()],
  build: {rollupOptions:{output:{manualChunks(id){const normalized=id.replaceAll('\\','/');if(normalized.includes('/node_modules/zrender/'))return 'chart-renderer';if(normalized.includes('/node_modules/echarts/'))return 'chart-engine';if(['/node_modules/@vue/','/node_modules/vue/','/node_modules/vue-router/','/node_modules/vue-demi/','/node_modules/pinia/'].some(part=>normalized.includes(part)))return 'vue-vendor';}}}},
  server: {
    host: '127.0.0.1', port: 5173, strictPort: true,
    // 关掉 Vite 自带 CORS：华为训练营书签跨源回传的预检（含 Private Network Access）
    // 必须透传给后端处理，Vite 默认拦截会缺 Allow-Origin/PNA 头导致浏览器拒绝。
    cors: false,
    proxy: { '/api': { target: process.env.STUDIO_API_TARGET || 'http://127.0.0.1:8080', changeOrigin: true }, '/_AMapService': { target: process.env.STUDIO_API_TARGET || 'http://127.0.0.1:8080', changeOrigin: true } },
  },
  preview: { host: '127.0.0.1', port: 5173, strictPort: true },
});
