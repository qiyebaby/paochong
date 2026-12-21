<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { message, Modal, Button as AButton, Input as AInput, Table as ATable, TableColumn as ATableColumn, Drawer as ADrawer, Form as AForm, FormItem as AFormItem } from 'ant-design-vue';
import { raceApi, type Race } from '../../api/race';
import { errorMessage } from '../../api/client';

const races = ref<Race[]>([]);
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
function openCreate() {
  editingId.value = null;
  fields.forEach(f => form[f.key] = undefined);
  drawerOpen.value = true;
}
function openEdit(race: Race) {
  editingId.value = race.id;
  fields.forEach(f => form[f.key] = (race as unknown as Record<string, string | number | undefined>)[f.key]);
  drawerOpen.value = true;
}
async function save() {
  const data: Record<string, unknown> = {};
  fields.forEach(f => { const v = form[f.key]; data[f.key] = v === '' || v === undefined ? null : (f.type === 'number' ? Number(v) : v); });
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
onMounted(load);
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
    <a-table :data-source="races" row-key="id" :pagination="{ pageSize: 20 }">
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
</style>
