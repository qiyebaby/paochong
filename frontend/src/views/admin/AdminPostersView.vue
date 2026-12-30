<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { Alert, Button, Empty, Input, InputNumber, Modal, Pagination, Select, Slider, Spin, Switch, Table, Tag, message } from 'ant-design-vue';
import { posterApi, parseConfig, renderPoster, mockPosterData, newElement, buildPosterExport, parsePosterImport,
  POSTER_CATEGORIES, POSTER_FIELDS, POSTER_FONT_PRESETS, POSTER_ROUTE_STYLES, fieldLabel,
  type PosterConfig, type PosterElement, type PosterImportResult, type PosterTemplate } from '../../api/poster';
import { errorMessage } from '../../api/client';
import { imageGenApi, waitImageJob } from '../../api/imagegen';
import StudioIcon from '../../components/StudioIcon.vue';
import type { StudioIconName } from '../../types/icon';

const loading = ref(false); const list = ref<PosterTemplate[]>([]);
const keyword = ref(''); const categoryFilter = ref<string>(); const statusFilter = ref<string>();
const editing = ref(false); const saving = ref(false);
const form = reactive({ id: 0, code: '', name: '', category: '专业运动', description: '', sortOrder: 0, enabled: true });
const config = ref<PosterConfig>({ width: 1080, height: 1440, background: { type: 'gradient', from: '#123524', to: '#2e7d46', angle: 150, overlay: 0.2 }, elements: [] });
const selectedId = ref<string>(); const canvasRef = ref<HTMLCanvasElement>();
const canvasArea = ref<HTMLElement>(); const scale = ref(0.4); const fitMode = ref(true);
const mock = mockPosterData();
const thumbRefs = new Map<number, HTMLCanvasElement>();
const leftOpen = ref(true); const rightOpen = ref(true);
const groups = reactive({ material: true, data: true, text: true, layers: true, template: false });
const previewModal = ref(false); const previewCanvas = ref<HTMLCanvasElement>();
const savedSnapshot = ref('');
const dirty = computed(() => savedSnapshot.value !== '' && savedSnapshot.value !== JSON.stringify({ form, config: config.value }));
function markSaved() { savedSnapshot.value = JSON.stringify({ form, config: config.value }); }

const selected = computed(() => config.value.elements.find(e => e.elementId === selectedId.value));
const layers = computed(() => [...config.value.elements].sort((a, b) => (b.zIndex ?? 0) - (a.zIndex ?? 0)));
const columns = [
  { title: '预览', key: 'preview', width: 84 }, { title: '模板名称', key: 'name', width: 220 },
  { title: '分类', key: 'category', width: 160 },
  { title: '尺寸', key: 'size', width: 150 }, { title: '排序', dataIndex: 'sortOrder', width: 100 },
  { title: '状态', key: 'enabled', width: 140 }, { title: '更新时间', key: 'updatedAt', width: 200 },
  { title: '操作', key: 'actions', width: 400 },
];
const CATEGORY_COLORS: Record<string, string> = {
  '专业运动': 'green', '自然摄影': 'cyan', '极简风格': 'default', '科技运动': 'blue',
  '复古纪念': 'orange', '卡通趣味': 'magenta', '动漫风格': 'purple', '山野探索': 'lime', '通用': 'geekblue',
};
const page = ref(1); const pageSize = ref(9);
const selectedKeys = ref<number[]>([]);
const rowSelection = computed(() => ({ selectedRowKeys: selectedKeys.value, onChange: (keys: (string|number)[]) => { selectedKeys.value = keys.map(Number); } }));
const pagedList = computed(() => list.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value));
async function drawThumbs() {
  await nextTick();
  for (const t of pagedList.value) { const c = thumbRefs.get(t.id); if (c) await renderPoster(c, parseConfig(t), mock, null); }
}
watch([page, pageSize], () => void drawThumbs());
const FIELD_ICONS: Record<string, StudioIconName> = {
  distance: 'run', duration: 'clock', avgPace: 'gauge', bestPace: 'zap', avgHeartRate: 'heart',
  maxHeartRate: 'heart', avgCadence: 'footprints', avgStride: 'footprints', calories: 'flame',
  elevationGain: 'mountain', elevationLoss: 'mountain', avgPower: 'zap', movingPace: 'gauge',
  location: 'route', sportDate: 'calendar', nickname: 'user', activityName: 'pen',
};
function elementName(el: PosterElement) {
  if (el.elementType === 'DATA') return fieldLabel(el.fieldCode);
  if (el.elementType === 'ROUTE') return 'GPS 轨迹';
  if (el.elementType === 'LINE') return '分隔线';
  return (el.text || '普通文本').slice(0, 14);
}
function elementIcon(el: PosterElement): StudioIconName {
  if (el.elementType === 'DATA') return FIELD_ICONS[el.fieldCode ?? ''] ?? 'chart';
  if (el.elementType === 'ROUTE') return 'route';
  if (el.elementType === 'LINE') return 'minus';
  return 'type';
}

async function load() {
  loading.value = true;
  try {
    const params: Record<string, string> = {};
    if (keyword.value) params.keyword = keyword.value;
    if (categoryFilter.value) params.category = categoryFilter.value;
    if (statusFilter.value) params.enabled = statusFilter.value;
    list.value = await posterApi.adminList(params);
    page.value = 1; selectedKeys.value = [];
    await drawThumbs();
  } catch (e) { message.error(errorMessage(e)); }
  finally { loading.value = false; }
}
onMounted(load);

async function draw() { if (canvasRef.value) await renderPoster(canvasRef.value, config.value, mock, null); }
watch(config, () => void draw(), { deep: true });
function fitScale() {
  const w = (canvasArea.value?.clientWidth ?? 640) - 72;
  const h = (canvasArea.value?.clientHeight ?? 720) - 96;
  scale.value = Math.max(0.12, Math.min(w / config.value.width, h / config.value.height, 1));
  fitMode.value = true;
}
function zoomBy(factor: number) {
  scale.value = Math.max(0.1, Math.min(1.5, Math.round(scale.value * factor * 1000) / 1000));
  fitMode.value = false;
}
function onWindowResize() { if (editing.value && fitMode.value) fitScale(); }
onMounted(() => window.addEventListener('resize', onWindowResize));
onBeforeUnmount(() => window.removeEventListener('resize', onWindowResize));
watch([leftOpen, rightOpen], () => { if (fitMode.value) void nextTick(fitScale); });

function openEditor() {
  editing.value = true; markSaved();
  void nextTick(() => { fitScale(); void draw(); });
}
function startCreate() {
  Object.assign(form, { id: 0, code: 'poster-' + Date.now().toString(36), name: '新海报模板', category: '专业运动', description: '', sortOrder: list.value.length + 1, enabled: true });
  config.value = { width: 1080, height: 1440, background: { type: 'gradient', from: '#123524', to: '#2e7d46', angle: 150, overlay: 0.2 },
    elements: [newElement('DATA', 'distance'), newElement('ROUTE'), newElement('TEXT')] };
  config.value.elements[0].y = 260; config.value.elements[0].fontSize = 150;
  config.value.elements[1].y = 560; config.value.elements[2].y = 1320; config.value.elements[2].textAlign = 'center'; config.value.elements[2].width = 920;
  selectedId.value = config.value.elements[0].elementId;
  openEditor();
}
function startEdit(t: PosterTemplate) {
  Object.assign(form, { id: t.id, code: t.code, name: t.name, category: t.category || '专业运动', description: t.description || '', sortOrder: t.sortOrder, enabled: t.enabled });
  config.value = parseConfig(t);
  if (t.backgroundUrl && config.value.background.type !== 'image') config.value.background = { type: 'image', url: t.backgroundUrl, overlay: config.value.background.overlay ?? 0.25 };
  selectedId.value = config.value.elements[0]?.elementId;
  openEditor();
}
function backToList() {
  const go = async () => { editing.value = false; await load(); };
  if (dirty.value) Modal.confirm({ title: '有未保存的修改', content: '返回列表将放弃当前未保存的修改，确定返回？', okText: '放弃修改', okType: 'danger', onOk: go });
  else void go();
}
async function save() {
  saving.value = true;
  try {
    const body = { code: form.code, name: form.name, category: form.category, description: form.description,
      width: config.value.width, height: config.value.height,
      backgroundUrl: config.value.background.type === 'image' && config.value.background.url && !config.value.background.url.startsWith('preset:') ? config.value.background.url : null,
      coverUrl: null, configJson: JSON.stringify(config.value), sortOrder: form.sortOrder, enabled: form.enabled };
    if (form.id) await posterApi.update(form.id, body); else form.id = await posterApi.create(body);
    markSaved();
    message.success('海报模板已保存');
  } catch (e) { message.error(errorMessage(e)); }
  finally { saving.value = false; }
}
async function openPreview() {
  previewModal.value = true;
  await nextTick();
  if (previewCanvas.value) await renderPoster(previewCanvas.value, config.value, mock, null);
}
async function copy(t: PosterTemplate) { try { await posterApi.copy(t.id); message.success('已复制'); await load(); } catch (e) { message.error(errorMessage(e)); } }
function remove(t: PosterTemplate) {
  Modal.confirm({ title: '删除海报模板', content: `确定删除「${t.name}」？背景文件会保留，不影响其他模板。`, okText: '删除', okType: 'danger',
    onOk: async () => { await posterApi.remove(t.id); message.success('已删除'); await load(); } });
}
function removeSelected() {
  if (!selectedKeys.value.length) return;
  Modal.confirm({ title: '批量删除海报模板', content: `确定删除选中的 ${selectedKeys.value.length} 个模板？背景文件会保留，不影响其他模板。`, okText: '删除', okType: 'danger',
    onOk: async () => {
      let ok = 0; const failed: string[] = [];
      for (const id of selectedKeys.value) {
        try { await posterApi.remove(id); ok++; } catch (e) { failed.push(errorMessage(e)); }
      }
      selectedKeys.value = [];
      if (ok) message.success(`已删除 ${ok} 个模板`);
      if (failed.length) message.error(`${failed.length} 个删除失败：${failed[0]}`);
      await load();
    } });
}
async function toggle(t: PosterTemplate, enabled: boolean) {
  try { await posterApi.setEnabled(t.id, enabled); t.enabled = enabled; } catch (e) { message.error(errorMessage(e)); }
}
async function uploadBg(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  const reader = new FileReader();
  reader.onload = async () => {
    try {
      const { url } = await posterApi.uploadImage(String(reader.result));
      config.value.background = { type: 'image', url, overlay: config.value.background.overlay ?? 0.25 };
      message.success('背景图已上传');
    } catch (e) { message.error(errorMessage(e)); }
  };
  reader.readAsDataURL(file);
}
const aiBgPrompt = ref(''); const aiBgBusy = ref(false); const aiBgElapsed = ref(0);
const AI_BG_STYLES = [
  { name: '男跑者城市日出', prompt: '专业运动海报背景：男跑者在城市江边跑道迎着日出奔跑，城市天际线与大桥，电影感逆光，左上与下三分之一留暗色空位' },
  { name: '女跑者背影', prompt: '专业运动海报背景：女跑者背影在林荫公园跑道奔向日出城市天际线，暖金色光线，下三分之一暗色路面留空' },
  { name: '卡通跑虫', prompt: '卡通海报背景：可爱绿色毛毛虫吉祥物与女跑者在湖边跑道奔跑，蓝天白云城市远景，下三分之一深绿暗色留空' },
  { name: '山野自然', prompt: '自然摄影海报背景：山野森林日出云海，跑者在山径上，下方暗色留空' },
  { name: '科技荧光', prompt: '科技运动海报背景：深蓝夜色城市，荧光绿轨迹光线与 HUD 元素，下方暗色留空' },
];
async function generateAiBg() {
  const base = aiBgPrompt.value.trim();
  if (!base) { message.warning('先输入背景描述或点一个风格'); return; }
  aiBgBusy.value = true; aiBgElapsed.value = 0;
  try {
    const prompt = base + '。竖版 3:4 海报背景图，不要任何文字、字母、数字、标志、水印，主体在上半部分，下三分之一较暗留空放数据。';
    const job = await imageGenApi.submitSingle(prompt);
    const done = await waitImageJob(job.id, seconds => { aiBgElapsed.value = seconds; });
    if (done.status !== 'SUCCEEDED' || !done.imageUrls?.length) throw new Error(done.message || 'AI 生图失败');
    config.value.background = { type: 'image', url: done.imageUrls[0], overlay: config.value.background.overlay ?? 0.15 };
    message.success('AI 背景已生成，记得保存模板');
  } catch (e) { message.error(errorMessage(e)); }
  finally { aiBgBusy.value = false; }
}
function applyFontPreset(preset: (typeof POSTER_FONT_PRESETS)[number]) {
  if (!selected.value) { message.warning('先选中一个文字或数据元素'); return; }
  Object.assign(selected.value, preset.apply);
  message.success('已套用「' + preset.name + '」');
}
/** 选中轨迹渐变风格：同步旧版较快/较慢两端色，保证旧 JSON 读取端颜色一致。 */
function applyRouteStyle(style: (typeof POSTER_ROUTE_STYLES)[number]) {
  if (!selected.value) return;
  selected.value.routeStyle = style.code;
  selected.value.routeFastColor = style.stops[0];
  selected.value.routeSlowColor = style.stops[style.stops.length - 1];
}
function addField(code: string) { const el = newElement('DATA', code); config.value.elements.push(el); selectedId.value = el.elementId; }
function addElement(type: PosterElement['elementType']) { const el = newElement(type); config.value.elements.push(el); selectedId.value = el.elementId; }
function addTextPreset(kind: 'text' | 'title' | 'subtitle') {
  const el = newElement('TEXT');
  if (kind === 'title') { el.text = '每一步都算数'; el.fontSize = 72; el.y = 180; el.width = 920; el.textAlign = 'center'; }
  else if (kind === 'subtitle') { el.text = '小小跑虫，坚持向前。'; el.fontSize = 34; el.fontWeight = 'normal'; el.y = 1280; el.width = 920; el.textAlign = 'center'; }
  else { el.text = '自定义文案'; el.fontSize = 40; }
  config.value.elements.push(el); selectedId.value = el.elementId;
}
function removeElement() {
  if (!selected.value || selected.value.locked) return;
  config.value.elements = config.value.elements.filter(e => e.elementId !== selectedId.value);
  selectedId.value = config.value.elements[0]?.elementId;
}
function duplicateElement() {
  if (!selected.value) return;
  const copy = JSON.parse(JSON.stringify(selected.value)) as PosterElement;
  copy.elementId = copy.elementType.toLowerCase() + '_' + Date.now().toString(36);
  copy.x += 30; copy.y += 30; copy.locked = false;
  config.value.elements.push(copy); selectedId.value = copy.elementId;
}
function moveLayerEl(el: PosterElement, delta: number) {
  const asc = [...config.value.elements].sort((a, b) => (a.zIndex ?? 0) - (b.zIndex ?? 0));
  const i = asc.indexOf(el); const j = i + delta;
  if (j < 0 || j >= asc.length) return;
  const other = asc[j];
  if ((el.zIndex ?? 0) === (other.zIndex ?? 0)) el.zIndex = (el.zIndex ?? 0) + delta;
  else { const z = el.zIndex; el.zIndex = other.zIndex; other.zIndex = z; }
}
function onKeydown(e: KeyboardEvent) {
  if (!editing.value || (e.key !== 'Delete' && e.key !== 'Backspace')) return;
  const t = e.target as HTMLElement;
  if (t.closest('input,textarea,select,[contenteditable]')) return;
  removeElement();
}
onMounted(() => window.addEventListener('keydown', onKeydown));
onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown));

// 拖动定位 / 控制点缩放：预览坐标按 scale 换算回海报原始像素
const dispH = (el: PosterElement) => Math.max(el.height,
  (el.elementType === 'DATA' || el.elementType === 'TEXT')
    ? el.fontSize + (el.showLabel && el.label ? (el.labelSize ?? 26) + 10 : 0) + 16 : el.height);
function trackPointer(move: (e: PointerEvent) => void) {
  const up = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
  window.addEventListener('pointermove', move); window.addEventListener('pointerup', up);
}
function onDragStart(event: PointerEvent, el: PosterElement) {
  selectedId.value = el.elementId;
  if (el.locked) return;
  const sx = event.clientX, sy = event.clientY, ox = el.x, oy = el.y;
  trackPointer(e => {
    el.x = Math.round(ox + (e.clientX - sx) / scale.value);
    el.y = Math.round(oy + (e.clientY - sy) / scale.value);
  });
}
function onResizeStart(event: PointerEvent, el: PosterElement, dir: string) {
  selectedId.value = el.elementId;
  if (el.locked) return;
  const sx = event.clientX, sy = event.clientY;
  const o = { x: el.x, y: el.y, w: el.width, h: dispH(el) };
  trackPointer(e => {
    const dx = (e.clientX - sx) / scale.value, dy = (e.clientY - sy) / scale.value;
    if (dir.includes('e')) el.width = Math.max(40, Math.round(o.w + dx));
    if (dir.includes('s')) el.height = Math.max(20, Math.round(o.h + dy));
    if (dir.includes('w')) { const w = Math.max(40, Math.round(o.w - dx)); el.x = o.x + (o.w - w); el.width = w; }
    if (dir.includes('n')) { const h = Math.max(20, Math.round(o.h - dy)); el.y = o.y + (o.h - h); el.height = h; }
  });
}


// ---- JSON 导出 / 查看 / 导入 / 直接编辑 ----
const jsonModal = ref(false); const jsonTitle = ref(''); const jsonText = ref(''); const jsonCode = ref('poster');
const jsonEditable = ref(false); const jsonError = ref(''); const jsonWarnings = ref<string[]>([]);
const jsonResult = ref<PosterImportResult | null>(null); const jsonCanvas = ref<HTMLCanvasElement>();
let jsonTimer: ReturnType<typeof setTimeout> | undefined;
const importModal = ref(false); const importText = ref(''); const importError = ref('');
const importResult = ref<PosterImportResult | null>(null); const importCanvas = ref<HTMLCanvasElement>();
const importTarget = ref<'list' | 'editor'>('list'); const importing = ref(false);

function downloadJson(code: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
  const a = document.createElement('a'); a.href = url; a.download = `海报模板_${code}.json`; a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
function exportOf(meta: { code: string; name: string; category?: string; description?: string; sortOrder?: number; enabled?: boolean }, cfg: PosterConfig) {
  return JSON.stringify(buildPosterExport(meta, cfg), null, 2);
}
function showJson(title: string, code: string, text: string, editable = false) {
  jsonTitle.value = title; jsonCode.value = code; jsonText.value = text;
  jsonEditable.value = editable; jsonError.value = ''; jsonWarnings.value = []; jsonResult.value = null;
  jsonModal.value = true;
  if (editable) void nextTick(() => void previewJsonEdit());
}
async function previewJsonEdit() {
  try {
    jsonResult.value = parsePosterImport(jsonText.value);
    jsonError.value = ''; jsonWarnings.value = jsonResult.value.warnings;
    await nextTick();
    if (jsonCanvas.value) await renderPoster(jsonCanvas.value, jsonResult.value.config, mock, null);
  } catch (e) {
    jsonResult.value = null; jsonWarnings.value = [];
    jsonError.value = e instanceof Error ? e.message : 'JSON 解析失败';
  }
}
watch(jsonText, () => {
  if (!jsonModal.value || !jsonEditable.value) return;
  clearTimeout(jsonTimer); jsonTimer = setTimeout(() => void previewJsonEdit(), 400);
});
async function applyJsonEdit(saveAfter = false) {
  await previewJsonEdit();
  const r = jsonResult.value; if (!r) return;
  config.value = r.config;
  Object.assign(form, { code: r.code, name: r.name, category: r.category, description: r.description, sortOrder: r.sortOrder, enabled: r.enabled });
  selectedId.value = config.value.elements[0]?.elementId;
  jsonModal.value = false;
  await nextTick(); fitScale(); await draw();
  if (saveAfter) await save(); else message.success('JSON 已应用到编辑器，检查后点保存模板');
}
function viewTemplateJson(t: PosterTemplate) { showJson(`模板 JSON · ${t.name}`, t.code, exportOf(t, parseConfig(t))); }
function exportTemplateJson(t: PosterTemplate) { downloadJson(t.code, exportOf(t, parseConfig(t))); message.success('JSON 已导出，可发给 AI 分析修改'); }
function viewEditorJson() { showJson('编辑模板 JSON（改完实时预览）', form.code, exportOf(form, config.value), true); }
function exportEditorJson() { downloadJson(form.code, exportOf(form, config.value)); message.success('JSON 已导出'); }
async function copyJson() {
  try { await navigator.clipboard.writeText(jsonText.value); message.success('JSON 已复制'); }
  catch { message.warning('复制失败，请手动全选复制'); }
}
function openImport(target: 'list' | 'editor') {
  importTarget.value = target; importText.value = ''; importError.value = ''; importResult.value = null; importModal.value = true;
}
async function previewImport() {
  importError.value = ''; importResult.value = null;
  try {
    importResult.value = parsePosterImport(importText.value);
    await nextTick();
    if (importCanvas.value) await renderPoster(importCanvas.value, importResult.value.config, mock, null);
  } catch (e) { importError.value = e instanceof Error ? e.message : '解析失败'; }
}
function importFile(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  const reader = new FileReader();
  reader.onload = () => { importText.value = String(reader.result); void previewImport(); };
  reader.readAsText(file);
}
async function confirmImport() {
  const r = importResult.value; if (!r) return;
  if (importTarget.value === 'editor') {
    config.value = r.config;
    Object.assign(form, { code: r.code, name: r.name, category: r.category, description: r.description, sortOrder: r.sortOrder, enabled: r.enabled });
    selectedId.value = config.value.elements[0]?.elementId;
    importModal.value = false; await nextTick(); fitScale(); await draw();
    message.success('已导入到编辑器，检查后点保存模板');
    return;
  }
  importing.value = true;
  try {
    await posterApi.create({ code: r.code, name: r.name, category: r.category, description: r.description,
      width: r.config.width, height: r.config.height,
      backgroundUrl: r.config.background.type === 'image' ? r.config.background.url : null,
      coverUrl: null, configJson: JSON.stringify(r.config), sortOrder: r.sortOrder, enabled: r.enabled });
    importModal.value = false; message.success('模板已导入'); await load();
  } catch (e) { importError.value = errorMessage(e) + '（编码重复时改一下下方编码再导入）'; }
  finally { importing.value = false; }
}

const boxStyle = (el: PosterElement) => ({
  left: el.x * scale.value + 'px', top: el.y * scale.value + 'px',
  width: el.width * scale.value + 'px', height: dispH(el) * scale.value + 'px',
});
</script>
<template>
  <div class="poster-admin" :class="{ list: !editing }">
    <template v-if="!editing">
      <div class="toolbar">
        <Input v-model:value="keyword" placeholder="按名称/编号搜索" style="width:220px" allow-clear @press-enter="load" />
        <Select v-model:value="categoryFilter" placeholder="全部分类" allow-clear style="width:150px" :options="POSTER_CATEGORIES.map(c => ({ value: c, label: c }))" @change="load" />
        <Select v-model:value="statusFilter" placeholder="全部状态" allow-clear style="width:130px"
          :options="[{ value: 'true', label: '已启用' }, { value: 'false', label: '已停用' }]" @change="load" />
        <Button @click="load">查询</Button>
        <span style="flex:1"></span>
        <Button danger :disabled="!selectedKeys.length" @click="removeSelected">批量删除{{ selectedKeys.length ? `（${selectedKeys.length}）` : '' }}</Button>
        <Button @click="openImport('list')">导入 JSON</Button>
        <Button type="primary" @click="startCreate">新增模板</Button>
      </div>
      <Spin :spinning="loading">
        <Table class="poster-table" :data-source="pagedList" :columns="columns" row-key="id" :pagination="false" size="small" :row-selection="rowSelection">
          <template #bodyCell="{ column, record }">
            <template v-if="column.key === 'preview'">
              <canvas :ref="(el: any) => { if (el) thumbRefs.set(record.id, el); }" width="1080" height="1440" class="thumb"></canvas>
            </template>
            <template v-else-if="column.key === 'name'">
              <div class="tpl-name">{{ record.name }}</div><div class="tpl-code">{{ record.code }}</div>
            </template>
            <template v-else-if="column.key === 'category'"><Tag :color="CATEGORY_COLORS[record.category] || 'default'">{{ record.category || '通用' }}</Tag></template>
            <template v-else-if="column.key === 'size'"><Tag>{{ record.width }}×{{ record.height }}</Tag></template>
            <template v-else-if="column.key === 'updatedAt'"><span class="tpl-time">{{ String(record.updatedAt || '').replace('T', ' ').slice(0, 16) }}</span></template>
            <template v-else-if="column.key === 'enabled'">
              <Switch :checked="record.enabled" checked-children="启用" un-checked-children="停用" @change="(v: any) => toggle(record as PosterTemplate, !!v)" />
            </template>
            <template v-else-if="column.key === 'actions'"><span class="tpl-actions">
              <Button size="small" type="link" @click="startEdit(record as PosterTemplate)">编辑</Button>
              <Button size="small" type="link" @click="startEdit(record as PosterTemplate)">预览</Button>
              <Button size="small" type="link" @click="copy(record as PosterTemplate)">复制</Button>
              <Button size="small" type="link" @click="viewTemplateJson(record as PosterTemplate)">JSON</Button>
              <Button size="small" type="link" @click="exportTemplateJson(record as PosterTemplate)">导出</Button>
              <Button size="small" type="link" danger @click="remove(record as PosterTemplate)">删除</Button></span>
            </template>
          </template>
        </Table>
        <div v-if="list.length" class="records-pagination poster-admin-pager">
          <Pagination v-model:current="page" v-model:page-size="pageSize" :total="list.length"
            :show-total="(total: number, range: [number, number]) => total ? '共 ' + total + ' 个模板 · 当前 ' + range[0] + '–' + range[1] + ' 个' : '共 0 个模板'"
            show-size-changer show-quick-jumper :page-size-options="['9', '18', '36']" />
        </div>
        <Empty v-if="!loading && !list.length" description="暂无海报模板" />
      </Spin>
    </template>

    <template v-else>
      <div class="studio">
        <header class="studio-top">
          <button class="top-btn" @click="backToList"><StudioIcon name="chevron-left" />返回模板列表</button>
          <span class="brand"><StudioIcon name="run" /><strong>跑虫</strong><small>PAOCHONG</small></span>
          <span class="tpl-name">{{ form.name || '未命名模板' }}</span>
          <span class="save-state" :class="{ dirty }"><StudioIcon :name="dirty ? 'pen' : 'check'" />{{ dirty ? '未保存' : '已保存' }}</span>
          <span class="spacer"></span>
          <span class="zoom-ctl">
            <button class="icon-btn" title="缩小" @click="zoomBy(0.85)"><StudioIcon name="minus" /></button>
            <span class="zoom-num">{{ Math.round(scale * 100) }}%</span>
            <button class="icon-btn" title="放大" @click="zoomBy(1.18)"><StudioIcon name="plus" /></button>
            <button class="top-btn" @click="fitScale"><StudioIcon name="maximize" />适应画布</button>
          </span>
          <span class="spacer"></span>
          <button class="top-btn" @click="openImport('editor')">导入 JSON</button>
          <button class="top-btn" @click="viewEditorJson">JSON 编辑</button>
          <button class="top-btn" @click="exportEditorJson">导出</button>
          <button class="top-btn" @click="openPreview"><StudioIcon name="play" />预览</button>
          <Button type="primary" class="save-btn" :loading="saving" @click="save"><StudioIcon name="save" />保存模板</Button>
        </header>

        <div class="studio-body">
          <aside v-if="leftOpen" class="side left">
            <section class="group">
              <button class="group-head" @click="groups.material = !groups.material">
                <StudioIcon name="image" />素材<StudioIcon name="chevron-down" class="chev" :class="{ closed: !groups.material }" />
              </button>
              <div v-if="groups.material" class="group-body">
                <div class="seg">
                  <button :class="{ on: config.background.type === 'gradient' }"
                    @click="config.background = { type: 'gradient', from: config.background.from || '#123524', to: config.background.to || '#2e7d46', angle: config.background.angle ?? 150, overlay: config.background.overlay ?? 0.2 }">渐变背景</button>
                  <button :class="{ on: config.background.type === 'image' }"
                    @click="config.background = { type: 'image', url: config.background.url, overlay: config.background.overlay ?? 0.25 }">图片背景</button>
                </div>
                <label class="upload-card"><StudioIcon name="image" />上传背景图片
                  <input type="file" accept="image/jpeg,image/png,image/webp" hidden @change="uploadBg"></label>
                <div class="ai-bg">
                  <h5>AI 生成背景</h5>
                  <div class="chip-row">
                    <button v-for="st in AI_BG_STYLES" :key="st.name" class="chip" @click="aiBgPrompt = st.prompt">{{ st.name }}</button>
                  </div>
                  <Input.TextArea v-model:value="aiBgPrompt" :rows="3" placeholder="描述想要的背景，如：海边日出跑道，主体在上方，下方留暗" />
                  <Button type="primary" block :loading="aiBgBusy" @click="generateAiBg">
                    {{ aiBgBusy ? `AI 生成中…已等待 ${aiBgElapsed} 秒` : 'AI 生成无字背景' }}</Button>
                  <p class="hint">用系统配置里的 AI 生图服务生成，自动要求无文字、下方留暗；生成后点保存模板。</p>
                </div>
                <template v-if="config.background.type === 'gradient'">
                  <div class="row">
                    <label>起始色<input type="color" v-model="config.background.from"></label>
                    <label>结束色<input type="color" v-model="config.background.to"></label>
                    <label>角度<InputNumber v-model:value="config.background.angle" :min="0" :max="360" /></label>
                  </div>
                </template>
                <label class="slider-label">背景暗化 {{ Math.round((config.background.overlay ?? 0) * 100) }}%
                  <Slider :value="(config.background.overlay ?? 0) * 100" :min="0" :max="80" @change="(v: any) => config.background.overlay = v / 100" /></label>
              </div>
            </section>

            <section class="group">
              <button class="group-head" @click="groups.data = !groups.data">
                <StudioIcon name="chart" />数据字段<StudioIcon name="chevron-down" class="chev" :class="{ closed: !groups.data }" />
              </button>
              <div v-if="groups.data" class="group-body">
                <div class="card-grid">
                  <button v-for="f in POSTER_FIELDS" :key="f.code" class="field-card" @click="addField(f.code)">
                    <StudioIcon :name="FIELD_ICONS[f.code] ?? 'chart'" />{{ f.label }}
                  </button>
                  <button class="field-card" @click="addElement('ROUTE')"><StudioIcon name="route" />GPS 轨迹</button>
                  <button class="field-card" @click="addElement('LINE')"><StudioIcon name="minus" />分隔线</button>
                </div>
                <p class="hint">点一下添加到画布，用户端自动填充真实数据，缺失字段自动隐藏。</p>
              </div>
            </section>

            <section class="group">
              <button class="group-head" @click="groups.text = !groups.text">
                <StudioIcon name="type" />文本<StudioIcon name="chevron-down" class="chev" :class="{ closed: !groups.text }" />
              </button>
              <div v-if="groups.text" class="group-body">
                <div class="card-grid cols2">
                  <button class="field-card" @click="addTextPreset('text')"><StudioIcon name="type" />普通文本</button>
                  <button class="field-card" @click="addTextPreset('title')"><StudioIcon name="type" />添加标题</button>
                  <button class="field-card" @click="addTextPreset('subtitle')"><StudioIcon name="type" />添加副标题</button>
                </div>
              </div>
            </section>

            <section class="group">
              <button class="group-head" @click="groups.layers = !groups.layers">
                <StudioIcon name="layers" />图层<StudioIcon name="chevron-down" class="chev" :class="{ closed: !groups.layers }" />
              </button>
              <div v-if="groups.layers" class="group-body layer-list">
                <div v-for="el in layers" :key="el.elementId" class="layer-row"
                  :class="{ active: el.elementId === selectedId, hidden: el.visible === false }"
                  @click="selectedId = el.elementId">
                  <StudioIcon :name="elementIcon(el)" class="layer-icon" />
                  <span class="layer-name">{{ elementName(el) }}</span>
                  <button class="mini-btn" :title="el.visible === false ? '显示' : '隐藏'" @click.stop="el.visible = el.visible === false">
                    <StudioIcon :name="el.visible === false ? 'eye-off' : 'eye'" /></button>
                  <button class="mini-btn" :title="el.locked ? '解锁' : '锁定'" @click.stop="el.locked = !el.locked">
                    <StudioIcon :name="el.locked ? 'lock' : 'unlock'" /></button>
                  <button class="mini-btn" title="上移一层" @click.stop="moveLayerEl(el, 1)"><StudioIcon name="chevron-down" class="flip" /></button>
                  <button class="mini-btn" title="下移一层" @click.stop="moveLayerEl(el, -1)"><StudioIcon name="chevron-down" /></button>
                </div>
                <p v-if="!layers.length" class="hint">还没有元素，从上面添加数据字段或文本。</p>
              </div>
            </section>
          </aside>
          <button class="collapse-btn" :title="leftOpen ? '收起左侧栏' : '展开左侧栏'" @click="leftOpen = !leftOpen">
            <StudioIcon :name="leftOpen ? 'chevron-left' : 'chevron-right'" /></button>

          <section ref="canvasArea" class="canvas-area" @pointerdown.self="selectedId = undefined">
            <div class="stage" :style="{ width: config.width * scale + 'px', height: config.height * scale + 'px' }">
              <canvas ref="canvasRef" :style="{ width: config.width * scale + 'px', height: config.height * scale + 'px' }"></canvas>
              <div v-for="el in config.elements" :key="el.elementId" class="drag-box"
                :class="{ active: el.elementId === selectedId, locked: el.locked, hidden: el.visible === false }"
                :style="boxStyle(el)" @pointerdown.prevent="onDragStart($event, el)">
                <span class="box-tag">{{ elementName(el) }}{{ el.locked ? ' · 已锁定' : '' }}</span>
                <template v-if="el.elementId === selectedId && !el.locked">
                  <i v-for="dir in ['nw','n','ne','e','se','s','sw','w']" :key="dir" :class="['handle', dir]"
                    @pointerdown.prevent.stop="onResizeStart($event, el, dir)"></i>
                </template>
              </div>
            </div>
            <div class="canvas-foot">
              <span>{{ Math.round(scale * 100) }}%</span><span class="dot">·</span>
              <span>{{ config.width }} × {{ config.height }} px</span><span class="dot">·</span>
              <span>模拟数据预览，拖动定位、拖控制点缩放</span>
            </div>
          </section>

          <button class="collapse-btn" :title="rightOpen ? '收起右侧栏' : '展开右侧栏'" @click="rightOpen = !rightOpen">
            <StudioIcon :name="rightOpen ? 'chevron-right' : 'chevron-left'" /></button>
          <aside v-if="rightOpen" class="side right">
            <section class="group">
              <button class="group-head" @click="groups.template = !groups.template">
                <StudioIcon name="settings" />模板信息<StudioIcon name="chevron-down" class="chev" :class="{ closed: !groups.template }" />
              </button>
              <div v-if="groups.template" class="group-body form-col">
                <label>名称<Input v-model:value="form.name" /></label>
                <label>编码<Input v-model:value="form.code" /></label>
                <label>分类<Select v-model:value="form.category" style="width:100%" :options="POSTER_CATEGORIES.map(c => ({ value: c, label: c }))" /></label>
                <label>描述<Input v-model:value="form.description" /></label>
                <div class="row"><label>排序<InputNumber v-model:value="form.sortOrder" /></label>
                <label class="switch-item"><span>启用</span><Switch class="pretty-switch" v-model:checked="form.enabled" checked-children="开启" un-checked-children="关闭" /></label></div>
              </div>
            </section>

            <template v-if="selected">
              <div class="props-head">
                <StudioIcon :name="elementIcon(selected)" /><strong>{{ elementName(selected) }}</strong>
                <span style="flex:1"></span>
                <button class="mini-btn" title="复制元素" @click="duplicateElement"><StudioIcon name="copy" /></button>
                <button class="mini-btn danger" title="删除元素" :disabled="selected.locked" @click="removeElement"><StudioIcon name="trash" /></button>
              </div>
              <div class="group-body form-col">
                <h5>基本属性</h5>
                <label v-if="selected.elementType === 'TEXT'">文本内容<Input v-model:value="selected.text" /></label>
                <div class="grid2">
                  <label>X 坐标<InputNumber v-model:value="selected.x" :disabled="selected.locked" /></label>
                  <label>Y 坐标<InputNumber v-model:value="selected.y" :disabled="selected.locked" /></label>
                  <label>宽度<InputNumber v-model:value="selected.width" :min="10" :disabled="selected.locked" /></label>
                  <label>高度<InputNumber v-model:value="selected.height" :min="2" :disabled="selected.locked" /></label>
                </div>
                <template v-if="selected.elementType === 'DATA' || selected.elementType === 'TEXT'">
                  <h5>文字样式</h5>
                  <div class="grid2">
                    <label>字体<Select v-model:value="selected.fontFamily" style="width:100%"
                      :options="[{ value: 'sans', label: '无衬线' }, { value: 'serif', label: '衬线' }, { value: 'mono', label: '等宽' }]" /></label>
                    <label>字号<InputNumber v-model:value="selected.fontSize" :min="12" :max="300" /></label>
                    <label>字体粗细<Select v-model:value="selected.fontWeight" style="width:100%"
                      :options="[{ value: 'normal', label: '常规' }, { value: 'bold', label: '加粗' }]" /></label>
                    <label>字体颜色<span class="color-field"><input type="color" v-model="selected.color"><Input v-model:value="selected.color" /></span></label>
                  </div>
                  <label>字体预设
                    <span class="chip-row">
                      <button v-for="fp in POSTER_FONT_PRESETS" :key="fp.code" class="chip" :title="fp.desc" @click="applyFontPreset(fp)">{{ fp.name }}</button>
                    </span></label>
                  <div class="row">
                    <label class="switch-item"><span>斜体</span><Switch class="pretty-switch" :checked="selected.fontStyle === 'italic'" checked-children="开启" un-checked-children="关闭" @change="(v: any) => selected && (selected.fontStyle = v ? 'italic' : 'normal')" /></label>
                    <label class="switch-item"><span>文字阴影</span><Switch class="pretty-switch" v-model:checked="selected.textShadow" checked-children="开启" un-checked-children="关闭" /></label>
                  </div>
                  <label>对齐方式
                    <span class="seg">
                      <button v-for="a in [{ v: 'left', t: '左' }, { v: 'center', t: '中' }, { v: 'right', t: '右' }]" :key="a.v"
                        :class="{ on: selected.textAlign === a.v }" @click="selected && (selected.textAlign = a.v as PosterElement['textAlign'])">{{ a.t }}</button>
                    </span></label>
                </template>
                <template v-if="selected.elementType === 'DATA'">
                  <h5>数据标签与单位</h5>
                  <div class="row"><label class="switch-item"><span>显示标签</span><Switch class="pretty-switch" v-model:checked="selected.showLabel" checked-children="开启" un-checked-children="关闭" /></label>
                  <label class="switch-item"><span>显示单位</span><Switch class="pretty-switch" v-model:checked="selected.showUnit" checked-children="开启" un-checked-children="关闭" /></label></div>
                  <label>标签文字<Input v-model:value="selected.label" /></label>
                  <div class="grid2">
                    <label>标签字号<InputNumber v-model:value="selected.labelSize" /></label>
                    <label>标签颜色<input type="color" v-model="selected.labelColor"></label>
                    <label>单位字号<InputNumber v-model:value="selected.unitSize" /></label>
                    <label>单位颜色<input type="color" v-model="selected.unitColor"></label>
                  </div>
                </template>
                <template v-if="selected.elementType === 'ROUTE' || selected.elementType === 'LINE'">
                  <h5>{{ selected.elementType === 'ROUTE' ? '轨迹样式' : '线条样式' }}</h5>
                  <div class="grid2">
                    <label>{{ selected.elementType === 'ROUTE' ? '默认颜色' : '颜色' }}<span class="color-field"><input type="color" v-model="selected.color"><Input v-model:value="selected.color" /></span></label>
                    <label>线宽<InputNumber v-model:value="selected.lineWidth" :min="1" :max="30" /></label>
                  </div>
                  <template v-if="selected.elementType === 'ROUTE'">
                    <div class="switch-card">
                      <div class="switch-card-text"><strong>配速动态颜色</strong><span>按配速快慢渐变着色</span></div>
                      <Switch class="pretty-switch" :checked="selected.routeColorMode === 'pace'"
                        checked-children="开启" un-checked-children="关闭"
                        @change="(v: any) => selected && (selected.routeColorMode = v ? 'pace' : 'solid')" />
                    </div>
                    <p class="hint" style="margin:0">默认关闭用默认颜色；开启后按所选渐变风格着色（类似运动详情），无配速数据时回退默认颜色。</p>
                    <template v-if="selected.routeColorMode === 'pace'">
                      <div class="route-style-head"><span>渐变风格</span><span class="route-style-ends">较快 → 较慢</span></div>
                      <div class="route-style-grid">
                        <button v-for="rs in POSTER_ROUTE_STYLES" :key="rs.code" type="button" class="route-style"
                          :class="{ on: selected.routeStyle === rs.code }"
                          :title="rs.desc" @click="applyRouteStyle(rs)">
                          <span class="route-style-bar" :style="{ background: `linear-gradient(90deg, ${rs.stops.join(',')})` }"></span>
                          <span class="route-style-name">{{ rs.name }}<i v-if="selected.routeStyle === rs.code">✓</i></span>
                        </button>
                      </div>
                      <p v-if="!selected.routeStyle" class="hint" style="margin:0">当前是旧版自定义两色渐变，选一个风格即可切换。</p>
                    </template>
                  </template>
                </template>
                <h5>外观</h5>
                <label class="slider-label">透明度 {{ Math.round((selected.opacity ?? 1) * 100) }}%
                  <Slider :value="(selected.opacity ?? 1) * 100" :min="10" :max="100" @change="(v: any) => selected && (selected.opacity = v / 100)" /></label>
                <div class="row">
                  <label class="switch-item"><span>元素显示</span><Switch class="pretty-switch" :checked="selected.visible !== false" checked-children="开启" un-checked-children="关闭" @change="(v: any) => selected && (selected.visible = !!v)" /></label>
                  <label class="switch-item"><span>锁定</span><Switch class="pretty-switch" v-model:checked="selected.locked" checked-children="开启" un-checked-children="关闭" /></label>
                </div>
                <div class="row">
                  <Button size="small" @click="moveLayerEl(selected, 1)">上移一层</Button>
                  <Button size="small" @click="moveLayerEl(selected, -1)">下移一层</Button>
                </div>
              </div>
            </template>
            <div v-else class="props-empty">
              <StudioIcon name="layers" />
              <p>在画布或图层里选中一个元素，这里显示它的属性。</p>
            </div>
          </aside>
        </div>
      </div>
    </template>

    <Modal v-model:open="previewModal" :title="'海报预览 · ' + form.name" width="520px" :footer="null">
      <canvas ref="previewCanvas" class="preview-canvas"></canvas>
      <p class="hint" style="text-align:center">模拟数据预览，用户端填充真实运动数据后合成 {{ config.width }}×{{ config.height }} PNG。</p>
    </Modal>
    <Modal v-model:open="jsonModal" :title="jsonTitle" width="980px" :footer="null">
      <p class="hint" style="margin:0 0 8px">{{ jsonEditable ? '直接改 JSON，右侧实时预览；校验通过后点「应用」回到编辑器，或「应用并保存」直接存模板。也可以复制发给 AI 改。' : '这是模板完整结构，可复制发给 AI 分析修改，改完用「导入 JSON」导回。' }}</p>
      <div :class="jsonEditable ? 'json-edit-wrap' : ''">
        <Input.TextArea v-model:value="jsonText" :rows="22" :readonly="!jsonEditable" class="json-area" />
        <div v-if="jsonEditable" class="json-preview">
          <canvas ref="jsonCanvas" class="import-canvas"></canvas>
          <Alert v-if="jsonError" type="error" show-icon :message="jsonError" />
          <Alert v-else-if="jsonWarnings.length" type="warning" show-icon :message="'已自动处理：' + jsonWarnings.join('；')" />
          <Alert v-else type="success" show-icon message="JSON 校验通过" />
        </div>
      </div>
      <div class="row" style="margin-top:12px;justify-content:flex-end">
        <Button @click="copyJson">复制 JSON</Button>
        <Button @click="downloadJson(jsonCode, jsonText)">下载 .json 文件</Button>
        <template v-if="jsonEditable">
          <Button :disabled="!!jsonError" @click="applyJsonEdit(false)">应用到编辑器</Button>
          <Button type="primary" :disabled="!!jsonError" :loading="saving" @click="applyJsonEdit(true)">应用并保存</Button>
        </template>
      </div>
    </Modal>
    <Modal v-model:open="importModal" title="导入海报模板 JSON" width="920px" :footer="null">
      <div class="row" style="margin-bottom:10px">
        <label class="upload-btn">选择 .json 文件<input type="file" accept=".json,application/json" hidden @change="importFile"></label>
        <span class="hint" style="margin:0">或把 AI 生成的 JSON 粘贴到下面，点预览确认效果再导入。</span>
      </div>
      <Input.TextArea v-model:value="importText" :rows="10" placeholder='粘贴模板 JSON（完整导出格式，或只有 width/height/background/elements 的配置都可以）' class="json-area" />
      <div class="row" style="margin-top:10px">
        <Button type="primary" :disabled="!importText.trim()" @click="previewImport">解析并预览</Button>
      </div>
      <Alert v-if="importError" type="error" show-icon style="margin-top:12px" :message="importError" />
      <template v-if="importResult">
        <Alert v-if="importResult.warnings.length" type="warning" show-icon style="margin-top:12px"
          :message="'已自动处理：' + importResult.warnings.join('；')" />
        <div class="import-preview">
          <canvas ref="importCanvas" class="import-canvas"></canvas>
          <div class="import-meta">
            <label>模板名称<Input v-model:value="importResult.name" /></label>
            <label>模板编码<Input v-model:value="importResult.code" /></label>
            <label>分类<Select v-model:value="importResult.category" style="width:100%" :options="POSTER_CATEGORIES.map(c => ({ value: c, label: c }))" /></label>
            <p class="hint">尺寸 {{ importResult.config.width }}×{{ importResult.config.height }}，共 {{ importResult.config.elements.length }} 个元素，模拟数据预览。</p>
            <Button type="primary" :loading="importing" @click="confirmImport">
              {{ importTarget === 'editor' ? '导入到编辑器（覆盖当前）' : '确认导入为新模板' }}
            </Button>
          </div>
        </div>
      </template>
    </Modal>
  </div>
</template>
<style scoped>
.poster-admin{padding:4px}.toolbar{display:flex;gap:10px;align-items:center;margin-bottom:10px;flex-wrap:wrap;flex-shrink:0}
.poster-admin.list{display:flex;flex-direction:column;height:calc(100dvh - 196px);min-height:480px}
.poster-admin.list :deep(.ant-spin-nested-loading){flex:1;min-height:0}
.poster-admin.list :deep(.ant-spin-container){height:100%;display:flex;flex-direction:column}
.poster-table{flex:1;min-height:0;overflow:auto;border:1px solid var(--border);border-radius:14px;background:var(--surface)}
.poster-table.ant-table-wrapper :deep(table){table-layout:fixed;width:100%}
.poster-table.ant-table-wrapper :deep(.ant-table.ant-table-small .ant-table-thead>tr>th){padding:10px 14px;background:var(--soft,#f7f9f7);font-size:13px;color:var(--muted);border-bottom:1px solid var(--border)}
.poster-table.ant-table-wrapper :deep(.ant-table.ant-table-small .ant-table-tbody>tr>td){padding:6px 14px;vertical-align:middle}
.poster-table :deep(.ant-table-tbody>tr:hover>td){background:var(--soft,#f7f9f7)}
.poster-table :deep(.tpl-name){font-size:14.5px;font-weight:600;line-height:20px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.poster-table :deep(.tpl-code){line-height:16px;font-size:11.5px;color:var(--muted);font-family:ui-monospace,monospace;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.poster-table :deep(.tpl-time){color:var(--muted);font-size:13px;white-space:nowrap}
.tpl-actions{display:inline-flex;gap:2px;flex-wrap:nowrap;white-space:nowrap}
.tpl-actions :deep(.ant-btn-link){padding:2px 9px;border-radius:999px;font-size:13px}
.tpl-actions :deep(.ant-btn-link:hover){background:var(--blue-soft,#e8f5e9)}
.tpl-actions :deep(.ant-btn-dangerous:hover){background:#fef2f2}
.poster-admin-pager{flex-shrink:0;border-top:1px solid var(--border);padding:6px 3px 0;margin-top:8px;color:var(--text)}
.poster-admin-pager :deep(.ant-pagination){display:flex;align-items:center;flex-wrap:wrap;gap:3px}
.poster-admin-pager :deep(.ant-pagination-total-text){margin-right:auto;font-size:13px}
.poster-admin-pager :deep(.ant-pagination-item){border-radius:6px}
.poster-admin-pager :deep(.ant-pagination-item-active){background:var(--blue-soft,#e8f5e9);border-color:var(--accent,#16a34a)}
.poster-admin-pager :deep(.ant-pagination-item-active a){color:var(--blue-text,#15803d)}
.thumb{width:36px;height:48px;border-radius:8px;border:1px solid var(--border);display:block;box-shadow:0 2px 6px rgba(15,40,25,.15)}
.hint{color:var(--muted);font-size:12px;margin:6px 0 0;line-height:1.7}
.row{display:flex;gap:10px;align-items:flex-end}
.row label,.form-col label{display:flex;flex-direction:column;gap:4px;font-size:12px;color:var(--muted);flex:1;min-width:0}
.upload-btn{border:1px solid var(--border);border-radius:6px;padding:5px 12px;font-size:13px;cursor:pointer;color:var(--text)!important}
input[type=color]{width:52px;height:32px;border:1px solid var(--border);border-radius:6px;background:none;cursor:pointer;flex-shrink:0}
.json-edit-wrap{display:flex;gap:16px;align-items:flex-start}.json-edit-wrap .json-area{flex:1}.json-preview{display:flex;flex-direction:column;gap:10px;width:270px;flex-shrink:0}
.json-area{font-family:Consolas,monospace;font-size:12px}
.import-preview{display:flex;gap:20px;margin-top:16px;align-items:flex-start}
.import-canvas{width:270px;height:360px;border-radius:10px;box-shadow:0 6px 24px rgba(0,0,0,.18)}
.import-meta{display:flex;flex-direction:column;gap:10px;flex:1}
.import-meta label{display:flex;flex-direction:column;gap:4px;font-size:12px;color:var(--muted)}
.preview-canvas{display:block;width:min(432px,100%);aspect-ratio:3/4;margin:0 auto;border-radius:12px;box-shadow:0 10px 36px rgba(0,0,0,.22)}

/* ---- 三栏编辑器 ---- */
.studio{display:flex;flex-direction:column;height:calc(100dvh - 196px);min-height:580px;background:var(--surface);
  border:1px solid var(--border);border-radius:14px;overflow:hidden}
.studio-top{height:56px;flex-shrink:0;display:flex;align-items:center;gap:12px;padding:0 14px;border-bottom:1px solid var(--border)}
.studio-top .spacer{flex:1}
.studio-top .save-btn{background:#16a34a;border-color:#16a34a}
.studio-top .save-btn:hover{background:#15803d!important;border-color:#15803d!important}
.studio-top .save-btn svg{width:15px;height:15px;vertical-align:-2px;margin-right:4px}
.studio :deep(.ant-slider-track){background:#16a34a}
.studio :deep(.ant-slider-handle::after){box-shadow:0 0 0 2px #16a34a}
.studio :deep(.ant-switch-checked){background:#16a34a}
.brand{display:flex;align-items:center;gap:6px;color:#16a34a}
.brand svg{width:24px;height:24px}
.brand strong{font-size:17px;letter-spacing:2px;color:var(--text)}
.brand small{font-size:9px;letter-spacing:1px;color:var(--muted)}
.tpl-name{font-weight:600;font-size:14px;max-width:220px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.save-state{display:inline-flex;align-items:center;gap:3px;font-size:12px;color:#16a34a;white-space:nowrap}
.save-state svg{width:14px;height:14px}
.save-state.dirty{color:#d97706}
.top-btn{display:inline-flex;align-items:center;gap:5px;border:1px solid transparent;background:none;color:var(--text);
  border-radius:8px;padding:6px 10px;font-size:13px;cursor:pointer;white-space:nowrap}
.top-btn:hover{background:var(--soft);border-color:var(--border)}
.top-btn svg{width:16px;height:16px}
.zoom-ctl{display:flex;align-items:center;gap:2px}
.zoom-num{min-width:48px;text-align:center;font-size:13px;font-variant-numeric:tabular-nums}
.icon-btn{display:grid;place-items:center;width:30px;height:30px;border:0;background:none;color:var(--muted);border-radius:8px;cursor:pointer}
.icon-btn:hover{background:var(--soft);color:var(--text)}
.icon-btn svg{width:16px;height:16px}
.studio-body{flex:1;min-height:0;display:flex;align-items:stretch}
.side{flex-shrink:0;overflow-y:auto;background:var(--surface)}
.side.left{width:264px;border-right:1px solid var(--border)}
.side.right{width:308px;border-left:1px solid var(--border)}
.collapse-btn{flex-shrink:0;width:18px;border:0;background:var(--soft);color:var(--muted);cursor:pointer;
  display:flex;align-items:center;justify-content:center;padding:0}
.collapse-btn:hover{color:#16a34a}
.collapse-btn svg{width:14px;height:14px}
.group{border-bottom:1px solid var(--border)}
.group-head{width:100%;display:flex;align-items:center;gap:8px;border:0;background:none;color:var(--text);
  font-size:13px;font-weight:600;padding:13px 16px;cursor:pointer;text-align:left}
.group-head svg{width:17px;height:17px;color:#16a34a}
.group-head .chev{margin-left:auto;width:15px;height:15px;color:var(--muted);transition:transform .15s}
.group-head .chev.closed{transform:rotate(-90deg)}
.group-body{padding:2px 16px 16px;display:flex;flex-direction:column;gap:10px}
.form-col{gap:10px}
.form-col h5{margin:8px 0 0;font-size:12px;color:var(--muted);font-weight:600;letter-spacing:.5px}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.grid2 label{display:flex;flex-direction:column;gap:4px;font-size:12px;color:var(--muted);min-width:0}
/* 开关：卡片式横排（文字左、开关右），与系统启用/停用开关同风格，绿色开启态 */
.switch-card{display:flex;align-items:center;justify-content:space-between;gap:10px;background:var(--soft);
  border:1px solid var(--border);border-radius:10px;padding:9px 12px}
.switch-card-text{display:flex;flex-direction:column;gap:1px;min-width:0}
.switch-card-text strong{font-size:13px;color:var(--text);font-weight:600}
.switch-card-text span{font-size:11px;color:var(--muted)}
.row label.switch-item{flex-direction:row;align-items:center;justify-content:space-between;gap:4px;
  background:var(--soft);border:1px solid var(--border);border-radius:10px;padding:7px 6px;color:var(--text);font-size:12px}
.row label.switch-item>span{white-space:nowrap;flex-shrink:0}
.studio :deep(.pretty-switch){width:68px;min-width:68px;height:26px;line-height:26px;flex-shrink:0;overflow:hidden;
  background:rgba(120,130,145,.45);box-shadow:inset 0 1px 3px rgba(0,0,0,.18);transition:background .2s}
.studio :deep(.pretty-switch.ant-switch-checked){background:#16a34a;box-shadow:0 2px 8px rgba(22,163,74,.35)}
.studio :deep(.pretty-switch .ant-switch-handle){width:22px;height:22px;top:2px}
.studio :deep(.pretty-switch .ant-switch-handle::before){border-radius:50%;box-shadow:0 1px 4px rgba(0,0,0,.28)}
.studio :deep(.pretty-switch.ant-switch-checked .ant-switch-handle){inset-inline-start:calc(100% - 24px)}
.studio :deep(.pretty-switch .ant-switch-inner){font-size:11px;font-weight:600}
/* 轨迹渐变风格选择：两列卡片，渐变条左快右慢，选中绿框+对勾 */
.route-style-head{display:flex;justify-content:space-between;align-items:baseline;font-size:12px;color:var(--muted)}
.route-style-ends{font-size:11px}
.route-style-grid{display:grid;grid-template-columns:1fr 1fr;gap:8px}
.route-style{display:flex;flex-direction:column;gap:6px;border:1.5px solid var(--border);background:var(--surface);
  border-radius:10px;padding:8px 10px;cursor:pointer;text-align:left;transition:border-color .15s,box-shadow .15s}
.route-style:hover{border-color:#86c79b}
.route-style.on{border-color:#16a34a;box-shadow:0 0 0 2px rgba(22,163,74,.18)}
.route-style-bar{display:block;height:12px;border-radius:999px;box-shadow:inset 0 1px 2px rgba(0,0,0,.2)}
.route-style-name{display:flex;align-items:center;gap:4px;font-size:12px;color:var(--text)}
.route-style.on .route-style-name{color:#15803d;font-weight:600}
.route-style-name i{font-style:normal;color:#16a34a;font-weight:700}
.seg{display:flex;border:1px solid var(--border);border-radius:8px;overflow:hidden}
.seg button{flex:1;border:0;background:var(--surface);color:var(--muted);padding:6px 4px;font-size:12px;cursor:pointer}
.seg button.on{background:#16a34a;color:#fff;font-weight:600}
.upload-card{display:flex;align-items:center;justify-content:center;gap:8px;border:1.5px dashed var(--border);
  border-radius:10px;padding:14px;font-size:13px;color:var(--muted);cursor:pointer}
.upload-card:hover{border-color:#16a34a;color:#16a34a}
.upload-card svg{width:18px;height:18px}
.slider-label{display:flex;flex-direction:column;gap:2px;font-size:12px;color:var(--muted)}
.card-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
.card-grid.cols2{grid-template-columns:repeat(2,1fr)}
.field-card{display:flex;flex-direction:column;align-items:center;gap:5px;border:1px solid var(--border);
  background:var(--surface);color:var(--text);border-radius:10px;padding:10px 2px;font-size:12px;cursor:pointer}
.field-card svg{width:19px;height:19px;color:var(--muted)}
.field-card:hover{border-color:#16a34a;color:#16a34a}
.field-card:hover svg{color:#16a34a}
.layer-list{gap:2px}
.layer-row{display:flex;align-items:center;gap:7px;padding:6px 8px;border-radius:8px;cursor:pointer;font-size:13px}
.layer-row:hover{background:var(--soft)}
.layer-row.active{background:rgba(22,163,74,.1);color:#15803d;font-weight:600}
.layer-row.hidden{opacity:.45}
.layer-icon{width:16px;height:16px;color:var(--muted);flex-shrink:0}
.layer-row.active .layer-icon{color:#16a34a}
.layer-name{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.mini-btn{display:grid;place-items:center;width:24px;height:24px;border:0;background:none;color:var(--muted);border-radius:6px;cursor:pointer;flex-shrink:0}
.mini-btn:hover{background:var(--border);color:var(--text)}
.mini-btn.danger:hover{background:rgba(220,38,38,.1);color:#dc2626}
.mini-btn:disabled{opacity:.35;cursor:not-allowed}
.mini-btn svg{width:15px;height:15px}
.mini-btn .flip{transform:rotate(180deg)}
.canvas-area{flex:1;min-width:0;overflow:auto;background:#e8ecf1;display:flex;flex-direction:column;align-items:center;padding:28px 24px 14px}
:root[data-theme=dark] .canvas-area{background:#1b1b1b}
.stage{position:relative;flex-shrink:0;margin:auto;box-shadow:0 14px 44px rgba(15,23,42,.28);border-radius:6px}
.stage canvas{display:block;border-radius:6px}
.drag-box{position:absolute;border:1.5px dashed transparent;cursor:move;box-sizing:border-box}
.drag-box:hover{border-color:rgba(255,255,255,.85)}
.drag-box.active{border-color:#22c55e;background:rgba(34,197,94,.07)}
.drag-box.locked{cursor:default}
.drag-box.hidden{opacity:.35}
.box-tag{position:absolute;top:-20px;left:-1px;font-size:11px;line-height:18px;background:#16a34a;color:#fff;
  padding:0 7px;border-radius:4px;display:none;white-space:nowrap;pointer-events:none;z-index:3}
.drag-box.active .box-tag{display:block}
.handle{position:absolute;width:11px;height:11px;background:#fff;border:2px solid #22c55e;border-radius:50%;z-index:4;box-sizing:border-box}
.handle.nw{left:-6px;top:-6px;cursor:nwse-resize}.handle.n{left:calc(50% - 6px);top:-6px;cursor:ns-resize}
.handle.ne{right:-6px;top:-6px;cursor:nesw-resize}.handle.e{right:-6px;top:calc(50% - 6px);cursor:ew-resize}
.handle.se{right:-6px;bottom:-6px;cursor:nwse-resize}.handle.s{left:calc(50% - 6px);bottom:-6px;cursor:ns-resize}
.handle.sw{left:-6px;bottom:-6px;cursor:nesw-resize}.handle.w{left:-6px;top:calc(50% - 6px);cursor:ew-resize}
.canvas-foot{flex-shrink:0;display:flex;gap:8px;align-items:center;margin-top:16px;background:var(--surface);
  border:1px solid var(--border);border-radius:999px;padding:5px 16px;font-size:12px;color:var(--muted);
  font-variant-numeric:tabular-nums;box-shadow:0 2px 10px rgba(15,23,42,.08)}
.canvas-foot .dot{opacity:.5}
.props-head{display:flex;align-items:center;gap:8px;padding:14px 16px 4px;font-size:14px}
.props-head svg{width:18px;height:18px;color:#16a34a}
.props-empty{display:flex;flex-direction:column;align-items:center;gap:10px;padding:44px 28px;text-align:center;color:var(--muted)}
.props-empty svg{width:30px;height:30px;opacity:.5}
.props-empty p{font-size:12px;line-height:1.8;margin:0}
.color-field{display:flex;gap:6px;align-items:center}
@media(max-width:1280px){.side.left{width:232px}.side.right{width:272px}.tpl-name{display:none}}
@media(max-width:900px){.studio{height:auto;min-height:0}.studio-body{flex-direction:column}
  .side.left,.side.right{width:100%;border:0}.canvas-area{min-height:520px}.collapse-btn{display:none}
  .studio-top{flex-wrap:wrap;height:auto;padding:8px 10px}}
.ai-bg{display:flex;flex-direction:column;gap:8px;margin-top:10px}
.ai-bg h5{margin:4px 0 0;font-size:13px}
.chip-row{display:flex;flex-wrap:wrap;gap:6px}
.chip{border:1px solid #d9e2d9;background:#f6faf6;border-radius:999px;padding:3px 10px;font-size:12px;cursor:pointer}
.chip:hover{border-color:#2e7d46;color:#2e7d46}
</style>
