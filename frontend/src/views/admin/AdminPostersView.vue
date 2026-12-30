<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue';
import { Alert, Button, Empty, Input, InputNumber, Modal, Select, Slider, Spin, Switch, Table, Tag, message } from 'ant-design-vue';
import { posterApi, parseConfig, renderPoster, mockPosterData, newElement, buildPosterExport, parsePosterImport,
  POSTER_CATEGORIES, POSTER_FIELDS, fieldLabel,
  type PosterConfig, type PosterElement, type PosterImportResult, type PosterTemplate } from '../../api/poster';
import { errorMessage } from '../../api/client';

const loading = ref(false); const list = ref<PosterTemplate[]>([]);
const keyword = ref(''); const categoryFilter = ref<string>(); const statusFilter = ref<string>();
const editing = ref(false); const saving = ref(false);
const form = reactive({ id: 0, code: '', name: '', category: '专业运动', description: '', sortOrder: 0, enabled: true });
const config = ref<PosterConfig>({ width: 1080, height: 1440, background: { type: 'gradient', from: '#123524', to: '#2e7d46', angle: 150, overlay: 0.2 }, elements: [] });
const selectedId = ref<string>(); const canvasRef = ref<HTMLCanvasElement>();
const previewWrap = ref<HTMLElement>(); const scale = ref(0.4);
const mock = mockPosterData();
const thumbRefs = new Map<number, HTMLCanvasElement>();

const selected = computed(() => config.value.elements.find(e => e.elementId === selectedId.value));
const columns = [
  { title: '预览', key: 'preview', width: 84 }, { title: '模板名称', dataIndex: 'name' },
  { title: '编号', dataIndex: 'code' }, { title: '分类', dataIndex: 'category' },
  { title: '尺寸', key: 'size' }, { title: '排序', dataIndex: 'sortOrder', width: 70 },
  { title: '状态', key: 'enabled', width: 90 }, { title: '更新时间', dataIndex: 'updatedAt', width: 160 },
  { title: '操作', key: 'actions', width: 380 },
];

async function load() {
  loading.value = true;
  try {
    const params: Record<string, string> = {};
    if (keyword.value) params.keyword = keyword.value;
    if (categoryFilter.value) params.category = categoryFilter.value;
    if (statusFilter.value) params.enabled = statusFilter.value;
    list.value = await posterApi.adminList(params);
    await nextTick();
    for (const t of list.value) { const c = thumbRefs.get(t.id); if (c) await renderPoster(c, parseConfig(t), mock, null); }
  } catch (e) { message.error(errorMessage(e)); }
  finally { loading.value = false; }
}
onMounted(load);

async function draw() { if (canvasRef.value) await renderPoster(canvasRef.value, config.value, mock, null); }
watch(config, () => void draw(), { deep: true });
function fitScale() {
  const w = previewWrap.value?.clientWidth ?? 520;
  scale.value = Math.min(w / config.value.width, 640 / config.value.height);
}

function startCreate() {
  Object.assign(form, { id: 0, code: 'poster-' + Date.now().toString(36), name: '新海报模板', category: '专业运动', description: '', sortOrder: list.value.length + 1, enabled: true });
  config.value = { width: 1080, height: 1440, background: { type: 'gradient', from: '#123524', to: '#2e7d46', angle: 150, overlay: 0.2 },
    elements: [newElement('DATA', 'distance'), newElement('ROUTE'), newElement('TEXT')] };
  config.value.elements[0].y = 260; config.value.elements[0].fontSize = 150;
  config.value.elements[1].y = 560; config.value.elements[2].y = 1320; config.value.elements[2].textAlign = 'center'; config.value.elements[2].width = 920;
  selectedId.value = config.value.elements[0].elementId;
  editing.value = true; void nextTick(() => { fitScale(); void draw(); });
}
function startEdit(t: PosterTemplate) {
  Object.assign(form, { id: t.id, code: t.code, name: t.name, category: t.category || '专业运动', description: t.description || '', sortOrder: t.sortOrder, enabled: t.enabled });
  config.value = parseConfig(t);
  if (t.backgroundUrl && config.value.background.type !== 'image') config.value.background = { type: 'image', url: t.backgroundUrl, overlay: config.value.background.overlay ?? 0.25 };
  selectedId.value = config.value.elements[0]?.elementId;
  editing.value = true; void nextTick(() => { fitScale(); void draw(); });
}
async function save() {
  saving.value = true;
  try {
    const body = { code: form.code, name: form.name, category: form.category, description: form.description,
      width: config.value.width, height: config.value.height,
      backgroundUrl: config.value.background.type === 'image' ? config.value.background.url : null,
      coverUrl: null, configJson: JSON.stringify(config.value), sortOrder: form.sortOrder, enabled: form.enabled };
    if (form.id) await posterApi.update(form.id, body); else form.id = await posterApi.create(body);
    message.success('海报模板已保存');
    editing.value = false; await load();
  } catch (e) { message.error(errorMessage(e)); }
  finally { saving.value = false; }
}
async function copy(t: PosterTemplate) { try { await posterApi.copy(t.id); message.success('已复制'); await load(); } catch (e) { message.error(errorMessage(e)); } }
function remove(t: PosterTemplate) {
  Modal.confirm({ title: '删除海报模板', content: `确定删除「${t.name}」？背景文件会保留，不影响其他模板。`, okText: '删除', okType: 'danger',
    onOk: async () => { await posterApi.remove(t.id); message.success('已删除'); await load(); } });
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
function addField(code: string) { const el = newElement('DATA', code); config.value.elements.push(el); selectedId.value = el.elementId; }
function addElement(type: PosterElement['elementType']) { const el = newElement(type); config.value.elements.push(el); selectedId.value = el.elementId; }
function removeElement() {
  if (!selected.value) return;
  config.value.elements = config.value.elements.filter(e => e.elementId !== selectedId.value);
  selectedId.value = config.value.elements[0]?.elementId;
}
function duplicateElement() {
  if (!selected.value) return;
  const copy = JSON.parse(JSON.stringify(selected.value)) as PosterElement;
  copy.elementId = copy.elementType.toLowerCase() + '_' + Date.now().toString(36);
  copy.x += 30; copy.y += 30;
  config.value.elements.push(copy); selectedId.value = copy.elementId;
}
function moveLayer(delta: number) { if (selected.value) selected.value.zIndex = (selected.value.zIndex ?? 0) + delta; }

// 拖动定位：预览坐标按 scale 换算回海报原始像素
let drag: { el: PosterElement; startX: number; startY: number; origX: number; origY: number } | null = null;
function onDragStart(event: PointerEvent, el: PosterElement) {
  selectedId.value = el.elementId;
  drag = { el, startX: event.clientX, startY: event.clientY, origX: el.x, origY: el.y };
  const move = (e: PointerEvent) => {
    if (!drag) return;
    drag.el.x = Math.round(drag.origX + (e.clientX - drag.startX) / scale.value);
    drag.el.y = Math.round(drag.origY + (e.clientY - drag.startY) / scale.value);
  };
  const up = () => { drag = null; window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
  window.addEventListener('pointermove', move); window.addEventListener('pointerup', up);
}

// ---- JSON 导出 / 查看 / 导入 ----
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
  width: el.width * scale.value + 'px', height: Math.max(el.height, el.fontSize + 40) * scale.value + 'px',
});
</script>
<template>
  <div class="poster-admin">
    <template v-if="!editing">
      <div class="toolbar">
        <Input v-model:value="keyword" placeholder="按名称/编号搜索" style="width:220px" allow-clear @press-enter="load" />
        <Select v-model:value="categoryFilter" placeholder="全部分类" allow-clear style="width:150px" :options="POSTER_CATEGORIES.map(c => ({ value: c, label: c }))" @change="load" />
        <Select v-model:value="statusFilter" placeholder="全部状态" allow-clear style="width:130px"
          :options="[{ value: 'true', label: '已启用' }, { value: 'false', label: '已停用' }]" @change="load" />
        <Button @click="load">查询</Button>
        <span style="flex:1"></span>
        <Button @click="openImport('list')">导入 JSON</Button>
        <Button type="primary" @click="startCreate">新增模板</Button>
      </div>
      <Spin :spinning="loading">
        <Table :data-source="list" :columns="columns" row-key="id" :pagination="{ pageSize: 10 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.key === 'preview'">
              <canvas :ref="(el: any) => { if (el) thumbRefs.set(record.id, el); }" width="1080" height="1440" class="thumb"></canvas>
            </template>
            <template v-else-if="column.key === 'size'">{{ record.width }}×{{ record.height }}</template>
            <template v-else-if="column.key === 'enabled'">
              <Switch :checked="record.enabled" checked-children="启用" un-checked-children="停用" @change="(v: any) => toggle(record as PosterTemplate, !!v)" />
            </template>
            <template v-else-if="column.key === 'actions'">
              <Button size="small" type="link" @click="startEdit(record as PosterTemplate)">编辑</Button>
              <Button size="small" type="link" @click="startEdit(record as PosterTemplate)">预览</Button>
              <Button size="small" type="link" @click="copy(record as PosterTemplate)">复制</Button>
              <Button size="small" type="link" @click="viewTemplateJson(record as PosterTemplate)">JSON</Button>
              <Button size="small" type="link" @click="exportTemplateJson(record as PosterTemplate)">导出</Button>
              <Button size="small" type="link" danger @click="remove(record as PosterTemplate)">删除</Button>
            </template>
          </template>
        </Table>
        <Empty v-if="!loading && !list.length" description="暂无海报模板" />
      </Spin>
    </template>

    <template v-else>
      <div class="editor-head">
        <Button @click="editing = false">返回列表</Button>
        <strong>{{ form.id ? '编辑模板' : '新增模板' }}</strong>
        <span style="flex:1"></span>
        <Button @click="openImport('editor')">导入 JSON</Button>
        <Button @click="viewEditorJson">JSON 编辑</Button>
        <Button @click="exportEditorJson">导出 JSON</Button>
        <Button @click="draw">刷新预览</Button>
        <Button type="primary" :loading="saving" @click="save">保存模板</Button>
      </div>
      <div class="editor">
        <div ref="previewWrap" class="preview-wrap">
          <div class="preview-stage" :style="{ width: config.width * scale + 'px', height: config.height * scale + 'px' }">
            <canvas ref="canvasRef" :style="{ width: config.width * scale + 'px', height: config.height * scale + 'px' }"></canvas>
            <div v-for="el in config.elements" :key="el.elementId" class="drag-box" :class="{ active: el.elementId === selectedId }"
              :style="boxStyle(el)" @pointerdown.prevent="onDragStart($event, el)">
              <span>{{ el.elementType === 'DATA' ? fieldLabel(el.fieldCode) : el.elementType === 'ROUTE' ? 'GPS轨迹' : el.elementType === 'LINE' ? '分隔线' : '文本' }}</span>
            </div>
          </div>
          <p class="hint">模拟数据预览，拖动元素调整位置，保存的是 1080×1440 原始坐标。</p>
        </div>
        <div class="panel">
          <h4>模板信息</h4>
          <label>名称<Input v-model:value="form.name" /></label>
          <label>编码<Input v-model:value="form.code" /></label>
          <label>分类<Select v-model:value="form.category" style="width:100%" :options="POSTER_CATEGORIES.map(c => ({ value: c, label: c }))" /></label>
          <label>描述<Input v-model:value="form.description" /></label>
          <div class="row"><label>排序<InputNumber v-model:value="form.sortOrder" /></label>
          <label>启用<Switch v-model:checked="form.enabled" /></label></div>

          <h4>背景</h4>
          <div class="row">
            <Select v-model:value="config.background.type" style="width:130px"
              :options="[{ value: 'gradient', label: '渐变背景' }, { value: 'image', label: '图片背景' }]" />
            <label class="upload-btn">上传背景图<input type="file" accept="image/jpeg,image/png,image/webp" hidden @change="uploadBg"></label>
          </div>
          <template v-if="config.background.type === 'gradient'">
            <div class="row"><label>起始色<input type="color" v-model="config.background.from"></label>
            <label>结束色<input type="color" v-model="config.background.to"></label>
            <label>角度<InputNumber v-model:value="config.background.angle" :min="0" :max="360" /></label></div>
          </template>
          <label>背景暗化 {{ Math.round((config.background.overlay ?? 0) * 100) }}%
            <Slider :value="(config.background.overlay ?? 0) * 100" :min="0" :max="80" @change="(v: any) => config.background.overlay = v / 100" /></label>

          <h4>添加元素</h4>
          <div class="field-grid">
            <button v-for="f in POSTER_FIELDS" :key="f.code" @click="addField(f.code)">{{ f.label }}</button>
            <button @click="addElement('ROUTE')">GPS 轨迹</button>
            <button @click="addElement('TEXT')">普通文本</button>
            <button @click="addElement('LINE')">分隔线</button>
          </div>

          <template v-if="selected">
            <h4>元素属性</h4>
            <label v-if="selected.elementType === 'TEXT'">文本内容<Input v-model:value="selected.text" /></label>
            <div class="row">
              <label>X<InputNumber v-model:value="selected.x" /></label>
              <label>Y<InputNumber v-model:value="selected.y" /></label>
              <label>宽<InputNumber v-model:value="selected.width" /></label>
              <label>高<InputNumber v-model:value="selected.height" /></label>
            </div>
            <template v-if="selected.elementType !== 'ROUTE' && selected.elementType !== 'LINE'">
              <div class="row">
                <label>字号<InputNumber v-model:value="selected.fontSize" :min="12" :max="300" /></label>
                <label>颜色<input type="color" v-model="selected.color"></label>
                <label>粗细<Select v-model:value="selected.fontWeight" style="width:100px"
                  :options="[{ value: 'normal', label: '常规' }, { value: 'bold', label: '加粗' }]" /></label>
              </div>
              <div class="row">
                <label>字体<Select v-model:value="selected.fontFamily" style="width:120px"
                  :options="[{ value: 'sans', label: '无衬线' }, { value: 'serif', label: '衬线' }, { value: 'mono', label: '等宽' }]" /></label>
                <label>对齐<Select v-model:value="selected.textAlign" style="width:100px"
                  :options="[{ value: 'left', label: '左' }, { value: 'center', label: '中' }, { value: 'right', label: '右' }]" /></label>
              </div>
            </template>
            <template v-if="selected.elementType === 'DATA'">
              <div class="row"><label>显示标签<Switch v-model:checked="selected.showLabel" /></label>
              <label>显示单位<Switch v-model:checked="selected.showUnit" /></label></div>
              <label>标签文字<Input v-model:value="selected.label" /></label>
              <div class="row"><label>标签字号<InputNumber v-model:value="selected.labelSize" /></label>
              <label>标签颜色<input type="color" v-model="selected.labelColor"></label>
              <label>单位字号<InputNumber v-model:value="selected.unitSize" /></label></div>
            </template>
            <template v-if="selected.elementType === 'ROUTE' || selected.elementType === 'LINE'">
              <div class="row"><label>颜色<input type="color" v-model="selected.color"></label>
              <label>线宽<InputNumber v-model:value="selected.lineWidth" :min="1" :max="30" /></label></div>
            </template>
            <label>透明度 {{ Math.round((selected.opacity ?? 1) * 100) }}%
              <Slider :value="(selected.opacity ?? 1) * 100" :min="10" :max="100" @change="(v: any) => selected && (selected.opacity = v / 100)" /></label>
            <div class="row">
              <Button size="small" @click="duplicateElement">复制元素</Button>
              <Button size="small" @click="moveLayer(1)">上移一层</Button>
              <Button size="small" @click="moveLayer(-1)">下移一层</Button>
              <Button size="small" danger @click="removeElement">删除元素</Button>
            </div>
          </template>
          <Tag color="green">用户端自动填充真实数据，缺失字段自动隐藏</Tag>
        </div>
      </div>
    </template>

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
.poster-admin{padding:4px}.toolbar{display:flex;gap:10px;align-items:center;margin-bottom:14px;flex-wrap:wrap}
.thumb{width:54px;height:72px;border-radius:6px;border:1px solid var(--border);display:block}
.editor-head{display:flex;gap:12px;align-items:center;margin-bottom:14px}
.editor{display:flex;gap:20px;align-items:flex-start}
.preview-wrap{flex:1;min-width:0;display:flex;flex-direction:column;align-items:center}
.preview-stage{position:relative;box-shadow:0 8px 32px rgba(0,0,0,.18);border-radius:10px;overflow:hidden}
.preview-stage canvas{display:block}
.drag-box{position:absolute;border:1.5px dashed transparent;cursor:move;box-sizing:border-box}
.drag-box:hover{border-color:rgba(255,255,255,.7)}
.drag-box.active{border-color:#22c55e;background:rgba(34,197,94,.08)}
.drag-box span{position:absolute;top:-18px;left:0;font-size:11px;background:#16a34a;color:#fff;padding:0 6px;border-radius:4px;display:none;white-space:nowrap}
.drag-box.active span{display:block}
.hint{color:var(--muted);font-size:12px;margin-top:10px}
.panel{width:380px;flex-shrink:0;background:var(--surface);border:1px solid var(--border);border-radius:12px;padding:16px;display:flex;flex-direction:column;gap:10px;max-height:calc(100dvh - 220px);overflow:auto}
.panel h4{margin:8px 0 0;font-size:14px}
.panel label{display:flex;flex-direction:column;gap:4px;font-size:12px;color:var(--muted);flex:1}
.row{display:flex;gap:10px;align-items:flex-end}
.field-grid{display:flex;flex-wrap:wrap;gap:6px}
.field-grid button{border:1px solid var(--border);background:var(--surface);color:var(--text);border-radius:8px;padding:5px 10px;cursor:pointer;font-size:12px}
.field-grid button:hover{border-color:#16a34a;color:#16a34a}
.json-edit-wrap{display:flex;gap:16px;align-items:flex-start}.json-edit-wrap .json-area{flex:1}.json-preview{display:flex;flex-direction:column;gap:10px;width:270px;flex-shrink:0}
.json-area{font-family:Consolas,monospace;font-size:12px}
.import-preview{display:flex;gap:20px;margin-top:16px;align-items:flex-start}
.import-canvas{width:270px;height:360px;border-radius:10px;box-shadow:0 6px 24px rgba(0,0,0,.18)}
.import-meta{display:flex;flex-direction:column;gap:10px;flex:1}
.import-meta label{display:flex;flex-direction:column;gap:4px;font-size:12px;color:var(--muted)}
.upload-btn{border:1px solid var(--border);border-radius:6px;padding:5px 12px;font-size:13px;cursor:pointer;color:var(--text)!important}
input[type=color]{width:52px;height:32px;border:1px solid var(--border);border-radius:6px;background:none;cursor:pointer}
@media(max-width:1100px){.editor{flex-direction:column}.panel{width:100%;max-height:none}}
</style>
