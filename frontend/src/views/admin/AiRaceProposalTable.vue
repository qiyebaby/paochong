<script setup lang="ts">
import { computed } from 'vue';
import { Button, Table, TableColumn } from 'ant-design-vue';
import {
  aiRaceFieldLabel, formatConfidence, isAiImageField, isAiTrackField, isImageValue, isTrustedRow, type AiProposalRow,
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
  columnWidth: 44,
  selectedRowKeys: props.selected,
  preserveSelectedRowKeys: true,
  onChange: (keys: (string | number)[]) => emit('update:selected', keys.map(String)),
  getCheckboxProps: (record: AiProposalRow) => ({ disabled: props.disabled || !selectable(record) }),
}));

const confidenceClass = (v: unknown) => { const n = Number(v); return Number.isFinite(n) && n >= 0.85 ? 'high' : Number.isFinite(n) && n >= 0.6 ? 'mid' : 'low'; };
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
      :locale="{ emptyText: '暂无可补全的字段建议' }">
      <TableColumn title="字段" width="14%">
        <template #default="{ record }"><span class="field-name">{{ record.label || aiRaceFieldLabel(record.field) }}</span></template>
      </TableColumn>
      <TableColumn title="原值 → 建议值" width="45%">
        <template #default="{ record }">
          <span class="change">
            <span class="old" :class="{ muted: !record.current }">{{ record.current || '（空）' }}</span>
            <span class="arrow">→</span>
            <span v-if="record.suggested && isAiImageField(record.field) && isImageValue(record.suggested)" class="suggested image-suggested">
              <img v-if="record.preview || record.field !== 'routeMapUrl'" :src="record.preview || record.suggested" :alt="record.label || aiRaceFieldLabel(record.field)" />
              <span v-if="record.previewNote" class="preview-note">{{ record.previewNote }}</span>
              <a :href="record.suggested" target="_blank" rel="noopener noreferrer">查看原图 ↗</a>
            </span>
            <span v-else-if="record.suggested && record.field === 'routeDescription'" class="suggested route-text">{{ record.suggested }}</span>
            <a v-else-if="record.suggested && isAiTrackField(record.field)" class="suggested track-link"
              :href="record.suggested" target="_blank" rel="noopener noreferrer">轨迹文件 ↗（确认后下载解析入轨）</a>
            <span v-else-if="record.suggested" class="suggested">{{ record.suggested }}</span>
            <span v-else class="muted">未查到，留空</span>
          </span>
        </template>
      </TableColumn>
      <TableColumn title="置信度" width="11%">
        <template #default="{ record }"><span class="conf" :class="confidenceClass(record.confidence)">{{ formatConfidence(record.confidence) }}</span></template>
      </TableColumn>
      <TableColumn title="状态" width="12%">
        <template #default="{ record }">
          <span class="tag" :class="statusClass(record.status)">{{ statusLabel[String(record.status ?? '').toUpperCase()] ?? record.status ?? '-' }}</span>
        </template>
      </TableColumn>
      <TableColumn title="来源" width="12%">
        <template #default="{ record }">
          <a v-if="record.sourceUrl" :href="record.sourceUrl" target="_blank" rel="noopener noreferrer">查看来源 ↗</a>
          <span v-else class="muted">-</span>
        </template>
      </TableColumn>
    </Table>
  </div>
</template>

<style scoped>
.proposal-bar{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:12px;font-size:13px;color:var(--muted)}
.proposal-actions{display:flex;gap:8px}
.proposal :deep(.ant-table){border:1px solid var(--border);border-radius:12px;overflow:hidden}
.proposal :deep(.ant-table table){table-layout:fixed;width:100%}
.proposal :deep(.ant-table-thead>tr>th){background:var(--soft);font-size:12.5px;color:var(--muted);font-weight:600;white-space:nowrap}
.proposal :deep(.ant-table-tbody>tr>td){padding:11px 12px;overflow-wrap:anywhere;word-break:break-word}
.field-name{white-space:nowrap;font-weight:550}
.change{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.old{white-space:pre-line;color:var(--muted);text-decoration:line-through;text-decoration-color:#00000030;overflow-wrap:anywhere}
.old.muted{text-decoration:none}
.arrow{color:var(--green);font-weight:700;flex-shrink:0}
.suggested{white-space:pre-line;font-weight:600;color:var(--text);background:var(--green-soft);border-radius:7px;padding:2px 9px;overflow-wrap:anywhere}
.image-suggested{display:inline-flex;flex-direction:column;gap:6px;padding:8px}
.image-suggested img{max-width:280px;max-height:160px;object-fit:contain;border-radius:8px;background:var(--surface)}
.image-suggested a{font-size:12px;font-weight:500}
.preview-note{font-size:12px;font-weight:500;color:#b45309;white-space:pre-line}
.route-text{display:block;max-height:120px;overflow-y:auto;font-weight:500;line-height:1.7}
.track-link{text-decoration:none}
.conf{display:inline-block;border-radius:99px;padding:2px 10px;font-size:12px;font-weight:600;background:var(--soft);color:var(--muted);white-space:nowrap}
.proposal :deep(.tag){white-space:nowrap}
.conf.high{background:var(--green-soft);color:var(--green)}
.conf.mid{background:#fff4e0;color:#b45309}
:root[data-theme=dark] .conf.mid{background:#3a2c14;color:#fbbf24}
.muted{color:var(--muted)}
.danger-tag{color:#b42318;background:#fef3f2}
:root[data-theme=dark] .danger-tag{color:#fda29b;background:#3a1d1a}
</style>
