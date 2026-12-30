<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { Alert, Button, Checkbox, message as toast } from 'ant-design-vue';
import { errorMessage } from '../../api/client';
import {
  AI_RACE_FIELDS, aiRaceApi, aiRaceFieldLabel, formatConfidence, isAiImageField, isImageValue,
  type AiBatchItem, type AiBatchItemResult, type AiBatchResult,
} from '../../api/aiRace';

const props = defineProps<{ outcome: AiBatchResult }>();
const emit = defineEmits<{ executed: [] }>();

interface ItemState extends AiBatchItem { checked: boolean; result?: AiBatchItemResult }
const items = ref<ItemState[]>([]);
const executing = ref(false);
const executedMessage = ref('');

watch(() => props.outcome, (outcome) => {
  // 同一清单追加新项时保留已勾选/已执行状态，不重置。
  const prior = new Map(items.value.map(i => [i.name + '|' + (i.raceDate ?? ''), i]));
  items.value = (outcome?.items ?? []).map(item => {
    const old = prior.get(item.name + '|' + (item.raceDate ?? ''));
    return old ? { ...item, checked: old.checked, result: old.result }
      : { ...item, checked: item.defaultSelected };
  });
}, { immediate: true });

const statusMeta: Record<string, { label: string; cls: string }> = {
  NEW: { label: '新赛事 · 待入库', cls: 'success' },
  UPDATE: { label: '已有 · 可更新', cls: 'warn' },
  UP_TO_DATE: { label: '已最新 · 跳过', cls: 'neutral' },
  CONFLICT: { label: '冲突 · 不自动合并', cls: 'danger-tag' },
};
const checkedItems = computed(() => items.value.filter(i => i.checked && !i.result));
const selectableCount = computed(() => items.value.filter(i => i.status !== 'UP_TO_DATE').length);

function selectTrusted() {
  items.value.forEach(i => { if (!i.result) i.checked = i.defaultSelected; });
}
function clearChecked() {
  items.value.forEach(i => { if (!i.result) i.checked = false; });
}
function visibleFields(item: ItemState) {
  return AI_RACE_FIELDS
    .map(f => ({ ...f, value: item.fields[f.key], source: item.fieldSources?.[f.key] }))
    .filter(f => f.value !== null && f.value !== undefined && String(f.value).trim() !== '');
}
function actionableRows(item: ItemState) {
  return (item.rows ?? []).filter(r => r.status === '补全' || r.status === '官方变更');
}

async function execute() {
  if (!checkedItems.value.length || executing.value) return;
  executing.value = true;
  try {
    const payload = checkedItems.value.map(item => ({
      mode: (item.status === 'UPDATE' ? 'update' : 'create') as 'create' | 'update',
      existingRaceId: item.existingRaceId,
      fields: item.fields,
      fieldSources: item.fieldSources ?? {},
    }));
    const result = await aiRaceApi.batchExecute(payload);
    // 逐场结果按顺序回填到对应清单项
    checkedItems.value.forEach((item, index) => { item.result = result.results[index]; });
    executedMessage.value = result.message;
    toast.success(result.message, 6);
    emit('executed');
  } catch (e) {
    toast.error(errorMessage(e), 6);
  } finally {
    executing.value = false;
  }
}
</script>

<template>
  <div class="batch-card">
    <div class="batch-head">
      <strong>批量更新清单</strong>
      <span class="batch-counts">
        共 {{ outcome.total }} 场 · 新赛事 {{ outcome.newCount }} · 可更新 {{ outcome.updateCount }}
        · 已最新 {{ outcome.upToDateCount }} · 冲突 {{ outcome.conflictCount }}
      </span>
    </div>
    <p v-if="outcome.message" class="batch-message">{{ outcome.message }}</p>
    <div class="batch-bar">
      <span>已勾选 {{ checkedItems.length }} / 可执行 {{ selectableCount }} 场（默认全选可信，冲突与低可信默认不选）</span>
      <span class="batch-actions">
        <Button size="small" :disabled="executing" @click="selectTrusted">勾选可信</Button>
        <Button size="small" :disabled="executing" @click="clearChecked">清空勾选</Button>
        <Button size="small" type="primary" :loading="executing"
          :disabled="!checkedItems.length" @click="execute">
          执行所选 {{ checkedItems.length }} 场
        </Button>
      </span>
    </div>
    <Alert v-if="executedMessage" type="success" show-icon class="batch-alert" :message="executedMessage" />
    <div v-for="item in items" :key="item.key" class="batch-item" :class="{ done: item.result }">
      <Checkbox v-model:checked="item.checked"
        :disabled="executing || !!item.result || item.status === 'UP_TO_DATE'" />
      <div class="batch-main">
        <div class="batch-title">
          <strong>{{ item.name || '未命名赛事' }}</strong>
          <span class="tag" :class="statusMeta[item.status]?.cls">{{ statusMeta[item.status]?.label ?? item.status }}</span>
          <span v-if="item.existingRaceId" class="tag neutral">库中 #{{ item.existingRaceId }}</span>
          <span v-if="item.result" class="tag" :class="item.result.action === 'FAILED' || item.result.action === 'CONFLICT' ? 'danger-tag' : 'success'">
            {{ item.result.message }}
          </span>
        </div>
        <div class="batch-meta">
          {{ [item.raceDate, item.province, item.city].filter(Boolean).join(' · ') || '日期/地区待确认' }}
          <template v-if="item.status === 'UPDATE' && actionableRows(item).length">
            · 将{{ actionableRows(item).map(r => (r.status === '补全' ? '补全' : '官方变更') + '「' + (r.label || aiRaceFieldLabel(r.field)) + '」').join('、') }}
          </template>
          <template v-if="item.status === 'CONFLICT'"> · 勾选执行将作为新赛事单独入库，不与库中赛事合并</template>
        </div>
        <p v-if="item.conflicts?.length" class="batch-conflict">{{ item.conflicts.join('；') }}</p>
        <p v-if="item.note" class="batch-note">{{ item.note }}</p>
        <details class="batch-detail">
          <summary>查看字段与来源</summary>
          <div class="field-grid">
            <div v-for="f in visibleFields(item)" :key="f.key" class="field-item"
              :class="{ wide: f.key === 'intro' || isAiImageField(f.key) }">
              <small>{{ f.label }}</small>
              <span v-if="isAiImageField(f.key) && isImageValue(f.value)" class="field-image">
                <img :src="f.value" :alt="f.label" />
                <a :href="f.value" target="_blank" rel="noopener noreferrer">查看原图 ↗</a>
              </span>
              <span v-else class="field-value">{{ f.value }}</span>
              <span v-if="f.source?.sourceUrl || f.source?.confidence != null" class="field-source">
                <a v-if="f.source?.sourceUrl" :href="f.source.sourceUrl" target="_blank" rel="noopener noreferrer">来源 ↗</a>
                <span v-if="f.source?.confidence != null">置信度 {{ formatConfidence(f.source.confidence) }}</span>
              </span>
            </div>
          </div>
          <div v-if="item.rows?.length" class="row-list">
            <div v-for="row in item.rows" :key="row.field" class="row-line">
              <span class="tag" :class="row.status === '补全' || row.status === '官方变更' ? 'success' : 'neutral'">{{ row.status }}</span>
              {{ row.label || aiRaceFieldLabel(row.field) }}：{{ row.current || '（空）' }} → {{ row.suggested }}
            </div>
          </div>
        </details>
      </div>
    </div>
    <p v-if="!items.length" class="batch-empty">清单为空，调整月份/省份后重新检索。</p>
  </div>
</template>

<style scoped>
.batch-card{border:1px solid var(--border);border-radius:14px;padding:16px 18px;background:var(--surface)}
.batch-head{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}
.batch-head strong{font-size:15px}
.batch-counts{font-size:12.5px;color:var(--muted)}
.batch-message{font-size:13px;color:var(--muted);margin:8px 0 0;line-height:1.65}
.batch-bar{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin:12px 0;font-size:13px;color:var(--muted)}
.batch-actions{display:flex;gap:8px;flex-wrap:wrap}
.batch-alert{margin-bottom:12px;border-radius:10px}
.batch-item{display:flex;gap:11px;align-items:flex-start;padding:12px 2px;border-top:1px solid var(--border)}
.batch-item.done{opacity:.75}
.batch-main{flex:1;min-width:0}
.batch-title{display:flex;align-items:center;gap:9px;flex-wrap:wrap;font-size:14.5px}
.batch-meta{font-size:12.5px;color:var(--muted);margin-top:4px;line-height:1.6}
.batch-conflict{font-size:12.5px;color:#b42318;margin:5px 0 0;line-height:1.6}
:root[data-theme=dark] .batch-conflict{color:#fda29b}
.batch-note{font-size:12.5px;color:var(--muted);margin:4px 0 0}
.batch-detail{margin-top:7px;font-size:12.5px}
.batch-detail summary{cursor:pointer;color:var(--green)}
.field-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(210px,1fr));gap:10px 18px;margin-top:10px}
.field-item{display:flex;flex-direction:column;gap:2px;min-width:0}
.field-item.wide{grid-column:1/-1}
.field-image{display:flex;flex-direction:column;gap:6px;align-items:flex-start}
.field-image img{max-width:320px;max-height:180px;object-fit:contain;border-radius:8px;border:1px solid var(--border)}
.field-image a{font-size:12px}
.field-item small{color:var(--muted);font-size:11.5px}
.field-value{font-size:13px;overflow-wrap:anywhere;white-space:pre-line}
.field-source{display:flex;gap:9px;font-size:11.5px;color:var(--muted)}
.row-list{margin-top:10px;display:flex;flex-direction:column;gap:6px;font-size:12.5px}
.row-line{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.batch-empty{color:var(--muted);font-size:13px;margin:8px 0 0}
.danger-tag{color:#b42318;background:#fef3f2}
:root[data-theme=dark] .danger-tag{color:#fda29b;background:#3a1d1a}
</style>
