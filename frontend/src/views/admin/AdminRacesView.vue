<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { message, Modal, Button as AButton, Input as AInput, Table as ATable, TableColumn as ATableColumn, Drawer as ADrawer, Form as AForm, FormItem as AFormItem } from 'ant-design-vue';
import { raceApi, type Race, type RaceSyncLog } from '../../api/race';
import { errorMessage } from '../../api/client';

const races = ref<Race[]>([]);
const syncLogs = ref<RaceSyncLog[]>([]);
const syncing = ref(false);
const keyword = ref('');
const drawerOpen = ref(false);
const editingId = ref<number | null>(null);
const form = reactive<Record<string, string | number | undefined>>({});

const fields: { key: string; label: string; type?: string }[] = [
  { key: 'name', label: '赛事全称 *' }, { key: 'shortName', label: '简称' }, { key: 'edition', label: '届次' },
  { key: 'raceDate', label: '比赛日期', type: 'date' }, { key: 'startTime', label: '起跑时间（如 07:30）' },
  { key: 'province', label: '省份' }, { key: 'city', label: '城市' }, { key: 'district', label: '区县' },
  { key: 'startPoint', label: '起点' }, { key: 'finishPoint', label: '终点' },
  { key: 'events', label: '项目（全程马拉松、半程马拉松）' }, { key: 'scale', label: '规模（人）', type: 'number' },
  { key: 'levelWa', label: '世界田联标牌' }, { key: 'levelCaa', label: '田协等级 A/B/C' },
  { key: 'statusOverride', label: '状态覆盖（延期/取消/抽签中/待缴费）' },
  { key: 'registrationStart', label: '报名开始', type: 'date' }, { key: 'registrationEnd', label: '报名截止', type: 'date' },
  { key: 'lotteryDate', label: '抽签日期', type: 'date' }, { key: 'paymentDeadline', label: '缴费截止', type: 'date' },
  { key: 'entryFee', label: '报名费' }, { key: 'officialWebsite', label: '组委会官网' },
  { key: 'registrationUrl', label: '官方报名链接' }, { key: 'routeMapUrl', label: '官方路线图链接' },
  { key: 'statusNote', label: '待确认/警示说明' }, { key: 'sourceUrl', label: '核实来源链接' },
];

async function load() {
  try { races.value = await raceApi.adminList(keyword.value); }
  catch (e) { message.error(errorMessage(e)); }
}
async function loadSyncLogs() {
  try { syncLogs.value = await raceApi.adminSyncLogs(); }
  catch (e) { message.error(errorMessage(e)); }
}
async function manualSync() {
  syncing.value = true;
  try {
    const log = await raceApi.adminSync();
    if (log.message?.startsWith('同步失败')) message.error(log.message);
    else message.success(`同步完成：核查 ${log.checkedCount} 场，链接可达 ${log.reachableCount} 个，状态变化 ${log.statusChanges} 处`);
    await loadSyncLogs();
    await load();
  } catch (e) { message.error(errorMessage(e)); }
  finally { syncing.value = false; }
}
function openCreate() {
  editingId.value = null;
  fields.forEach(f => form[f.key] = undefined);
  form.imageUrl = undefined;
  drawerOpen.value = true;
}
function openEdit(race: Race) {
  editingId.value = race.id;
  fields.forEach(f => form[f.key] = (race as unknown as Record<string, string | number | undefined>)[f.key]);
  form.imageUrl = race.imageUrl;
  drawerOpen.value = true;
}
async function save() {
  const data: Record<string, unknown> = {};
  fields.forEach(f => { const v = form[f.key]; data[f.key] = v === '' || v === undefined ? null : (f.type === 'number' ? Number(v) : v); });
  data.imageUrl = form.imageUrl || null;
  try {
    if (editingId.value) await raceApi.adminUpdate(editingId.value, data);
    else await raceApi.adminCreate(data);
    message.success('已保存'); drawerOpen.value = false; await load();
  } catch (e) { message.error(errorMessage(e)); }
}
function remove(race: Race) {
  Modal.confirm({
    title: `删除「${race.name}」？`, content: '赛事、公告与用户收藏将一并删除，不可恢复。',
    okType: 'danger', onOk: async () => { await raceApi.adminDelete(race.id); message.success('已删除'); await load(); },
  });
}
function pickImage(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  if (!file.type.startsWith('image/')) { message.warning('请选择图片文件'); return; }
  const url = URL.createObjectURL(file);
  const img = new Image();
  img.onload = () => {
    const canvas = document.createElement('canvas');
    canvas.width = 640; canvas.height = 360;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    const scale = Math.max(640 / img.width, 360 / img.height);
    const w = img.width * scale, h = img.height * scale;
    ctx.drawImage(img, (640 - w) / 2, (360 - h) / 2, w, h);
    form.imageUrl = canvas.toDataURL('image/jpeg', 0.82);
    URL.revokeObjectURL(url);
  };
  img.onerror = () => message.warning('图片读取失败');
  img.src = url;
}
onMounted(() => { load(); loadSyncLogs(); });
</script>

<template>
  <div class="admin-races">
    <header>
      <h1>赛事管理</h1>
      <span class="tools">
        <a-input v-model:value="keyword" placeholder="搜索赛事、城市" allow-clear style="width:200px" @press-enter="load" @change="load" />
        <a-button type="primary" @click="openCreate">新增赛事</a-button>
      </span>
    </header>
    <section class="sync-panel">
      <div class="sync-head">
        <div>
          <strong>赛事数据同步</strong>
          <p>赛事内容（日期、报名时间、公告等）更新走人工/AI 检索官方来源后录入；自动同步只核查已配置官方链接的可达性与报名状态推导，不抓取、不改写赛事内容。每周一凌晨自动核查一次，也可手动触发。</p>
        </div>
        <a-button type="primary" :loading="syncing" @click="manualSync">手动同步</a-button>
      </div>
      <a-table :data-source="syncLogs" row-key="id" size="small" :pagination="false"
        :locale="{ emptyText: '暂无同步记录，点「手动同步」核查一次。' }">
        <a-table-column title="时间">
          <template #default="{ record }">{{ record.triggeredAt?.replace('T', ' ').slice(0, 16) }}</template>
        </a-table-column>
        <a-table-column title="触发">
          <template #default="{ record }">{{ record.triggerType === 'WEEKLY' ? '每周自动' : '手动' }}</template>
        </a-table-column>
        <a-table-column title="核查场次" data-index="checkedCount" />
        <a-table-column title="链接可达" data-index="reachableCount" />
        <a-table-column title="状态变化" data-index="statusChanges" />
        <a-table-column title="结果说明" data-index="message" />
      </a-table>
    </section>
    <a-table :data-source="races" row-key="id" :pagination="{ pageSize: 20, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 场' }">
      <a-table-column title="图片" width="92">
        <template #default="{ record }"><img v-if="record.imageUrl" :src="record.imageUrl" class="race-thumb" alt="" /><span v-else class="no-image">默认图</span></template>
      </a-table-column>
      <a-table-column title="赛事" data-index="name" />
      <a-table-column title="日期" data-index="raceDate" />
      <a-table-column title="城市" data-index="city" />
      <a-table-column title="等级">
        <template #default="{ record }">{{ [record.levelCaa ? '田协' + record.levelCaa + '类' : '', record.levelWa].filter(Boolean).join(' ') || '-' }}</template>
      </a-table-column>
      <a-table-column title="报名状态" data-index="status" />
      <a-table-column title="核实时间">
        <template #default="{ record }">{{ record.sourceVerifiedAt?.slice(0, 10) ?? '-' }}</template>
      </a-table-column>
      <a-table-column title="操作">
        <template #default="{ record }">
          <a-button size="small" type="link" @click="openEdit(record)">编辑</a-button>
          <a-button size="small" type="link" danger @click="remove(record)">删除</a-button>
        </template>
      </a-table-column>
    </a-table>
    <a-drawer v-model:open="drawerOpen" :title="editingId ? '编辑赛事' : '新增赛事'" width="520">
      <a-form layout="vertical">
        <a-form-item label="赛事图片（城市地标横图，自动裁剪 640×360）">
          <div class="image-row">
            <img v-if="form.imageUrl" :src="form.imageUrl as string" class="image-preview" alt="" />
            <div v-else class="image-empty">无图片时列表显示默认马拉松图</div>
            <label class="upload-button">上传图片<input type="file" accept="image/*" hidden @change="pickImage" /></label>
            <a-button v-if="form.imageUrl" type="link" danger @click="form.imageUrl = undefined">移除</a-button>
          </div>
          <a-input v-model:value="form.imageUrl as string" placeholder="或粘贴图片链接 https://…" style="margin-top:8px" />
        </a-form-item>
        <a-form-item v-for="f in fields" :key="f.key" :label="f.label">
          <a-input v-model:value="form[f.key] as string" :type="f.type === 'date' ? 'date' : f.type === 'number' ? 'number' : 'text'" />
        </a-form-item>
      </a-form>
      <template #footer>
        <a-button @click="drawerOpen = false">取消</a-button>
        <a-button type="primary" style="margin-left:8px" @click="save">保存</a-button>
      </template>
    </a-drawer>
  </div>
</template>

<style scoped>
.admin-races header{display:flex;justify-content:space-between;align-items:center;margin-bottom:14px}
.admin-races h1{margin:0;font-size:22px}
.tools{display:flex;gap:8px}
.sync-panel{border:1px solid var(--border,#e5e7eb);border-radius:12px;padding:14px 16px;margin-bottom:14px;background:var(--surface,#fff)}
.sync-head{display:flex;justify-content:space-between;align-items:flex-start;gap:16px;margin-bottom:10px}
.sync-head p{margin:4px 0 0;color:var(--muted,#5b6f62);font-size:13px;max-width:760px}
.sync-head .ant-btn{flex-shrink:0}
.race-thumb{width:72px;aspect-ratio:16/9;object-fit:cover;border-radius:6px}
.no-image{color:var(--muted,#84938a);font-size:12px}
.image-row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.image-preview{width:192px;aspect-ratio:16/9;object-fit:cover;border-radius:8px}
.image-empty{width:192px;aspect-ratio:16/9;display:flex;align-items:center;justify-content:center;border:1px dashed var(--border,#d9d9d9);border-radius:8px;color:var(--muted,#84938a);font-size:12px;text-align:center;padding:8px}
.upload-button{display:inline-flex;align-items:center;height:32px;padding:0 14px;border:1px solid var(--border,#d9d9d9);border-radius:8px;cursor:pointer;background:var(--surface,#fff)}
</style>
