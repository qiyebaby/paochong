<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { Alert, Button, Input, Select, Spin, Table, TableColumn, message as toast } from 'ant-design-vue';
import { errorMessage } from '../../api/client';
import { raceApi, type Race } from '../../api/race';
import {
  AI_RACE_FIELDS, aiRaceApi, aiRaceFieldLabel, formatConfidence, isTrustedRow,
  type AiChatMessage, type AiCompleteResult, type AiModelSettings, type AiProposalRow,
  type AiRaceLog, type AiSearchRace, type AiSearchResult,
} from '../../api/aiRace';
import AiRaceProposalTable from './AiRaceProposalTable.vue';

const activeTab = ref<'search' | 'complete' | 'chat'>('search');

// ---- 模型配置状态：未配置明确引导去系统配置；读取失败不冒充未配置 ----
const model = ref<AiModelSettings>();
const modelError = ref('');
const modelLoading = ref(false);
const configured = computed(() => model.value?.configured === true);
async function loadModel() {
  if (modelLoading.value) return;
  modelLoading.value = true; modelError.value = '';
  try { model.value = await aiRaceApi.modelSettings(); }
  catch (e) { modelError.value = errorMessage(e); }
  finally { modelLoading.value = false; }
}

// ---- 真实等待计时：只显示已用秒数，不造假进度 ----
function useElapsed() {
  const seconds = ref(0);
  let timer: ReturnType<typeof setInterval> | undefined;
  const start = () => {
    seconds.value = 0;
    const began = Date.now();
    timer = setInterval(() => { seconds.value = Math.floor((Date.now() - began) / 1000); }, 500);
  };
  const stop = () => { if (timer) clearInterval(timer); timer = undefined; };
  onBeforeUnmount(stop);
  return { seconds, start, stop };
}
const searchElapsed = useElapsed();
const completeElapsed = useElapsed();
const chatElapsed = useElapsed();

// ================= 智能检索 =================
const prompt = ref('');
const searching = ref(false);
const searchResult = ref<AiSearchResult>();
interface SearchCard { race: AiSearchRace; creating: boolean; createdId: number | null; duplicate: boolean }
const searchCards = ref<SearchCard[]>([]);
const promptExamples = [
  '2027年3月广东有哪些马拉松',
  '查找2026上海马拉松的报名时间和官网',
  '下半年华东地区全马赛事，规模万人以上',
];
async function runSearch() {
  const text = prompt.value.trim();
  if (!text || searching.value) return;
  searching.value = true; searchResult.value = undefined; searchCards.value = [];
  searchElapsed.start();
  try {
    const result = await aiRaceApi.search(text);
    searchResult.value = result;
    searchCards.value = result.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
    if (!result.races.length) toast.warning(result.message || '未识别到赛事，可换个说法再试', 6);
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { searching.value = false; searchElapsed.stop(); }
}
function visibleFields(race: AiSearchRace) {
  return AI_RACE_FIELDS
    .map(f => ({ ...f, value: race.fields[f.key], source: race.fieldSources?.[f.key] }))
    .filter(f => f.value !== null && f.value !== undefined && String(f.value).trim() !== '');
}
async function createFromCard(card: SearchCard) {
  if (card.creating || card.createdId) return;
  card.creating = true;
  try {
    const result = await aiRaceApi.create(card.race.fields);
    card.createdId = result.raceId; card.duplicate = result.duplicate;
    toast.success(result.duplicate
      ? `库中已有该赛事（#${result.raceId}），未重复入库`
      : `已入库：${String(card.race.fields.name ?? '赛事')}（#${result.raceId}）`);
    void loadLogs(); void loadRaces();
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { card.creating = false; }
}
function goComplete(raceId: number) {
  activeTab.value = 'complete';
  selectedRaceId.value = raceId;
}

// ================= 数据补全 =================
const races = ref<Race[]>([]);
const racesLoading = ref(false);
const selectedRaceId = ref<number>();
const completing = ref(false);
const proposal = ref<AiCompleteResult>();
const proposalSelected = ref<string[]>([]);
const applying = ref(false);
const appliedDone = ref(false);
const raceOptions = computed(() => races.value.map(r => ({
  value: r.id,
  label: `${r.name}${r.raceDate ? ' · ' + r.raceDate : ''}${r.city ? ' · ' + r.city : ''}`,
})));
async function loadRaces() {
  if (racesLoading.value) return;
  racesLoading.value = true;
  try { races.value = await raceApi.adminList(); }
  catch (e) { toast.error(errorMessage(e)); }
  finally { racesLoading.value = false; }
}
async function runComplete() {
  if (!selectedRaceId.value || completing.value) return;
  completing.value = true; proposal.value = undefined; proposalSelected.value = []; appliedDone.value = false;
  completeElapsed.start();
  try {
    const result = await aiRaceApi.complete(selectedRaceId.value);
    proposal.value = result;
    proposalSelected.value = result.rows.filter(isTrustedRow).map(r => r.field);
    if (!result.rows.length) toast.warning(result.message || '没有查到可补全的字段', 6);
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { completing.value = false; completeElapsed.stop(); }
}
async function applyProposal(token: string, fields: string[]): Promise<boolean> {
  const result = await aiRaceApi.apply(token, fields);
  if (result.alreadyApplied) toast.warning('该提案已应用过，未重复写入');
  else toast.success(`已应用 ${result.appliedFields.length} 个字段：${result.appliedFields.map(aiRaceFieldLabel).join('、')}`, 6);
  void loadLogs(); void loadRaces();
  return true;
}
async function applyComplete() {
  if (!proposal.value || !proposalSelected.value.length || applying.value) return;
  applying.value = true;
  try {
    await applyProposal(proposal.value.proposalToken, [...proposalSelected.value]);
    appliedDone.value = true; proposalSelected.value = [];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { applying.value = false; }
}

// ================= AI 对话 =================
interface ChatEntry {
  role: 'user' | 'assistant'; content: string;
  proposalToken?: string | null; rows?: AiProposalRow[]; selected: string[];
  applying?: boolean; applied?: boolean;
  cards?: SearchCard[];
}
const chatEntries = ref<ChatEntry[]>([]);
const chatInput = ref('');
const chatting = ref(false);
async function sendChat() {
  const text = chatInput.value.trim();
  if (!text || chatting.value) return;
  chatInput.value = '';
  chatEntries.value = [...chatEntries.value, { role: 'user', content: text, selected: [] }];
  chatting.value = true; chatElapsed.start();
  try {
    const history: AiChatMessage[] = chatEntries.value.map(e => ({ role: e.role, content: e.content }));
    const result = await aiRaceApi.chat(history);
    const entry: ChatEntry = { role: 'assistant', content: result.reply || '（无回复内容）', selected: [] };
    if (result.proposalToken && result.rows?.length) {
      entry.proposalToken = result.proposalToken;
      entry.rows = result.rows;
      entry.selected = result.rows.filter(isTrustedRow).map(r => r.field);
    }
    if (result.races?.length)
      entry.cards = result.races.map(race => ({ race, creating: false, createdId: null, duplicate: false }));
    chatEntries.value = [...chatEntries.value, entry];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { chatting.value = false; chatElapsed.stop(); }
}
async function applyChatProposal(entry: ChatEntry) {
  if (!entry.proposalToken || !entry.selected.length || entry.applying || entry.applied) return;
  entry.applying = true;
  try {
    await applyProposal(entry.proposalToken, [...entry.selected]);
    entry.applied = true; entry.selected = [];
  } catch (e) { toast.error(errorMessage(e), 6); }
  finally { entry.applying = false; }
}

// ================= 操作日志 =================
const logs = ref<AiRaceLog[]>([]);
const logsLoading = ref(false);
async function loadLogs() {
  if (logsLoading.value) return;
  logsLoading.value = true;
  try { logs.value = await aiRaceApi.logs(100); }
  catch (e) { toast.error(errorMessage(e)); }
  finally { logsLoading.value = false; }
}

onMounted(() => { void loadModel(); void loadRaces(); void loadLogs(); });
</script>

<template>
  <div class="ai-race">
    <div class="admin-heading">
      <div><h1>AI 赛事助手</h1><p>用自然语言检索赛事、补全已有赛事数据，所有写入都需管理员确认。</p></div>
      <span v-if="model" class="tag" :class="configured ? 'success' : 'warn'">
        {{ configured ? '模型已配置' + (model.model ? ' · ' + model.model : '') : '模型未配置' }}
      </span>
    </div>

    <Alert v-if="modelError" type="error" show-icon class="page-alert"
      :message="'读取 AI 模型配置失败：' + modelError">
      <template #action><Button size="small" :loading="modelLoading" @click="loadModel">重试</Button></template>
    </Alert>
    <Alert v-else-if="model && !configured" type="warning" show-icon class="page-alert"
      message="尚未配置 AI 模型，智能检索、数据补全与 AI 对话暂不可用。请先到系统配置的「AI 模型」页签填写接口地址、Key 与模型名。">
      <template #action>
        <RouterLink to="/admin/settings?tab=ai-model"><Button size="small" type="primary">去系统配置</Button></RouterLink>
      </template>
    </Alert>

    <div class="race-tabs" role="tablist">
      <button role="tab" :class="{ on: activeTab === 'search' }" @click="activeTab = 'search'">智能检索</button>
      <button role="tab" :class="{ on: activeTab === 'complete' }" @click="activeTab = 'complete'">数据补全</button>
      <button role="tab" :class="{ on: activeTab === 'chat' }" @click="activeTab = 'chat'">AI 对话</button>
    </div>

    <!-- 智能检索 -->
    <template v-if="activeTab === 'search'">
      <section class="panel section">
        <div class="search-row">
          <Input.TextArea v-model:value="prompt" :rows="2" :disabled="searching"
            placeholder="用一句话描述要找的赛事，如：2027年3月广东有哪些马拉松、查找2026上海马拉松报名时间"
            @keydown.enter.exact.prevent="runSearch" />
          <Button type="primary" size="large" :loading="searching" :disabled="!configured || !prompt.trim()"
            @click="runSearch">智能检索</Button>
        </div>
        <div class="examples">
          <span>试试：</span>
          <button v-for="ex in promptExamples" :key="ex" type="button" :disabled="searching"
            @click="prompt = ex">{{ ex }}</button>
        </div>
        <p v-if="searching" class="waiting">
          <Spin size="small" /> 正在联网检索并核对来源，已等待 {{ searchElapsed.seconds.value }} 秒，复杂检索可能需要一两分钟，请勿重复点击。
        </p>
      </section>

      <template v-if="searchResult && !searching">
        <section class="panel section">
          <div class="counts">
            <span>来源 <strong>{{ searchResult.sourceCount }}</strong></span>
            <span>识别赛事 <strong>{{ searchResult.identifiedCount }}</strong></span>
            <span>已确认 <strong>{{ searchResult.confirmedCount }}</strong></span>
            <span>待确认 <strong>{{ searchResult.pendingCount }}</strong></span>
          </div>
          <p v-if="searchResult.message" class="result-message">{{ searchResult.message }}</p>
          <ul v-if="searchResult.sources.length" class="source-list">
            <li v-for="s in searchResult.sources" :key="s.url">
              <span class="tag" :class="s.official ? 'success' : 'neutral'">{{ s.official ? '官方' : '非官方' }}</span>
              <a :href="s.url" target="_blank" rel="noopener noreferrer">{{ s.title || s.url }}</a>
            </li>
          </ul>
        </section>

        <section v-for="(card, i) in searchCards" :key="i" class="panel section race-card">
          <div class="race-card-head">
            <div>
              <h2>{{ card.race.fields.name || '未命名赛事' }}</h2>
              <p v-if="card.race.note">{{ card.race.note }}</p>
            </div>
            <span v-if="card.createdId" class="tag success">
              {{ card.duplicate ? '已在库中' : '已入库' }} #{{ card.createdId }}
            </span>
            <span v-else-if="card.race.existingRaceId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
            <span v-else class="tag neutral">新赛事</span>
          </div>
          <Alert v-if="card.race.conflicts.length" type="warning" show-icon class="card-alert"
            :message="'来源之间有冲突，入库前请核对：' + card.race.conflicts.join('；')" />
          <div class="field-grid">
            <div v-for="f in visibleFields(card.race)" :key="f.key" class="field-item">
              <small>{{ f.label }}</small>
              <span class="field-value">{{ f.value }}</span>
              <span v-if="f.source?.sourceUrl || f.source?.confidence != null" class="field-source">
                <a v-if="f.source?.sourceUrl" :href="f.source.sourceUrl" target="_blank" rel="noopener noreferrer">来源 ↗</a>
                <span v-if="f.source?.confidence != null">置信度 {{ formatConfidence(f.source.confidence) }}</span>
              </span>
            </div>
          </div>
          <div class="card-actions">
            <Button v-if="card.race.existingRaceId && !card.createdId"
              @click="goComplete(card.race.existingRaceId)">去数据补全</Button>
            <Button v-if="!card.createdId" type="primary" :loading="card.creating"
              :disabled="!configured" @click="createFromCard(card)">
              {{ card.race.existingRaceId ? '仍要确认入库' : '确认入库' }}
            </Button>
          </div>
        </section>
        <section v-if="!searchCards.length" class="panel section empty">未识别到赛事，换个说法或补充年份、城市再试。</section>
      </template>
    </template>

    <!-- 数据补全 -->
    <template v-else-if="activeTab === 'complete'">
      <section class="panel section">
        <div class="complete-row">
          <Select v-model:value="selectedRaceId" show-search allow-clear class="race-select"
            placeholder="选择或搜索要补全的赛事（名称 / 日期 / 城市）"
            :options="raceOptions" :loading="racesLoading" :disabled="completing"
            :filter-option="(input: string, option: any) => String(option?.label ?? '').includes(input)" />
          <Button :loading="racesLoading" @click="loadRaces">刷新赛事列表</Button>
          <Button type="primary" :loading="completing" :disabled="!configured || !selectedRaceId"
            @click="runComplete">AI 补全</Button>
        </div>
        <p v-if="completing" class="waiting">
          <Spin size="small" /> 正在检索该赛事的官方信息并逐字段核对，已等待 {{ completeElapsed.seconds.value }} 秒，请勿重复点击。
        </p>
        <template v-if="proposal && !completing">
          <p v-if="proposal.message" class="result-message">{{ proposal.message }}</p>
          <ul v-if="proposal.sources.length" class="source-list">
            <li v-for="s in proposal.sources" :key="s.url">
              <span class="tag" :class="s.official ? 'success' : 'neutral'">{{ s.official ? '官方' : '非官方' }}</span>
              <a :href="s.url" target="_blank" rel="noopener noreferrer">{{ s.title || s.url }}</a>
            </li>
          </ul>
          <AiRaceProposalTable v-model:selected="proposalSelected" :rows="proposal.rows" :disabled="appliedDone" />
          <div class="card-actions">
            <span v-if="appliedDone" class="tag success">已应用，重新补全可再查一轮</span>
            <Button type="primary" :loading="applying"
              :disabled="appliedDone || !proposalSelected.length" @click="applyComplete">
              确认应用所选 {{ proposalSelected.length }} 个字段
            </Button>
          </div>
        </template>
      </section>
    </template>

    <!-- AI 对话 + 操作日志 -->
    <template v-else>
      <section class="panel section">
        <div class="chat-head">
          <strong>与 AI 对话操作赛事数据</strong>
          <Button size="small" :disabled="chatting || !chatEntries.length"
            @click="chatEntries = []">清空对话</Button>
        </div>
        <div v-if="!chatEntries.length" class="empty">
          可以这样问：「帮我查 2027 年 4 月江苏的马拉松」「把横琴马拉松缺失的报名时间补上」。AI 给出的修改提案需你勾选确认后才会写入。
        </div>
        <div v-for="(entry, i) in chatEntries" :key="i" class="chat-entry" :class="entry.role">
          <div class="chat-bubble">
            <small>{{ entry.role === 'user' ? '我' : 'AI 助手' }}</small>
            <p>{{ entry.content }}</p>
          </div>
          <div v-if="entry.rows?.length" class="chat-proposal">
            <AiRaceProposalTable v-model:selected="entry.selected" :rows="entry.rows" :disabled="entry.applied" />
            <div class="card-actions">
              <span v-if="entry.applied" class="tag success">已应用</span>
              <Button type="primary" :loading="entry.applying"
                :disabled="entry.applied || !entry.selected.length" @click="applyChatProposal(entry)">
                确认应用所选 {{ entry.selected.length }} 个字段
              </Button>
            </div>
          </div>
          <div v-for="(card, j) in entry.cards ?? []" :key="j" class="chat-race">
            <div>
              <strong>{{ card.race.fields.name || '未命名赛事' }}</strong>
              <span class="chat-race-meta">
                {{ [card.race.fields.raceDate, card.race.fields.province, card.race.fields.city].filter(Boolean).join(' · ') }}
              </span>
              <span v-if="card.race.existingRaceId && !card.createdId" class="tag warn">库中已有 #{{ card.race.existingRaceId }}</span>
              <span v-if="card.createdId" class="tag success">{{ card.duplicate ? '已在库中' : '已入库' }} #{{ card.createdId }}</span>
            </div>
            <Button v-if="!card.createdId" size="small" type="primary" :loading="card.creating"
              :disabled="!configured" @click="createFromCard(card)">确认入库</Button>
          </div>
        </div>
        <p v-if="chatting" class="waiting">
          <Spin size="small" /> AI 正在处理，已等待 {{ chatElapsed.seconds.value }} 秒，请勿重复发送。
        </p>
        <div class="search-row chat-input-row">
          <Input.TextArea v-model:value="chatInput" :rows="2" :disabled="chatting"
            placeholder="输入指令，Enter 发送，Shift+Enter 换行"
            @keydown.enter.exact.prevent="sendChat" />
          <Button type="primary" size="large" :loading="chatting" :disabled="!configured || !chatInput.trim()"
            @click="sendChat">发送</Button>
        </div>
      </section>

      <section class="panel section">
        <div class="chat-head">
          <strong>操作日志</strong>
          <Button size="small" :loading="logsLoading" @click="loadLogs">刷新</Button>
        </div>
        <Table :data-source="logs" row-key="id" size="small" :loading="logsLoading"
          :pagination="{ pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 条' }"
          :scroll="{ x: 980 }" :locale="{ emptyText: '暂无 AI 操作记录' }">
          <TableColumn title="时间" width="160">
            <template #default="{ record }">{{ record.createdAt?.replace('T', ' ').slice(0, 16) }}</template>
          </TableColumn>
          <TableColumn title="操作" data-index="action" width="130" />
          <TableColumn title="赛事" width="90">
            <template #default="{ record }">{{ record.raceId ? '#' + record.raceId : '-' }}</template>
          </TableColumn>
          <TableColumn title="字段" width="120">
            <template #default="{ record }">{{ record.fieldName ? aiRaceFieldLabel(record.fieldName) : '-' }}</template>
          </TableColumn>
          <TableColumn title="变更" width="260">
            <template #default="{ record }">
              <span v-if="record.oldValue || record.newValue" class="log-change">
                {{ record.oldValue || '（空）' }} → {{ record.newValue || '（空）' }}
              </span>
              <span v-else class="muted">-</span>
            </template>
          </TableColumn>
          <TableColumn title="说明">
            <template #default="{ record }"><span class="log-detail">{{ record.detail || '-' }}</span></template>
          </TableColumn>
          <TableColumn title="来源" width="110">
            <template #default="{ record }">
              <a v-if="record.sourceUrl" :href="record.sourceUrl" target="_blank" rel="noopener noreferrer">查看 ↗</a>
              <span v-else class="muted">-</span>
            </template>
          </TableColumn>
        </Table>
      </section>
    </template>
  </div>
</template>

<style scoped>
.ai-race h1{margin:0;font-size:24px}
.race-tabs{display:flex;gap:4px;border-bottom:1px solid var(--border);margin-bottom:18px}
.race-tabs button{background:none;border:none;cursor:pointer;padding:10px 18px;font-size:15px;color:var(--muted);border-bottom:2px solid transparent;margin-bottom:-1px}
.race-tabs button.on{color:var(--blue-text);font-weight:600;border-bottom-color:var(--blue)}
.section{padding:20px 22px;margin-bottom:18px}
.search-row{display:flex;gap:12px;align-items:flex-start}
.search-row :deep(textarea){flex:1}
.examples{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin-top:12px;font-size:13px;color:var(--muted)}
.examples button{background:var(--green-soft);color:var(--green);border:none;border-radius:99px;padding:4px 12px;cursor:pointer;font-size:13px}
.examples button:disabled{opacity:.55;cursor:wait}
.waiting{display:flex;gap:10px;align-items:center;margin-top:14px;font-size:13px;color:var(--muted)}
.counts{display:flex;gap:28px;flex-wrap:wrap;font-size:14px;color:var(--muted)}
.counts strong{color:var(--text);font-size:18px;margin-left:4px}
.result-message{margin-top:12px;font-size:13px}
.source-list{list-style:none;margin:14px 0 0;padding:12px 0 0;border-top:1px solid var(--border);display:flex;flex-direction:column;gap:8px;font-size:13px}
.source-list li{display:flex;gap:10px;align-items:center;min-width:0}
.source-list a{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.race-card-head{display:flex;gap:14px;align-items:flex-start}
.race-card-head h2{font-size:17px;margin:0 0 4px}
.race-card-head p{font-size:13px}
.race-card-head>.tag{margin-left:auto;flex-shrink:0}
.card-alert{margin-top:14px}
.field-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(230px,1fr));gap:14px 22px;margin-top:16px}
.field-item{display:flex;flex-direction:column;gap:2px;min-width:0}
.field-item small{color:var(--muted);font-size:12px}
.field-value{font-size:14px;overflow-wrap:anywhere}
.field-source{display:flex;gap:10px;font-size:12px;color:var(--muted)}
.card-actions{display:flex;gap:10px;justify-content:flex-end;align-items:center;margin-top:18px;flex-wrap:wrap}
.empty{color:var(--muted);font-size:13px;text-align:center;padding:22px 10px}
.complete-row{display:flex;gap:12px;flex-wrap:wrap;align-items:center}
.race-select{flex:1;min-width:280px}
.complete-row+.waiting,.result-message{margin-bottom:6px}
.chat-head{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:14px}
.chat-head strong{font-size:15px}
.chat-entry{margin-bottom:16px}
.chat-bubble{max-width:82%;padding:12px 16px;border-radius:14px;background:var(--soft);border:1px solid var(--border)}
.chat-entry.user{display:flex;flex-direction:column;align-items:flex-end}
.chat-entry.user .chat-bubble{background:var(--green-soft);border-color:transparent}
.chat-bubble small{display:block;color:var(--muted);font-size:12px;margin-bottom:4px}
.chat-bubble p{white-space:pre-wrap;overflow-wrap:anywhere;color:var(--text);font-size:14px}
.chat-proposal{margin-top:12px;padding:16px;border:1px solid var(--border);border-radius:12px}
.chat-race{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-top:10px;padding:12px 16px;border:1px solid var(--border);border-radius:12px;flex-wrap:wrap}
.chat-race-meta{color:var(--muted);font-size:13px;margin:0 10px}
.chat-input-row{margin-top:6px}
.log-change,.log-detail{overflow-wrap:anywhere;font-size:13px}
.muted{color:var(--muted)}
@media(max-width:760px){.search-row{flex-direction:column}.search-row :deep(.ant-btn){width:100%}.chat-bubble{max-width:100%}.section{padding:16px}}
</style>
