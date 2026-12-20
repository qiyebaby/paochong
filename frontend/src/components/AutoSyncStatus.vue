<script setup lang="ts">
import { computed } from 'vue';
import { useAutoSyncStore } from '../stores/auto-sync';

const autoSync = useAutoSyncStore();
const visible = computed(() => {
  const state = autoSync.result?.state;
  return state === 'SYNCING' || state === 'FAILED';
});
const text = computed(() => {
  const value = autoSync.result;
  if (!value) return '';
  const name = value.providerName ?? '当前来源';
  if (value.state === 'SYNCING') return `正在同步${name}最新记录…`;
  if (value.state === 'FAILED') return `${name}同步未完成，可到设备管理手动同步`;
  return '';
});
</script>
<template>
  <span v-if="visible" class="auto-sync-status" :class="{ failed: autoSync.result?.state === 'FAILED' }" role="status">
    <i v-if="autoSync.result?.state === 'SYNCING'" class="auto-sync-spinner" aria-hidden="true" />
    {{ text }}
    <RouterLink v-if="autoSync.result?.state === 'FAILED'" to="/devices">去处理</RouterLink>
  </span>
</template>
<style scoped>
.auto-sync-status{display:inline-flex;align-items:center;gap:7px;font-size:12px;color:var(--muted);white-space:nowrap}
.auto-sync-status.failed{color:#b7791f}
.auto-sync-status a{color:inherit;text-decoration:underline}
.auto-sync-spinner{width:13px;height:13px;border-radius:50%;border:2px solid var(--border);border-top-color:var(--accent,#269b65);animation:auto-sync-spin .8s linear infinite;flex-shrink:0}
@keyframes auto-sync-spin{to{transform:rotate(360deg)}}
</style>
