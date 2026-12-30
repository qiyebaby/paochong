<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import { Button, Empty, Modal, Pagination, Select, Spin, Switch, message } from 'ant-design-vue';
import StudioIcon from '../../components/StudioIcon.vue';
import { posterApi, parseConfig, renderPoster, type PosterData, type PosterTemplate } from '../../api/poster';
import { errorMessage } from '../../api/client';

const props = defineProps<{ open: boolean; data: PosterData; fileLabel: string }>();
const emit = defineEmits<{ 'update:open': [boolean] }>();

const loading = ref(false); const templates = ref<PosterTemplate[]>([]);
const selected = ref<PosterTemplate>(); const category = ref('全部');
const customBg = ref<string | null>(null); const canvasRef = ref<HTMLCanvasElement>();
const thumbRefs = new Map<number, HTMLCanvasElement>();
const showBrand = ref(localStorage.getItem('poster.showBrand') !== '0');
function choose(t: PosterTemplate) { selected.value = t; localStorage.setItem('poster.defaultTemplate', t.code || String(t.id)); }

const CATEGORY_ORDER = ['自然摄影', '极简风格', '科技运动', '复古纪念', '专业运动', '卡通趣味', '通用'];
const categories = computed(() => ['全部', ...CATEGORY_ORDER, ...new Set(templates.value.map(t => t.category || '其他').filter(c => !CATEGORY_ORDER.includes(c)))]);
const filtered = computed(() => category.value === '全部' ? templates.value : templates.value.filter(t => (t.category || '其他') === category.value));
const page = ref(1); const pageSize = ref(9);
const visible = computed(() => filtered.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value));

async function draw() {
  if (!selected.value || !canvasRef.value) return;
  await renderPoster(canvasRef.value, parseConfig(selected.value), props.data, customBg.value, showBrand.value);
}
async function drawThumbs() {
  await nextTick();
  for (const t of visible.value) {
    const c = thumbRefs.get(t.id);
    if (c) await renderPoster(c, parseConfig(t), props.data, null, showBrand.value);
  }
}
watch(() => props.open, async open => {
  if (!open) return;
  loading.value = true; customBg.value = null;
  try {
    templates.value = await posterApi.templates();
    const saved = localStorage.getItem('poster.defaultTemplate');
    selected.value = templates.value.find(t => t.code === saved || String(t.id) === saved) ?? templates.value[0];
    if (selected.value) localStorage.setItem('poster.defaultTemplate', selected.value.code || String(selected.value.id));
    await nextTick(); await draw(); await drawThumbs();
  } catch (e) { message.error(errorMessage(e)); }
  finally { loading.value = false; }
});
watch([selected, customBg], () => void draw());
watch(showBrand, v => { localStorage.setItem('poster.showBrand', v ? '1' : '0'); void draw(); void drawThumbs(); });
watch(category, () => { page.value = 1; void drawThumbs(); });
watch([page, pageSize], () => void drawThumbs());

function pickBg(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  // 用户上传背景只本地合成，不上传服务器
  const reader = new FileReader();
  reader.onload = () => { customBg.value = String(reader.result); };
  reader.readAsDataURL(file);
}
async function download() {
  if (!selected.value) return;
  const canvas = document.createElement('canvas');
  await renderPoster(canvas, parseConfig(selected.value), props.data, customBg.value, showBrand.value);
  canvas.toBlob(blob => {
    if (!blob) { message.error('海报生成失败'); return; }
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = props.fileLabel;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000);
    message.success('海报已下载');
  }, 'image/png');
}
</script>
<template>
  <Modal :open="open" title="分享海报" width="1180px" :style="{ maxWidth: '96vw', top: '24px' }" :footer="null" @cancel="emit('update:open', false)">
    <Spin :spinning="loading">
      <Empty v-if="!loading && !templates.length" description="暂无可用海报模板，请管理员在后台添加" />
      <div v-if="templates.length" class="poster-cats">
        <button v-for="c in categories" :key="c" :class="{ active: category === c }" @click="category = c">{{ c }}</button>
      </div>
      <div v-if="templates.length" class="poster-share">
        <div class="poster-left">
          <div class="poster-grid">
            <button v-for="t in visible" :key="t.id" class="poster-card" :class="{ active: selected?.id === t.id }" @click="choose(t)">
              <canvas :ref="(el: any) => { if (el) thumbRefs.set(t.id, el); }" width="1080" height="1440"></canvas>
              <span>{{ t.name }}<em v-if="selected?.id === t.id">默认</em></span><small>{{ t.category }}</small>
            </button>
          </div>
          <div class="poster-pager">
            <span>共 {{ filtered.length }} 个模板</span>
            <Pagination v-model:current="page" :total="filtered.length" :page-size="pageSize" size="small" :show-size-changer="false" />
            <Select v-model:value="pageSize" size="small" style="width:86px" :options="[{ value: 9, label: '9 / 页' }, { value: 18, label: '18 / 页' }]" @change="page = 1" />
          </div>
        </div>
        <div class="poster-right">
          <canvas ref="canvasRef" class="poster-preview" width="1080" height="1440"></canvas>
          <div class="poster-actions">
            <label class="brand-toggle"><StudioIcon name="brand" /><Switch v-model:checked="showBrand" size="small" />跑虫图标</label>
            <label class="bg-upload"><StudioIcon name="image" />更换背景<input type="file" accept="image/*" hidden @change="pickBg"></label>
            <Button v-if="customBg" @click="customBg = null">恢复背景</Button>
            <Button type="primary" class="download-btn" @click="download"><StudioIcon name="save" />下载 PNG</Button>
          </div>
        </div>
      </div>
    </Spin>
  </Modal>
</template>
<style scoped>
.poster-share{display:flex;gap:22px;align-items:flex-start}.poster-left{width:540px;flex-shrink:0}.poster-right{flex:1;min-width:0;position:sticky;top:0}
.poster-cats{display:flex;gap:6px;flex-wrap:nowrap;overflow-x:auto;margin-bottom:12px;padding-bottom:2px;scrollbar-width:none}
.poster-cats::-webkit-scrollbar{display:none}
.poster-cats button{border:1px solid var(--border);background:var(--surface);color:var(--text);border-radius:999px;padding:5px 14px;cursor:pointer;font-size:13px;white-space:nowrap;flex-shrink:0}
.poster-cats button.active{background:var(--accent,#16a34a);color:#fff;border-color:transparent}
.poster-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.poster-card{border:2px solid var(--border);border-radius:12px;background:var(--surface);padding:6px;cursor:pointer;text-align:left;color:var(--text)}
.poster-card.active{border-color:var(--accent,#16a34a)}
.poster-card canvas{width:100%;aspect-ratio:3/4;border-radius:8px;display:block}
.poster-card span{display:inline-block;max-width:calc(100% - 64px);vertical-align:bottom;font-size:13px;font-weight:600;margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.poster-card small{color:var(--muted);font-size:11px;margin-left:6px}
.poster-pager{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-top:14px;font-size:13px;color:var(--muted)}
.poster-preview{width:100%;aspect-ratio:3/4;border-radius:12px;border:1px solid var(--border);display:block}
.poster-actions{display:flex;gap:10px;margin-top:12px;align-items:stretch}
.poster-actions>*{flex:1;display:inline-flex;align-items:center;justify-content:center;gap:6px;height:38px;font-size:14px;border-radius:8px}
.poster-actions svg{width:17px;height:17px;flex-shrink:0}
.brand-toggle{border:1px solid var(--border);cursor:pointer;white-space:nowrap}
.poster-card em{font-style:normal;font-size:11px;color:#fff;background:var(--accent,#16a34a);border-radius:999px;padding:1px 7px;margin-left:6px;vertical-align:1px}
.bg-upload{border:1px solid var(--border);cursor:pointer;white-space:nowrap}
.bg-upload:hover,.brand-toggle:hover{border-color:var(--accent,#16a34a);color:var(--accent,#16a34a)}
.download-btn{font-weight:600}
@media(max-width:900px){.poster-share{flex-direction:column}.poster-right{width:100%}.poster-grid{grid-template-columns:repeat(2,1fr)}}
</style>
