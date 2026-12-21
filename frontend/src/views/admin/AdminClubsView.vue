<script setup lang="ts">
import { onActivated, onMounted, ref } from 'vue';
import { Alert, Button, Drawer, Input, InputNumber, Modal, Pagination, Select, Switch, Table } from 'ant-design-vue';
import { adminClubApi, type AdminClub, type AdminClubDetail } from '../../api/admin';
import { clubTypeLabels, joinTypeLabels, roleLabels } from '../../api/club';
import { errorMessage } from '../../api/client';

const records = ref<AdminClub[]>([]);
const total = ref(0);
const page = ref(1);
const size = ref(10);
const keyword = ref('');
const status = ref<string>();
const pinnedFilter = ref<string>();
const sort = ref<string>();
const busy = ref(false);
const actingId = ref('');
const error = ref('');
const message = ref('');
const detail = ref<AdminClubDetail>();
const detailBusy = ref(false);
const dissolveTarget = ref<AdminClub>();
const dissolveName = ref('');
const dissolving = ref(false);

const columns = [
  { title: '跑团', key: 'club', width: 260 },
  { title: '团长', key: 'owner', width: 150 },
  { title: '成员数', key: 'members', width: 90 },
  { title: '置顶', key: 'pinned', width: 90 },
  { title: '热度值', key: 'heat', width: 170 },
  { title: '状态', key: 'status', width: 100 },
  { title: '创建时间', key: 'created', width: 170 },
  { title: '操作', key: 'actions', width: 150 },
];
const memberColumns = [
  { title: '成员', key: 'member' },
  { title: '跑友编码', key: 'code', width: 130 },
  { title: '角色', key: 'role', width: 90 },
  { title: '状态', key: 'status', width: 90 },
  { title: '加入时间', key: 'joined', width: 160 },
];

function date(value: string | null) {
  return value ? new Date(value).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false }) : '—';
}
function clubOf(value: unknown): AdminClub | undefined {
  const id = value && typeof value === 'object' && 'id' in value ? String(value.id) : '';
  return records.value.find(item => item.id === id);
}

async function load() {
  busy.value = true;
  error.value = '';
  try {
    const data = await adminClubApi.list(page.value, size.value, keyword.value.trim(), status.value,
      pinnedFilter.value === undefined ? undefined : pinnedFilter.value === 'true', sort.value);
    records.value = data.records;
    total.value = data.total;
  } catch (cause) {
    error.value = errorMessage(cause);
  } finally {
    busy.value = false;
  }
}
function query() { page.value = 1; void load(); }
function reset() {
  keyword.value = ''; status.value = undefined; pinnedFilter.value = undefined; sort.value = undefined;
  query();
}
function paginate(next: number, nextSize: number) {
  page.value = nextSize !== size.value ? 1 : next;
  size.value = nextSize;
  void load();
}

async function togglePin(value: unknown, checked: boolean) {
  const club = clubOf(value);
  if (!club || actingId.value) return;
  actingId.value = club.id;
  error.value = '';
  try {
    const updated = await adminClubApi.pin(club.id, checked);
    Object.assign(club, updated);
    message.value = checked ? `「${club.name}」已置顶，广场推荐将优先展示` : `「${club.name}」已取消置顶`;
    await load();
  } catch (cause) {
    error.value = errorMessage(cause);
    await load();
  } finally {
    actingId.value = '';
  }
}

async function saveHeat(value: unknown) {
  const club = clubOf(value);
  if (!club || actingId.value) return;
  const heat = Math.max(0, Math.min(100000, Math.round(Number(club.heatValue) || 0)));
  actingId.value = club.id;
  error.value = '';
  try {
    const updated = await adminClubApi.heat(club.id, heat);
    Object.assign(club, updated);
    message.value = `「${club.name}」热度已设为 ${updated.heatValue}`;
    await load();
  } catch (cause) {
    error.value = errorMessage(cause);
  } finally {
    actingId.value = '';
  }
}

async function openDetail(value: unknown) {
  const club = clubOf(value);
  if (!club) return;
  detailBusy.value = true;
  error.value = '';
  try {
    detail.value = await adminClubApi.detail(club.id);
  } catch (cause) {
    error.value = errorMessage(cause);
  } finally {
    detailBusy.value = false;
  }
}

function openDissolve(value: unknown) {
  const club = clubOf(value);
  if (!club) return;
  dissolveTarget.value = club;
  dissolveName.value = '';
}
async function submitDissolve() {
  if (!dissolveTarget.value || dissolving.value) return;
  if (dissolveName.value.trim() !== dissolveTarget.value.name) return;
  dissolving.value = true;
  error.value = '';
  try {
    const result = await adminClubApi.dissolve(dissolveTarget.value.id, dissolveName.value.trim());
    message.value = result.message;
    dissolveTarget.value = undefined;
    dissolveName.value = '';
    detail.value = undefined;
    await load();
  } catch (cause) {
    error.value = errorMessage(cause);
  } finally {
    dissolving.value = false;
  }
}

onMounted(load);
onActivated(() => { if (records.value.length) void load(); });
</script>

<template>
  <div class="admin-heading">
    <div>
      <h1>跑团管理</h1>
      <p>维护全站跑团：置顶与热度影响跑团广场推荐排序（置顶优先，其次热度，再活跃度）。</p>
    </div>
    <span class="tag blue">{{ total }} 个跑团</span>
  </div>
  <Alert v-if="error" type="error" show-icon :message="error" class="page-alert" />
  <Alert v-if="message" type="success" show-icon :message="message" closable class="page-alert" @close="message = ''" />
  <form class="panel admin-query" @submit.prevent="query">
    <Input v-model:value="keyword" placeholder="搜索名称、编码、地区或团长" allow-clear />
    <Select v-model:value="status" placeholder="全部状态" allow-clear
      :options="[{ value: 'ACTIVE', label: '正常' }, { value: 'DISSOLVED', label: '已解散' }]" />
    <Select v-model:value="pinnedFilter" placeholder="置顶筛选" allow-clear
      :options="[{ value: 'true', label: '已置顶' }, { value: 'false', label: '未置顶' }]" />
    <Select v-model:value="sort" placeholder="排序：推荐" allow-clear
      :options="[
        { value: 'RECOMMEND', label: '推荐（置顶/热度）' },
        { value: 'HEAT', label: '热度值' },
        { value: 'MEMBERS', label: '成员最多' },
        { value: 'CREATED', label: '创建时间' },
      ]" />
    <Button type="primary" html-type="submit">查询</Button>
    <Button @click="reset">重置</Button>
  </form>

  <section class="panel admin-panel">
    <Table :columns="columns" :data-source="records" row-key="id" :loading="busy"
      :pagination="false" :scroll="{ x: 1180 }" size="middle">
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'club'">
          <div class="admin-user-name">
            <strong>{{ record.name }}<span v-if="record.pinned" class="pinned-badge">置顶</span></strong>
            <small>{{ record.clubCode }}<template v-if="record.region"> · {{ record.region }}</template>
              · {{ clubTypeLabels[record.clubType] ?? record.clubType }} · {{ joinTypeLabels[record.joinType] ?? record.joinType }}</small>
          </div>
        </template>
        <template v-else-if="column.key === 'owner'">
          <div class="admin-user-name"><strong>{{ record.ownerNickname }}</strong><small>{{ record.ownerUsername }}</small></div>
        </template>
        <template v-else-if="column.key === 'members'">{{ record.memberCount }} 人</template>
        <template v-else-if="column.key === 'pinned'">
          <Switch :checked="record.pinned" :loading="actingId === record.id"
            @change="(checked) => togglePin(record, checked === true)" />
        </template>
        <template v-else-if="column.key === 'heat'">
          <div class="heat-cell">
            <InputNumber v-model:value="record.heatValue" :min="0" :max="100000" :step="10"
              :disabled="actingId === record.id" @press-enter="saveHeat(record)" />
            <Button type="link" :loading="actingId === record.id" @click="saveHeat(record)">保存</Button>
          </div>
        </template>
        <template v-else-if="column.key === 'status'">
          <span class="tag" :class="record.status === 'ACTIVE' ? 'success' : 'neutral'">
            {{ record.status === 'ACTIVE' ? '正常' : '已解散' }}
          </span>
        </template>
        <template v-else-if="column.key === 'created'">{{ date(record.createdAt) }}</template>
        <template v-else-if="column.key === 'actions'">
          <Button type="link" @click="openDetail(record)">查看</Button>
          <Button type="link" danger @click="openDissolve(record)">解散</Button>
        </template>
      </template>
    </Table>
    <div class="admin-pagination">
      <Pagination :current="page" :page-size="size" :total="total" show-size-changer
        :show-total="(value: number) => '共 ' + value + ' 个跑团'" @change="paginate" />
    </div>
  </section>

  <Drawer :open="!!detail" :title="detail ? '跑团详情 · ' + detail.club.name : '跑团详情'"
    :width="720" @close="detail = undefined">
    <div v-if="detail" class="club-detail">
      <dl class="club-meta">
        <div><dt>跑团编码</dt><dd>{{ detail.club.clubCode }}</dd></div>
        <div><dt>团长</dt><dd>{{ detail.club.ownerNickname }}（{{ detail.club.ownerUsername }}）</dd></div>
        <div><dt>地区</dt><dd>{{ detail.club.region || '—' }}</dd></div>
        <div><dt>类型 / 加入方式</dt><dd>{{ clubTypeLabels[detail.club.clubType] ?? detail.club.clubType }} / {{ joinTypeLabels[detail.club.joinType] ?? detail.club.joinType }}</dd></div>
        <div><dt>成员数</dt><dd>{{ detail.club.memberCount }} 人</dd></div>
        <div><dt>置顶 / 热度</dt><dd>{{ detail.club.pinned ? '已置顶' : '未置顶' }} / {{ detail.club.heatValue }}</dd></div>
        <div><dt>创建时间</dt><dd>{{ date(detail.club.createdAt) }}</dd></div>
        <div><dt>状态</dt><dd>{{ detail.club.status === 'ACTIVE' ? '正常' : '已解散' }}</dd></div>
      </dl>
      <p v-if="detail.club.description" class="club-text"><strong>简介：</strong>{{ detail.club.description }}</p>
      <p v-if="detail.club.announcement" class="club-text"><strong>公告：</strong>{{ detail.club.announcement }}</p>
      <h3>成员列表（{{ detail.members.length }}）</h3>
      <Table :columns="memberColumns" :data-source="detail.members" row-key="userId"
        :loading="detailBusy" :pagination="false" size="small" :scroll="{ x: 640 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'member'">
            <div class="admin-user-name">
              <strong>{{ record.nickname }}<span v-if="record.ai" class="ai-badge">AI</span></strong>
              <small>{{ record.username }}</small>
            </div>
          </template>
          <template v-else-if="column.key === 'code'">{{ record.runnerCode || '—' }}</template>
          <template v-else-if="column.key === 'role'">{{ roleLabels[record.role] ?? record.role }}</template>
          <template v-else-if="column.key === 'status'">
            {{ record.status === 'ACTIVE' ? '在团' : record.status === 'LEFT' ? '已退出' : '已移除' }}
          </template>
          <template v-else-if="column.key === 'joined'">{{ date(record.joinedAt) }}</template>
        </template>
      </Table>
    </div>
  </Drawer>

  <Modal :open="!!dissolveTarget" title="解散跑团" ok-text="确认解散" cancel-text="取消"
    :ok-button-props="{ danger: true, disabled: !dissolveTarget || dissolveName.trim() !== dissolveTarget.name }"
    :confirm-loading="dissolving" @ok="submitDissolve" @cancel="dissolveTarget = undefined">
    <p class="dissolve-note">
      解散后「{{ dissolveTarget?.name }}」的 {{ dissolveTarget?.memberCount }} 名成员将被移出，
      跑团动态、排行榜、申请与邀请一并清除且不可恢复；成员的运动记录不受影响。
      请输入完整跑团名称确认：
    </p>
    <Input v-model:value="dissolveName" :placeholder="dissolveTarget?.name" @press-enter="submitDissolve" />
  </Modal>
</template>

<style scoped>
.pinned-badge {
  margin-left: 8px; padding: 1px 7px; border-radius: 999px;
  background: #fef3c7; color: #b45309; font-size: 11px; font-weight: 600; vertical-align: 1px;
}
.heat-cell { display: flex; align-items: center; gap: 2px; }
.heat-cell :deep(.ant-input-number) { width: 96px; }
.club-detail h3 { margin: 20px 0 12px; font-size: 15px; }
.club-meta {
  display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px 20px; margin: 0;
  padding: 16px; border: 1px solid var(--border); border-radius: 10px; background: var(--soft);
}
.club-meta dt { color: var(--muted); font-size: 12px; margin-bottom: 2px; }
.club-meta dd { margin: 0; font-size: 13px; font-weight: 550; overflow-wrap: anywhere; }
.club-text { margin-top: 14px; font-size: 13px; line-height: 1.7; }
.ai-badge {
  margin-left: 6px; padding: 0 5px; border-radius: 4px;
  background: var(--blue-soft); color: var(--blue-text); font-size: 10px; font-weight: 600;
}
.dissolve-note { margin-bottom: 14px; font-size: 13px; line-height: 1.8; }
</style>
