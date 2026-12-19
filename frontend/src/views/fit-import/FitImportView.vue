<script setup lang="ts">
import {computed, onMounted, ref} from 'vue';
import {useRouter} from 'vue-router';
import {Alert, Button, Checkbox, Input, Table, Tabs, Tag} from 'ant-design-vue';
import StudioIcon from '../../components/StudioIcon.vue';
import {fitImportApi, type FitImportResult, type FitPreview, type ManualImportRecord} from '../../api/fit-import';
import {errorMessage} from '../../api/client';

const router = useRouter();
const activeTab = ref('import');
const dragging = ref(false);
const busy = ref(false);
const error = ref('');
const url = ref('');
const preview = ref<FitPreview>();
const selected = ref<number[]>([]);
const previewPage = ref(1);
const previewPageSize = ref(10);
const result = ref<FitImportResult>();
const fileInput = ref<HTMLInputElement>();

const records = ref<ManualImportRecord[]>([]);
const recordsTotal = ref(0);
const recordsPage = ref(1);
const recordsPageSize = ref(10);
const recordsLoading = ref(false);
const recordsError = ref('');

const columns = [
  {title: '选择', key: 'select', width: 64},
  {title: '文件', dataIndex: 'fileName', key: 'fileName'},
  {title: '格式', key: 'format', width: 90},
  {title: '日期', key: 'date', width: 170},
  {title: '距离', key: 'distance', width: 100},
  {title: '时长', key: 'duration', width: 100},
  {title: '设备', dataIndex: 'device', key: 'device', width: 130},
  {title: '状态', key: 'status', width: 220},
];
const recordColumns = [
  {title: '导入时间', key: 'createdAt', width: 180},
  {title: '文件名', dataIndex: 'fileName', key: 'fileName'},
  {title: '格式', key: 'format', width: 190},
  {title: '成功', dataIndex: 'successCount', key: 'successCount', width: 80},
  {title: '跳过', dataIndex: 'skippedCount', key: 'skippedCount', width: 80},
  {title: '失败', dataIndex: 'failedCount', key: 'failedCount', width: 80},
  {title: '导入人', dataIndex: 'username', key: 'username', width: 130},
];
const importable = computed(() => preview.value?.items.filter(item => item.valid && !item.duplicate) ?? []);
// Paged view only: `selected` holds indexes across all pages, so checks survive page turns.
const pagedItems = computed(() => {
  const items = preview.value?.items ?? [];
  const start = (previewPage.value - 1) * previewPageSize.value;
  return items.slice(start, start + previewPageSize.value);
});
const formatColor = (format: string) => ({FIT: 'blue', TCX: 'purple', GPX: 'cyan'} as Record<string, string>)[format] ?? 'default';

function accept(data: FitPreview) {
  preview.value = data;
  previewPage.value = 1;
  result.value = undefined;
  selected.value = data.items.filter(item => item.valid && !item.duplicate).map(item => item.index);
}
async function upload(files: File[]) {
  const usable = files.filter(file => /\.(fit|tcx|gpx|zip)$/i.test(file.name));
  if (!usable.length) { error.value = '请选择 .fit/.tcx/.gpx 文件或含轨迹文件的 .zip 压缩包'; return; }
  busy.value = true; error.value = '';
  try { accept(await fitImportApi.preview(usable)); }
  catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; }
}
function onPick(event: Event) {
  const input = event.target as HTMLInputElement;
  void upload([...(input.files ?? [])]);
  input.value = '';
}
function onDrop(event: DragEvent) {
  dragging.value = false;
  void upload([...(event.dataTransfer?.files ?? [])]);
}
async function importUrl() {
  if (!url.value.trim()) { error.value = '请输入轨迹文件链接'; return; }
  busy.value = true; error.value = '';
  try { accept(await fitImportApi.previewUrl(url.value.trim())); }
  catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; }
}
async function loadRecords() {
  recordsLoading.value = true; recordsError.value = '';
  try {
    const page = await fitImportApi.records(recordsPage.value, recordsPageSize.value);
    records.value = page.records;
    recordsTotal.value = page.total;
  } catch (cause) { recordsError.value = errorMessage(cause); }
  finally { recordsLoading.value = false; }
}
function onRecordsPage(page: number, pageSize: number) {
  recordsPage.value = page;
  recordsPageSize.value = pageSize;
  void loadRecords();
}
function onTabChange(key: string | number) {
  if (key === 'records') void loadRecords();
}
async function confirm() {
  if (!preview.value || !selected.value.length) return;
  busy.value = true; error.value = '';
  try {
    result.value = await fitImportApi.confirm(preview.value.token, selected.value);
    preview.value = undefined;
    selected.value = [];
    recordsPage.value = 1;
    await loadRecords();
    activeTab.value = 'records';
  } catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; }
}
function onPreviewPage(page: number, pageSize: number) {
  previewPage.value = page;
  previewPageSize.value = pageSize;
}
function selectAllImportable() {
  selected.value = importable.value.map(item => item.index);
}
function clearSelection() {
  selected.value = [];
}
function toggle(index: number, checked: boolean) {
  selected.value = checked ? [...selected.value, index] : selected.value.filter(value => value !== index);
}
function date(value: string | null) {
  return value ? new Date(value).toLocaleString('zh-CN', {hour12: false}) : '—';
}
function duration(seconds: number | null) {
  if (seconds == null) return '—';
  const h = Math.floor(seconds / 3600), m = Math.floor(seconds % 3600 / 60), s = seconds % 60;
  return [h, m, s].map(value => String(value).padStart(2, '0')).join(':');
}
onMounted(loadRecords);
</script>
<template>
  <div class="page-heading"><div><h1>手动导入</h1><p>导入佳明、高驰等设备导出的 FIT / TCX / GPX 轨迹文件，轨迹、分圈与采样与同步记录同等完整。重复记录（相同开始时间、距离与时长）默认跳过。</p></div></div>
  <Alert v-if="error" type="error" show-icon :message="error" class="page-alert"/>
  <Alert v-if="result" type="success" show-icon class="page-alert"
    :message="`导入完成：成功 ${result.imported} 条，跳过重复 ${result.skippedDuplicates} 条，失败 ${result.failed} 条`"
    :description="result.failed ? result.messages.join('；') : undefined"/>
  <Tabs v-model:active-key="activeTab" class="manual-import-tabs" @change="onTabChange">
    <Tabs.TabPane key="import" tab="轨迹文件导入">
      <section class="panel fit-drop" :class="{dragging}"
        @dragover.prevent="dragging = true" @dragleave="dragging = false" @drop.prevent="onDrop">
        <StudioIcon name="file"/>
        <div class="fit-drop-text">
          <strong>拖拽轨迹文件或压缩包到这里</strong>
          <span>支持单个 / 多个 .fit、.tcx、.gpx，及含多种轨迹文件的 .zip，一次最多 100 条</span>
        </div>
        <input ref="fileInput" type="file" accept=".fit,.tcx,.gpx,.zip" multiple hidden @change="onPick"/>
        <Button type="primary" :loading="busy" @click="fileInput?.click()">选择文件</Button>
      </section>
      <section class="panel fit-url">
        <strong>远程链接导入</strong>
        <span>粘贴公开可访问的 FIT / TCX / GPX / ZIP 直链（http/https，内网地址会被拒绝）</span>
        <div class="fit-url-row">
          <Input v-model:value="url" placeholder="https://example.com/activity.gpx" allow-clear @press-enter="importUrl"/>
          <Button :loading="busy" @click="importUrl">拉取并预览</Button>
        </div>
      </section>
      <section v-if="preview" class="panel fit-preview">
        <div class="fit-preview-head">
          <strong>导入预览</strong>
          <span>共 {{preview.items.length}} 条 · 可导入 {{importable.length}} 条 · 重复 {{preview.duplicateCount}} 条 · 无效 {{preview.invalidCount}} 条 · 已选 {{selected.length}} 条</span>
          <Button :disabled="!importable.length || selected.length === importable.length" @click="selectAllImportable">全选可导入</Button>
          <Button :disabled="!selected.length" @click="clearSelection">取消全选</Button>
          <Button type="primary" :loading="busy" :disabled="!selected.length" @click="confirm">确认导入 {{selected.length}} 条</Button>
        </div>
        <Table :columns="columns" :data-source="pagedItems" row-key="index" size="small"
          :pagination="{current: previewPage, pageSize: previewPageSize, total: preview.items.length, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (total: number) => `共 ${total} 条`}"
          @change="(pagination: any) => onPreviewPage(pagination.current, pagination.pageSize)">
          <template #bodyCell="{column, record}">
            <template v-if="column.key === 'select'">
              <Checkbox :checked="selected.includes(record.index)" :disabled="!record.valid || record.duplicate"
                @change="(event: any) => toggle(record.index, event.target.checked)"/>
            </template>
            <template v-else-if="column.key === 'format'"><Tag :color="formatColor(record.format)">{{record.format}}</Tag></template>
            <template v-else-if="column.key === 'date'">{{date(record.startTime)}}</template>
            <template v-else-if="column.key === 'distance'">{{record.distanceM == null ? '—' : (record.distanceM / 1000).toFixed(2) + ' km'}}</template>
            <template v-else-if="column.key === 'duration'">{{duration(record.durationS)}}</template>
            <template v-else-if="column.key === 'status'">
              <Tag v-if="!record.valid" color="red">无效</Tag>
              <Tag v-else-if="record.duplicate" color="orange">重复跳过</Tag>
              <Tag v-else color="green">可导入</Tag>
              <span class="fit-note">{{record.error || record.duplicateReason || ''}}</span>
            </template>
          </template>
        </Table>
      </section>
      <div v-if="result?.imported" class="fit-actions">
        <Button type="primary" @click="router.push('/activities')">去运动记录查看</Button>
      </div>
    </Tabs.TabPane>
    <Tabs.TabPane key="records" tab="导入记录">
      <Alert v-if="recordsError" type="error" show-icon :message="recordsError" class="page-alert"/>
      <section class="panel fit-records">
        <Table :columns="recordColumns" :data-source="records" row-key="id" size="small"
          :loading="recordsLoading"
          :pagination="{current: recordsPage, pageSize: recordsPageSize, total: recordsTotal, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (total: number) => `共 ${total} 条`}"
          @change="(pagination: any) => onRecordsPage(pagination.current, pagination.pageSize)">
          <template #bodyCell="{column, record}">
            <template v-if="column.key === 'createdAt'">{{date(record.createdAt)}}</template>
            <template v-else-if="column.key === 'format'">
              <Tag v-for="format in String(record.format).split('/')" :key="format" :color="formatColor(format)">{{format}}</Tag>
            </template>
          </template>
          <template #emptyText>暂无导入记录，导入轨迹文件后会显示在这里</template>
        </Table>
      </section>
      <div v-if="result?.imported" class="fit-actions">
        <Button type="primary" @click="router.push('/activities')">去运动记录查看</Button>
      </div>
    </Tabs.TabPane>
  </Tabs>
</template>
<style scoped>
.manual-import-tabs{margin-top:4px}
.fit-drop{display:flex;flex-direction:row;align-items:center;justify-content:center;flex-wrap:wrap;gap:14px;padding:16px 20px;margin-bottom:12px;border:1.5px dashed var(--border);text-align:left}
.fit-drop-text{display:flex;flex-direction:column;gap:2px}
.fit-drop.dragging{border-color:var(--blue);background:var(--blue-soft)}
.fit-drop svg{width:26px;height:26px;color:var(--blue);flex-shrink:0}
.fit-drop span,.fit-url span{color:var(--muted);font-size:13px}
.fit-url{display:flex;flex-direction:column;gap:6px;padding:18px 20px;margin-bottom:12px}
.fit-url-row{display:flex;gap:10px;margin-top:6px}
.fit-url-row .ant-input-affix-wrapper{flex:1}
.fit-preview,.fit-records{padding:18px 20px}
.fit-preview-head{display:flex;align-items:center;gap:14px;margin-bottom:12px;flex-wrap:wrap}
.fit-preview-head span{color:var(--muted);font-size:13px;flex:1}
.fit-note{color:var(--muted);font-size:12px;margin-left:6px}
.fit-actions{margin-top:14px}
</style>
