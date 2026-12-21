<script setup lang="ts">
import { computed } from 'vue';
import { useAutoSyncStore } from '../stores/auto-sync';

const props = defineProps<{ providerFilter?: string }>();
const autoSync = useAutoSyncStore();
const visible = computed(() => {
  const value = autoSync.result;
  const state = value?.state;
  if (state !== 'SYNCING' && state !== 'FAILED') return false;
  // 列表已筛选到其他来源时，不显示当前启用来源的同步提示，避免跨来源残留误导。
  if (props.providerFilter && value?.providerCode !== props.providerFilter) return false;
  if (state === 'FAILED' && autoSync.dismissedKey === `${value?.providerCode ?? ''}:${value?.lastSyncAt ?? ''}`) return false;
  return true;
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
    <button v-if="autoSync.result?.state === 'FAILED'" type="button" class="auto-sync-close" aria-label="关闭同步提示" @click="autoSync.dismiss()">×</button>
  </span>
</template>
<style scoped>
.auto-sync-status{display:inline-flex;align-items:center;gap:7px;font-size:12px;color:var(--muted);white-space:nowrap}
.auto-sync-status.failed{color:#b7791f}
.auto-sync-status a{color:inherit;text-decoration:underline}
.auto-sync-close{border:0;background:transparent;color:inherit;cursor:pointer;font-size:14px;line-height:1;padding:0 2px}
.auto-sync-spinner{width:13px;height:13px;border-radius:50%;border:2px solid var(--border);border-top-color:var(--accent,#269b65);animation:auto-sync-spin .8s linear infinite;flex-shrink:0}
@keyframes auto-sync-spin{to{transform:rotate(360deg)}}
</style>
