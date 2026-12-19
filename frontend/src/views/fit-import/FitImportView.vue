<script setup lang="ts">
import {computed, onMounted, ref} from 'vue';
import {useRouter} from 'vue-router';
import {Button, Checkbox, Input, Table, Tabs, Tag, message} from 'ant-design-vue';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import {fitImportApi, type FitImportResult, type FitPreview, type ManualImportRecord} from '../../api/fit-import';
import {errorMessage} from '../../api/client';

const router = useRouter();
const activeTab = ref('import');
const dragging = ref(false);
const busy = ref(false);
const parsing = ref(false);
const confirming = ref(false);
const error = ref('');
toastOnError(error);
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
toastOnError(recordsError);

const columns = [
  {title: '', key: 'select', width: 44},
  {title: '文件', dataIndex: 'fileName', key: 'fileName', ellipsis: true},
  {title: '格式', key: 'format', width: 76},
  {title: '日期', key: 'date', width: 160},
  {title: '距离', key: 'distance', width: 96},
  {title: '时长', key: 'duration', width: 92},
  {title: '设备', dataIndex: 'device', key: 'device', width: 150, ellipsis: true},
  {title: '状态', key: 'status', width: 110},
  {title: '操作', key: 'actions', width: 64},
];
const recordColumns = [
  {title: '导入时间', key: 'createdAt', width: 170},
  {title: '运动时间', key: 'activityStartTime', width: 170},
  {title: '文件名', dataIndex: 'fileName', key: 'fileName'},
  {title: '格式', key: 'format', width: 190},
  {title: '成功', dataIndex: 'successCount', key: 'successCount', width: 80},
  {title: '跳过', dataIndex: 'skippedCount', key: 'skippedCount', width: 80},
  {title: '失败', dataIndex: 'failedCount', key: 'failedCount', width: 80},
  {title: '导入人', dataIndex: 'username', key: 'username', width: 110},
  {title: '操作', key: 'actions', width: 100},
];
const importable = computed(() => preview.value?.items.filter(item => item.valid && !item.duplicate) ?? []);
// Paged view only: `selected` holds indexes across all pages, so checks survive page turns.
const pagedItems = computed(() => {
  const items = preview.value?.items ?? [];
  const start = (previewPage.value - 1) * previewPageSize.value;
  return items.slice(start, start + previewPageSize.value);
});
const duplicateCount = computed(() => preview.value?.items.filter(item => item.valid && item.duplicate).length ?? 0);
const invalidCount = computed(() => preview.value?.items.filter(item => !item.valid).length ?? 0);
const allChecked = computed(() => importable.value.length > 0 && selected.value.length === importable.value.length);
const someChecked = computed(() => selected.value.length > 0 && !allChecked.value);
const formatColor = (format: string) => ({FIT: 'blue', TCX: 'purple', GPX: 'cyan'} as Record<string, string>)[format] ?? 'default';

function accept(data: FitPreview) {
  preview.value = data;
  previewPage.value = 1;
  result.value = undefined;
  selected.value = data.items.filter(item => item.valid && !item.duplicate).map(item => item.index);
}
async function sniffTrackFile(file: File): Promise<boolean> {
  // Extensionless exports (e.g. Mi Fitness GPX) are recognised by content,
  // mirroring the backend detectFormat sniffing.
  const head = new Uint8Array(await file.slice(0, 4096).arrayBuffer());
  if (head.length > 4 && head[0] === 0x50 && head[1] === 0x4b) return true; // zip PK
  if (head.length > 12 && new TextDecoder().decode(head.slice(8, 12)) === '.FIT') return true;
  const text = new TextDecoder().decode(head);
  return text.includes('<gpx') || text.includes('TrainingCenterDatabase');
}
async function upload(files: File[]) {
  const usable: File[] = [];
  for (const file of files) {
    if (/\.(fit|tcx|gpx|zip)$/i.test(file.name) || await sniffTrackFile(file)) usable.push(file);
  }
  if (!usable.length) { error.value = '请选择 .fit/.tcx/.gpx 文件或含轨迹文件的 .zip 压缩包（无扩展名文件会按内容识别）'; return; }
  busy.value = true; parsing.value = true; error.value = '';
  try { accept(await fitImportApi.preview(usable)); }
  catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; parsing.value = false; }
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
  busy.value = true; parsing.value = true; error.value = '';
  try { accept(await fitImportApi.previewUrl(url.value.trim())); }
  catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; parsing.value = false; }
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
  busy.value = true; confirming.value = true; error.value = '';
  try {
    result.value = await fitImportApi.confirm(preview.value.token, selected.value);
    const summary = `导入完成：成功 ${result.value.imported} 条，跳过重复 ${result.value.skippedDuplicates} 条，失败 ${result.value.failed} 条`;
    if (result.value.failed) message.warning(`${summary}；${result.value.messages.join('；')}`, 6);
    else message.success(summary);
    preview.value = undefined;
    selected.value = [];
    recordsPage.value = 1;
    void loadRecords(); // stay on import tab; records are viewed on demand
  } catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; confirming.value = false; }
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
function clearPreview() {
  preview.value = undefined;
  selected.value = [];
  previewPage.value = 1;
}
function removeItems(indexes: number[]) {
  if (!preview.value || !indexes.length) return;
  const drop = new Set(indexes);
  preview.value = {...preview.value, items: preview.value.items.filter(item => !drop.has(item.index))};
  selected.value = selected.value.filter(index => !drop.has(index));
  const maxPage = Math.max(1, Math.ceil(preview.value.items.length / previewPageSize.value));
  if (previewPage.value > maxPage) previewPage.value = maxPage;
  if (!preview.value.items.length) clearPreview();
}
function removeSelected() { removeItems([...selected.value]); }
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
  <div class="page-heading"><div><h1>手动导入</h1><p>FIT / TCX / GPX 轨迹文件导入，重复记录默认跳过。</p></div></div>
  <Tabs v-model:active-key="activeTab" class="manual-import-tabs" @change="onTabChange">
    <Tabs.TabPane key="import" tab="轨迹文件导入">
      <section class="panel fit-drop" :class="{dragging}"
        @dragover.prevent="dragging = true" @dragleave="dragging = false" @drop.prevent="onDrop">
        <StudioIcon name="file"/>
        <div class="fit-drop-text">
          <strong>拖拽轨迹文件或压缩包到这里</strong>
          <span>支持单个 / 多个 .fit、.tcx、.gpx，及含多种轨迹文件的 .zip，一次最多 100 条；无扩展名文件（如小米运动健康导出的 GPX）会按内容识别</span>
        </div>
        <input ref="fileInput" type="file" multiple hidden @change="onPick"/>
        <Button class="fit-pick" :loading="parsing" @click="fileInput?.click()">{{parsing ? '解析中…' : '选择文件'}}</Button>
      </section>
      <section class="panel fit-url">
        <strong>远程链接</strong>
        <Input v-model:value="url" placeholder="粘贴 FIT / TCX / GPX / ZIP 公开直链（http/https）" allow-clear @press-enter="importUrl"/>
        <Button class="fit-url-btn" :loading="parsing" @click="importUrl">{{parsing ? '拉取中…' : '拉取并预览'}}</Button>
      </section>
      <section v-if="parsing" class="panel fit-loading">
        <span class="fit-spinner"></span>
        <div><strong>正在解析轨迹文件…</strong><p>文件较多时需要一点时间，解析完成后自动显示导入预览。</p></div>
      </section>
      <section v-if="preview" class="panel fit-preview">
        <div class="fit-preview-head">
          <strong>导入预览</strong>
          <span class="fit-stats">共 <b>{{preview.items.length}}</b> 条 · 可导入 <b class="ok">{{importable.length}}</b> · 重复 <b class="dup">{{duplicateCount}}</b> · 无效 <b class="bad">{{invalidCount}}</b> · 已选 <b>{{selected.length}}</b></span>
          <Button size="small" :disabled="!selected.length" @click="removeSelected">删除选中</Button>
          <Button size="small" @click="clearPreview">清空预览</Button>
          <Button size="large" class="fit-confirm" :loading="confirming" :disabled="!selected.length" @click="confirm">{{confirming ? '导入中…' : `确认导入 ${selected.length} 条`}}</Button>
        </div>
        <Table :columns="columns" :data-source="pagedItems" row-key="index" size="small"
          :pagination="preview.items.length > previewPageSize ? {current: previewPage, pageSize: previewPageSize, total: preview.items.length, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (total: number) => `共 ${total} 条`} : false" :scroll="{y: 520}"
          @change="(pagination: any) => onPreviewPage(pagination.current, pagination.pageSize)">
          <template #headerCell="{column}">
            <Checkbox v-if="column.key === 'select'" :checked="allChecked" :indeterminate="someChecked"
              :disabled="!importable.length" title="全选可导入"
              @change="(event: any) => event.target.checked ? selectAllImportable() : clearSelection()"/>
            <template v-else>{{column.title}}</template>
          </template>
          <template #bodyCell="{column, record}">
            <template v-if="column.key === 'fileName'"><span class="fit-file" :title="record.fileName">{{record.fileName}}</span></template>
            <template v-else-if="column.key === 'select'">
              <Checkbox :checked="selected.includes(record.index)" :disabled="!record.valid || record.duplicate"
                @change="(event: any) => toggle(record.index, event.target.checked)"/>
            </template>
            <template v-else-if="column.key === 'format'"><Tag :color="formatColor(record.format || record.fileName.split('.').pop()?.toUpperCase())">{{record.format || record.fileName.split('.').pop()?.toUpperCase()}}</Tag></template>
            <template v-else-if="column.key === 'date'">{{date(record.startTime)}}</template>
            <template v-else-if="column.key === 'distance'">{{record.distanceM == null ? '—' : (record.distanceM / 1000).toFixed(2) + ' km'}}</template>
            <template v-else-if="column.key === 'duration'">{{duration(record.durationS)}}</template>
            <template v-else-if="column.key === 'status'">
              <Tag v-if="!record.valid" color="red">无效</Tag>
              <Tag v-else-if="record.duplicate" color="orange">重复跳过</Tag>
              <Tag v-else color="green">可导入</Tag>
              <span v-if="record.error || record.duplicateReason" class="fit-note" :title="record.error || record.duplicateReason">{{record.error || record.duplicateReason}}</span>
            </template>
            <template v-else-if="column.key === 'actions'">
              <Button type="link" size="small" danger @click="removeItems([record.index])">删除</Button>
            </template>
          </template>
        </Table>
      </section>
      <div v-if="result?.imported" class="fit-actions">
        <Button class="fit-pick" @click="router.push('/activities')">去运动记录查看</Button>
      </div>
    </Tabs.TabPane>
    <Tabs.TabPane key="records" tab="导入记录">
      <section class="panel fit-records">
        <Table :columns="recordColumns" :data-source="records" row-key="id" size="small"
          :loading="recordsLoading"
          :pagination="{current: recordsPage, pageSize: recordsPageSize, total: recordsTotal, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (total: number) => `共 ${total} 条`}"
          @change="(pagination: any) => onRecordsPage(pagination.current, pagination.pageSize)">
          <template #bodyCell="{column, record}">
            <template v-if="column.key === 'createdAt'">{{date(record.createdAt)}}</template>
            <template v-else-if="column.key === 'activityStartTime'">{{date(record.activityStartTime)}}</template>
            <template v-else-if="column.key === 'fileName'">
              <a v-if="record.activityId" class="fit-record-link" @click="router.push(`/activities/${record.activityId}`)">{{record.fileName}}</a>
              <span v-else>{{record.fileName}}</span>
            </template>
            <template v-else-if="column.key === 'actions'">
              <Button v-if="record.activityId" type="link" size="small" @click="router.push(`/activities/${record.activityId}`)">查看详情</Button>
              <span v-else class="fit-note">—</span>
            </template>
            <template v-else-if="column.key === 'format'">
              <Tag v-for="format in String(record.format).split('/')" :key="format" :color="formatColor(format)">{{format}}</Tag>
            </template>
          </template>
          <template #emptyText>暂无导入记录，导入轨迹文件后会显示在这里</template>
        </Table>
      </section>
      <div v-if="result?.imported" class="fit-actions">
        <Button class="fit-pick" @click="router.push('/activities')">去运动记录查看</Button>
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
.fit-url{display:flex;align-items:center;gap:12px;padding:12px 20px;margin-bottom:12px}
.fit-url strong{white-space:nowrap}
.fit-url .ant-input-affix-wrapper{flex:1}
.fit-preview,.fit-records{padding:16px 20px}
.fit-stats b{font-size:15px;color:var(--text)}
.fit-stats b.ok{color:#16a34a}.fit-stats b.dup{color:#d97706}.fit-stats b.bad{color:#dc2626}
.fit-pick,.fit-confirm,.fit-url-btn{border:1px solid var(--blue);background:var(--blue);color:#fff;font-weight:600;border-radius:8px;box-shadow:0 2px 8px color-mix(in srgb,var(--blue) 25%,transparent)}
.fit-pick:hover,.fit-confirm:hover,.fit-url-btn:hover{background:color-mix(in srgb,var(--blue) 88%,#000);border-color:color-mix(in srgb,var(--blue) 88%,#000);color:#fff}
.fit-pick:disabled,.fit-confirm:disabled,.fit-url-btn:disabled{background:var(--soft);border-color:var(--border);color:var(--muted);box-shadow:none}
.fit-confirm{padding-inline:22px}
.fit-loading{display:flex;align-items:center;gap:16px;padding:22px 20px;margin-bottom:12px}
.fit-loading p{color:var(--muted);font-size:13px;margin-top:2px}
.fit-spinner{width:26px;height:26px;flex-shrink:0;border-radius:50%;border:3px solid var(--blue-soft);border-top-color:var(--blue);animation:fit-spin .8s linear infinite}
@keyframes fit-spin{to{transform:rotate(360deg)}}
.fit-record-link{color:var(--blue);cursor:pointer}
.fit-record-link:hover{text-decoration:underline}
.fit-file{display:block;max-width:340px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.fit-preview :deep(.ant-table-cell){white-space:nowrap}
.fit-note{display:inline-block;max-width:0;overflow:hidden;vertical-align:middle}
.fit-preview-head{display:flex;align-items:center;gap:14px;margin-bottom:12px;flex-wrap:wrap}
.fit-preview-head span{color:var(--muted);font-size:13px;flex:1}
.fit-note{color:var(--muted);font-size:12px;margin-left:6px}
.fit-actions{margin-top:14px}
</style>
