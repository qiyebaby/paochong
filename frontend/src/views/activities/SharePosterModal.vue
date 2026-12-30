<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import { Button, Empty, Modal, Pagination, Spin, Switch, message } from 'ant-design-vue';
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
  <Modal :open="open" title="分享海报" width="1040px" wrap-class-name="poster-modal-wrap" :style="{ maxWidth: '96vw', top: '12px', paddingBottom: '12px' }" :footer="null" @cancel="emit('update:open', false)">
    <Spin :spinning="loading">
      <Empty v-if="!loading && !templates.length" description="暂无可用海报模板，请管理员在后台添加" />
      <div v-if="templates.length" class="poster-share">
        <div class="poster-left">
          <div class="poster-section-title">选择模板</div>
          <div class="poster-cats">
            <button v-for="c in categories" :key="c" :class="{ active: category === c }" @click="category = c">{{ c }}</button>
          </div>
          <div class="poster-grid" :class="{ dense: pageSize === 18 }">
            <button v-for="t in visible" :key="t.id" class="poster-card" :class="{ active: selected?.id === t.id }" @click="choose(t)">
              <canvas :ref="(el: any) => { if (el) thumbRefs.set(t.id, el); }" width="1080" height="1440"></canvas>
              <span>{{ t.name }}<em v-if="selected?.id === t.id">默认</em></span><small>{{ t.category }}</small>
            </button>
          </div>
          <div class="records-pagination poster-pager">
            <Pagination v-model:current="page" v-model:page-size="pageSize" :total="filtered.length"
              :show-total="(total: number, range: [number, number]) => total ? '共 ' + total + ' 个模板 · 当前 ' + range[0] + '–' + range[1] + ' 个' : '共 0 个模板'"
              show-size-changer show-quick-jumper :page-size-options="['9', '18']" @change="drawThumbs" />
          </div>
        </div>
        <div class="poster-right">
          <div class="poster-section-title">海报预览</div>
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
:global(.poster-modal-wrap .ant-modal){max-height:calc(100dvh - 24px)}
:global(.poster-modal-wrap .ant-modal-content){max-height:calc(100dvh - 24px);display:flex;flex-direction:column;overflow:hidden}
:global(.poster-modal-wrap .ant-modal-header){flex-shrink:0;margin-bottom:10px}
:global(.poster-modal-wrap .ant-modal-body){flex:1;min-height:0;overflow:hidden;padding:0}
:global(.poster-modal-wrap .ant-spin-nested-loading),:global(.poster-modal-wrap .ant-spin-container){height:100%}
.poster-share{display:flex;gap:0;align-items:stretch;height:min(620px,calc(100dvh - 150px));min-height:420px;border:1px solid var(--border);border-radius:14px;overflow:hidden}
.poster-left{flex:1;min-width:0;display:flex;flex-direction:column;padding:14px;background:var(--soft,#f7f9f7)}
.poster-right{width:min(360px,42%);min-width:250px;flex-shrink:0;display:flex;flex-direction:column;padding:14px;background:var(--surface);border-left:1px solid var(--border)}
.poster-section-title{font-size:14px;font-weight:700;margin-bottom:10px;flex-shrink:0}
.poster-cats{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:10px;flex-shrink:0}
.poster-cats::-webkit-scrollbar{display:none}
.poster-cats button{border:1px solid var(--border);background:var(--surface);color:var(--text);border-radius:999px;padding:4px 13px;cursor:pointer;font-size:13px;line-height:20px;white-space:nowrap;flex-shrink:0}
.poster-cats button.active{background:var(--accent,#16a34a);color:#fff;border-color:transparent}
.poster-grid{flex:1;min-height:0;display:grid;grid-template-columns:repeat(3,1fr);grid-template-rows:repeat(3,minmax(0,1fr));gap:10px}
.poster-grid.dense{grid-template-columns:repeat(6,1fr)}
.poster-card{border:2px solid var(--border);border-radius:12px;background:var(--surface);padding:5px;cursor:pointer;text-align:left;color:var(--text);min-height:0;display:flex;flex-direction:column;overflow:hidden}
.poster-card.active{border-color:var(--accent,#16a34a)}
.poster-card canvas{flex:1;min-height:0;width:auto;max-width:100%;aspect-ratio:3/4;align-self:center;border-radius:8px;display:block}
.poster-card span{display:block;font-size:13px;line-height:18px;font-weight:600;margin-top:4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.poster-card small{color:var(--muted);font-size:11px;margin-left:6px;font-weight:400}
.poster-grid.dense .poster-card span{font-size:11px}.poster-grid.dense .poster-card small{display:none}
.poster-pager{flex-shrink:0;border-top:1px solid var(--border);padding:6px 3px 0;margin-top:10px;color:var(--text)}
.poster-pager :deep(.ant-pagination){display:flex;align-items:center;flex-wrap:wrap;gap:3px}
.poster-pager :deep(.ant-pagination-total-text){margin-right:auto;font-size:13px}
.poster-pager :deep(.ant-pagination-item){border-radius:6px}
.poster-pager :deep(.ant-pagination-item-active){background:var(--blue-soft,#e8f5e9);border-color:var(--accent,#16a34a)}
.poster-pager :deep(.ant-pagination-item-active a){color:var(--blue-text,#15803d)}
.poster-preview{flex:1;min-height:0;width:auto;max-width:100%;aspect-ratio:3/4;align-self:center;border-radius:12px;border:1px solid var(--border);display:block}
.poster-actions{display:flex;gap:10px;margin-top:10px;align-items:stretch;flex-shrink:0}
.poster-actions>*{flex:1;display:inline-flex;align-items:center;justify-content:center;gap:6px;height:38px;font-size:14px;border-radius:8px}
.poster-actions svg{width:17px;height:17px;flex-shrink:0}
.brand-toggle{border:1px solid var(--border);cursor:pointer;white-space:nowrap}
.poster-card em{font-style:normal;font-size:11px;color:#fff;background:var(--accent,#16a34a);border-radius:999px;padding:1px 7px;margin-left:6px;vertical-align:1px}
.bg-upload{border:1px solid var(--border);cursor:pointer;white-space:nowrap}
.bg-upload:hover,.brand-toggle:hover{border-color:var(--accent,#16a34a);color:var(--accent,#16a34a)}
.download-btn{font-weight:600}
@media(max-width:900px){.poster-share{gap:12px}.poster-right{width:38vw;min-width:210px}.poster-grid{gap:7px}.poster-actions{gap:6px}.poster-actions>*{font-size:12px;padding:0 4px}}
@media(max-height:640px){.poster-share{height:calc(100dvh - 132px);min-height:360px}.poster-actions>*{height:34px}}
</style>
