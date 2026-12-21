import { defineStore } from 'pinia';
import { ref } from 'vue';
import { deviceApi } from '../api/devices';
import type { AutoSyncResult } from '../types/device';
import { useAuthStore } from './auth';

// 进入工作台/运动记录页时检查当前来源：后端判断距上次同步超过 3 分钟才真正触发，
// 这里再做 60 秒节流，页面来回切换不会重复请求。同步完成时 finishedCount 自增，页面据此刷新数据。
export const useAutoSyncStore = defineStore('auto-sync', () => {
  const result = ref<AutoSyncResult>();
  const checking = ref(false);
  const finishedCount = ref(0);
  let lastCheckAt = 0;
  const dismissedKey = ref('');
  let pending: Promise<void> | undefined;

  async function pollUntilDone() {
    // 最多轮询约 4 分钟；超时后页面自身的定时刷新仍会把新记录带出来。
    for (let i = 0; i < 80; i++) {
      await new Promise(resolve => setTimeout(resolve, 3000));
      try {
        result.value = await deviceApi.autoSyncStatus();
      } catch {
        return;
      }
      if (result.value.state !== 'SYNCING') {
        if (result.value.state === 'SUCCEEDED' || result.value.state === 'FRESH') finishedCount.value++;
        return;
      }
    }
  }

  function ensure(): Promise<void> {
    const auth = useAuthStore();
    if (!auth.can('device:manage') || !auth.can('running:access')) return Promise.resolve();
    if (pending) return pending;
    if (Date.now() - lastCheckAt < 60_000) return Promise.resolve();
    lastCheckAt = Date.now();
    checking.value = true;
    pending = (async () => {
      try {
        result.value = await deviceApi.autoSync();
        if (result.value.state === 'SYNCING') await pollUntilDone();
      } catch {
        // 自动同步失败不打扰看数据：状态留空，设备管理页可手动同步。
        result.value = undefined;
      } finally {
        checking.value = false;
        pending = undefined;
      }
    })();
    return pending;
  }

  // 手动关闭某次失败提示：同一来源同一次失败不再显示，下一次新失败仍会提示。
  function dismiss() {
    if (result.value) dismissedKey.value = `${result.value.providerCode ?? ''}:${result.value.lastSyncAt ?? ''}`;
  }
  // 切换启用来源/手动同步/连接断开后调用：清掉旧来源的缓存状态，下次进入页面按当前来源重新判断。
  function invalidate() {
    result.value = undefined;
    dismissedKey.value = '';
    lastCheckAt = 0;
  }

  return { result, checking, finishedCount, dismissedKey, ensure, dismiss, invalidate };
});
