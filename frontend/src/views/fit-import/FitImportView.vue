<script setup lang="ts">
import {computed, ref} from 'vue';
import {useRouter} from 'vue-router';
import {Alert, Button, Checkbox, Input, Table, Tag} from 'ant-design-vue';
import StudioIcon from '../../components/StudioIcon.vue';
import {fitImportApi, type FitImportResult, type FitPreview} from '../../api/fit-import';
import {errorMessage} from '../../api/client';

const router = useRouter();
const dragging = ref(false);
const busy = ref(false);
const error = ref('');
const url = ref('');
const preview = ref<FitPreview>();
const selected = ref<number[]>([]);
const result = ref<FitImportResult>();
const fileInput = ref<HTMLInputElement>();

const columns = [
  {title: '选择', key: 'select', width: 64},
  {title: '文件', dataIndex: 'fileName', key: 'fileName'},
  {title: '日期', key: 'date', width: 170},
  {title: '距离', key: 'distance', width: 100},
  {title: '时长', key: 'duration', width: 100},
  {title: '设备', dataIndex: 'device', key: 'device', width: 130},
  {title: '状态', key: 'status', width: 220},
];
const importable = computed(() => preview.value?.items.filter(item => item.valid && !item.duplicate) ?? []);

function accept(data: FitPreview) {
  preview.value = data;
  result.value = undefined;
  selected.value = data.items.filter(item => item.valid && !item.duplicate).map(item => item.index);
}
async function upload(files: File[]) {
  const usable = files.filter(file => /\.(fit|zip)$/i.test(file.name));
  if (!usable.length) { error.value = '请选择 .fit 文件或含 .fit 的 .zip 压缩包'; return; }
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
  if (!url.value.trim()) { error.value = '请输入 FIT 文件链接'; return; }
  busy.value = true; error.value = '';
  try { accept(await fitImportApi.previewUrl(url.value.trim())); }
  catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; }
}
async function confirm() {
  if (!preview.value || !selected.value.length) return;
  busy.value = true; error.value = '';
  try {
    result.value = await fitImportApi.confirm(preview.value.token, selected.value);
    preview.value = undefined;
    selected.value = [];
  } catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = false; }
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
</script>
<template>
  <div class="page-heading"><div><h1>FIT 导入</h1><p>导入佳明、高驰等设备导出的 FIT 文件，轨迹、分圈与采样与同步记录同等完整。重复记录（相同开始时间、距离与时长）默认跳过。</p></div></div>
  <Alert v-if="error" type="error" show-icon :message="error" class="page-alert"/>
  <Alert v-if="result" type="success" show-icon class="page-alert"
    :message="`导入完成：成功 ${result.imported} 条，跳过重复 ${result.skippedDuplicates} 条，失败 ${result.failed} 条`"
    :description="result.failed ? result.messages.join('；') : undefined"/>
  <section class="panel fit-drop" :class="{dragging}"
    @dragover.prevent="dragging = true" @dragleave="dragging = false" @drop.prevent="onDrop">
    <StudioIcon name="file"/>
    <strong>拖拽 FIT 文件或压缩包到这里</strong>
    <span>支持单个 / 多个 .fit、含多个 .fit 的 .zip，一次最多 100 条</span>
    <input ref="fileInput" type="file" accept=".fit,.zip" multiple hidden @change="onPick"/>
    <Button type="primary" :loading="busy" @click="fileInput?.click()">选择文件</Button>
  </section>
  <section class="panel fit-url">
    <strong>远程链接导入</strong>
    <span>粘贴公开可访问的 FIT / ZIP 直链（http/https，内网地址会被拒绝）</span>
    <div class="fit-url-row">
      <Input v-model:value="url" placeholder="https://example.com/activity.fit" allow-clear @press-enter="importUrl"/>
      <Button :loading="busy" @click="importUrl">拉取并预览</Button>
    </div>
  </section>
  <section v-if="preview" class="panel fit-preview">
    <div class="fit-preview-head">
      <strong>导入预览</strong>
      <span>共 {{preview.items.length}} 条 · 可导入 {{importable.length}} 条 · 重复 {{preview.duplicateCount}} 条 · 无效 {{preview.invalidCount}} 条</span>
      <Button type="primary" :loading="busy" :disabled="!selected.length" @click="confirm">确认导入 {{selected.length}} 条</Button>
    </div>
    <Table :columns="columns" :data-source="preview.items" row-key="index" :pagination="false" size="small">
      <template #bodyCell="{column, record}">
        <template v-if="column.key === 'select'">
          <Checkbox :checked="selected.includes(record.index)" :disabled="!record.valid || record.duplicate"
            @change="(event: any) => toggle(record.index, event.target.checked)"/>
        </template>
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
</template>
<style scoped>
.fit-drop{display:flex;flex-direction:column;align-items:center;gap:8px;padding:36px 20px;margin-bottom:12px;border:1.5px dashed var(--border);text-align:center}
.fit-drop.dragging{border-color:var(--blue);background:var(--blue-soft)}
.fit-drop svg{width:34px;height:34px;color:var(--blue)}
.fit-drop span,.fit-url span{color:var(--muted);font-size:13px}
.fit-url{display:flex;flex-direction:column;gap:6px;padding:18px 20px;margin-bottom:12px}
.fit-url-row{display:flex;gap:10px;margin-top:6px}
.fit-url-row .ant-input-affix-wrapper{flex:1}
.fit-preview{padding:18px 20px}
.fit-preview-head{display:flex;align-items:center;gap:14px;margin-bottom:12px;flex-wrap:wrap}
.fit-preview-head span{color:var(--muted);font-size:13px;flex:1}
.fit-note{color:var(--muted);font-size:12px;margin-left:6px}
.fit-actions{margin-top:14px}
</style>
