<script setup lang="ts">
import { computed } from 'vue';
import { Button, Table, TableColumn } from 'ant-design-vue';
import {
  aiRaceFieldLabel, formatConfidence, isTrustedRow, type AiProposalRow,
} from '../../api/aiRace';

const props = withDefaults(defineProps<{
  rows: AiProposalRow[];
  selected: string[];
  disabled?: boolean;
}>(), { disabled: false });
const emit = defineEmits<{ 'update:selected': [fields: string[]] }>();

const selectable = (row: AiProposalRow) =>
  row.suggested !== null && row.suggested !== undefined && String(row.suggested).trim() !== ''
  && String(row.current ?? '') !== String(row.suggested);
const trustedFields = computed(() => props.rows.filter(isTrustedRow).map(r => r.field));
const rowSelection = computed(() => ({
  selectedRowKeys: props.selected,
  preserveSelectedRowKeys: true,
  onChange: (keys: (string | number)[]) => emit('update:selected', keys.map(String)),
  getCheckboxProps: (record: AiProposalRow) => ({ disabled: props.disabled || !selectable(record) }),
}));

const statusLabel: Record<string, string> = {
  CONFIRMED: '已确认', TRUSTED: '可信', VERIFIED: '已核实', OFFICIAL: '官方来源',
  PENDING: '待确认', UNCONFIRMED: '待确认', CONFLICT: '有冲突', LOW: '低置信',
  SUGGESTED: '建议', UNCHANGED: '无变化', MISSING: '仍缺失', EMPTY: '无建议',
};
const statusClass = (status: string) => {
  const s = String(status ?? '').toUpperCase();
  if (['CONFIRMED', 'TRUSTED', 'VERIFIED', 'OFFICIAL'].includes(s)) return 'success';
  if (s === 'CONFLICT') return 'danger-tag';
  if (['PENDING', 'UNCONFIRMED', 'LOW'].includes(s)) return 'warn';
  return 'neutral';
};
</script>

<template>
  <div class="proposal">
    <div class="proposal-bar">
      <span>共 {{ rows.length }} 个字段，其中可信 {{ trustedFields.length }} 个，已勾选 {{ selected.length }} 个</span>
      <span class="proposal-actions">
        <Button size="small" :disabled="disabled || !trustedFields.length"
          @click="emit('update:selected', [...trustedFields])">一键勾选可信</Button>
        <Button size="small" :disabled="disabled || !selected.length"
          @click="emit('update:selected', [])">清空勾选</Button>
      </span>
    </div>
    <Table :data-source="rows" row-key="field" size="small" :row-selection="rowSelection"
      :pagination="{ pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 个字段' }"
      :scroll="{ x: 920 }" :locale="{ emptyText: '暂无可补全的字段建议' }">
      <TableColumn title="字段" width="130">
        <template #default="{ record }">{{ record.label || aiRaceFieldLabel(record.field) }}</template>
      </TableColumn>
      <TableColumn title="当前值" width="200">
        <template #default="{ record }"><span :class="{ muted: !record.current }">{{ record.current || '（空）' }}</span></template>
      </TableColumn>
      <TableColumn title="建议值" width="240">
        <template #default="{ record }">
          <span v-if="record.suggested" class="suggested">{{ record.suggested }}</span>
          <span v-else class="muted">未查到，留空</span>
        </template>
      </TableColumn>
      <TableColumn title="置信度" width="90">
        <template #default="{ record }">{{ formatConfidence(record.confidence) }}</template>
      </TableColumn>
      <TableColumn title="状态" width="110">
        <template #default="{ record }">
          <span class="tag" :class="statusClass(record.status)">{{ statusLabel[String(record.status ?? '').toUpperCase()] ?? record.status ?? '-' }}</span>
        </template>
      </TableColumn>
      <TableColumn title="来源" width="150">
        <template #default="{ record }">
          <a v-if="record.sourceUrl" :href="record.sourceUrl" target="_blank" rel="noopener noreferrer">查看来源 ↗</a>
          <span v-else class="muted">-</span>
        </template>
      </TableColumn>
    </Table>
  </div>
</template>

<style scoped>
.proposal-bar{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:10px;font-size:13px;color:var(--muted)}
.proposal-actions{display:flex;gap:8px}
.suggested{font-weight:550;overflow-wrap:anywhere}
.muted{color:var(--muted)}
.danger-tag{color:#b42318;background:#fef3f2}
:root[data-theme=dark] .danger-tag{color:#fda29b;background:#3a1d1a}
</style>
