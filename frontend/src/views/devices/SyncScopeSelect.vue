<script setup lang="ts">
import {Select} from 'ant-design-vue';
import {SYNC_SCOPE_OPTIONS} from './sync-scope';
defineProps<{disabled?:boolean}>();
const value=defineModel<string>({default:'days:90'});
</script>
<template>
  <Select v-model:value="value" class="sync-scope-select" style="width:190px" :disabled="disabled"
    :options="SYNC_SCOPE_OPTIONS" aria-label="同步范围">
    <template #suffixIcon>
      <svg class="sync-scope-chevron" viewBox="0 0 24 24" aria-hidden="true"><path d="m6 9 6 6 6-6"/></svg>
    </template>
  </Select>
</template>
<style scoped>
.sync-scope-chevron{width:14px;height:14px;fill:none;stroke:currentColor;stroke-width:2.2;stroke-linecap:round;stroke-linejoin:round}
.sync-scope-select :deep(.ant-select-arrow){display:flex;align-items:center;color:var(--muted)}
</style>
