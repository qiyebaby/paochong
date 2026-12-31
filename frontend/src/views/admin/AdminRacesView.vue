<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { message, Modal, Button as AButton, Checkbox as ACheckbox, Input as AInput, Modal as AModal, Spin as ASpin, Table as ATable, TableColumn as ATableColumn, Drawer as ADrawer, Form as AForm, FormItem as AFormItem } from 'ant-design-vue';
import { imageGenApi, waitImageJob } from '../../api/imagegen';
import { raceApi, raceRouteApi, type Race, type RaceSyncLog, type RaceRouteAdmin, type RaceRouteReview, type RaceSearchResult } from '../../api/race';
import RaceRouteMap from '../race/RaceRouteMap.vue';
import { errorMessage } from '../../api/client';

const races = ref<Race[]>([]);
const syncLogs = ref<RaceSyncLog[]>([]);
const syncing = ref(false);
const activeTab = ref<'maintain' | 'sync' | 'route'>('maintain');
const keyword = ref('');
const editOpen = ref(false);
const editingId = ref<number | null>(null);
const form = reactive<Record<string, string | number | undefined>>({});

const fields: { key: string; label: string; type?: string }[] = [
  { key: 'name', label: '赛事全称 *' }, { key: 'shortName', label: '简称' }, { key: 'edition', label: '届次' },
  { key: 'seriesKey', label: '系列标识（同赛事各年份填相同值，如 横琴马拉松，可空自动判定）' },
  { key: 'raceDate', label: '比赛日期', type: 'date' }, { key: 'startTime', label: '起跑时间（如 07:30）' },
  { key: 'province', label: '省份' }, { key: 'city', label: '城市' }, { key: 'district', label: '区县' }, { key: 'countryRegion', label: '国家/地区' },
  { key: 'landmark', label: '地标（AI生图用，如 东方明珠，可空）' },
  { key: 'startPoint', label: '起点' }, { key: 'finishPoint', label: '终点' },
  { key: 'events', label: '项目（全程马拉松、半程马拉松）' }, { key: 'scale', label: '规模（人）', type: 'number' },
  { key: 'levelWa', label: '世界田联标牌' }, { key: 'levelCaa', label: '田协等级 A/B/C' },
  { key: 'statusOverride', label: '状态覆盖（延期/取消/抽签中/待缴费）' },
  { key: 'registrationStart', label: '报名开始', type: 'date' }, { key: 'registrationEnd', label: '报名截止', type: 'date' },
  { key: 'lotteryDate', label: '抽签日期', type: 'date' }, { key: 'paymentDeadline', label: '缴费截止', type: 'date' },
  { key: 'entryFee', label: '报名费（区分组别两行：全马：200元/人 / 半马：150元/人）', type: 'textarea' }, { key: 'officialWebsite', label: '组委会官网' },
  { key: 'registrationUrl', label: '官方报名链接' }, { key: 'routeMapUrl', label: '官方路线图链接' },
  { key: 'routePageUrl', label: '官网比赛路线页链接' },
  { key: 'routeDescription', label: '官方路线文字（全程/半程逐路原文，分段填写）', type: 'textarea' },
  { key: 'fullRouteTrackUrl', label: '全马官方轨迹文件链接（GPX/KML/FIT/TCX）' },
  { key: 'halfRouteTrackUrl', label: '半马官方轨迹文件链接（GPX/KML/FIT/TCX）' },
  { key: 'intro', label: '赛事简介（详情顶部一段话，80-120字）', type: 'textarea' },
  { key: 'elevationGain', label: '累计爬升（如 30-50 m，可空）' }, { key: 'cutoffTime', label: '关门时间（区分组别两行：全马：6小时 / 半马：3小时，可空）', type: 'textarea' },
  { key: 'statusNote', label: '待确认/警示说明' }, { key: 'sourceUrl', label: '核实来源链接' },
];

async function load() {
  try { races.value = await raceApi.adminList(keyword.value); }
  catch (e) { message.error(errorMessage(e)); }
}
async function loadSyncLogs() {
  try { syncLogs.value = await raceApi.adminSyncLogs(100); }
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
const copying = ref(false);
function resetSearch() { searchResult.value = null; searchYear.value = undefined; }
function openCreate() {
  editingId.value = null;
  copying.value = false;
  fields.forEach(f => form[f.key] = undefined);
  form.imageUrl = undefined;
  resetSearch();
  editOpen.value = true;
}
function openEdit(race: Race) {
  editingId.value = race.id;
  copying.value = false;
  fields.forEach(f => form[f.key] = (race as unknown as Record<string, string | number | undefined>)[f.key]);
  form.imageUrl = race.imageUrl;
  resetSearch();
  editOpen.value = true;
}
// 复制：带出原赛事数据、标题加「副本」，保存为新记录；轨迹样本/收藏/公告等关联数据不复制，系列标识保留。
function openCopy(race: Race) {
  editingId.value = null;
  copying.value = true;
  fields.forEach(f => form[f.key] = (race as unknown as Record<string, string | number | undefined>)[f.key]);
  form.imageUrl = race.imageUrl;
  const name = String(form.name ?? '');
  if (!name.endsWith('副本')) form.name = name + '副本';
  resetSearch();
  editOpen.value = true;
}

// ---- 联网检索补全：查到字段直接填入表单，保存仍由管理员点保存 ----
const searching = ref(false);
const searchYear = ref<number | undefined>(undefined);
const searchResult = ref<RaceSearchResult | null>(null);
const fieldLabel = (key: string) => fields.find(f => f.key === key)?.label.replace(/（.*?）/g, '').trim() ?? key;
function guessYear(): number {
  const fromDate = String(form.raceDate ?? '').match(/20\d\d/);
  const fromName = String(form.name ?? '').match(/20\d\d/);
  return Number(searchYear.value ?? fromDate?.[0] ?? fromName?.[0] ?? new Date().getFullYear());
}
// 四条检索路径（新增/复制/编辑弹窗、单场检索检查、批量检索）共用同一后端检索服务与同一赋值校验
const PROVINCES = ['河北','山西','辽宁','吉林','黑龙江','江苏','浙江','安徽','福建','江西','山东','河南','湖北','湖南','广东','海南','四川','贵州','云南','陕西','甘肃','青海','台湾','内蒙古','广西','西藏','宁夏','新疆','北京','天津','上海','重庆','香港','澳门'];
function validSearchValue(key: string, value: string): boolean {
  if (key === 'province') return PROVINCES.includes(value.replace(/(省|自治区|市)$/, ''));
  if (key === 'city' || key === 'district') return /^[\u4e00-\u9fa5]{2,6}$/.test(value);
  return true;
}
function applySearchFields(target: Record<string, unknown>, entries: [string, string][],
    protectPlace: boolean): { filled: string[]; overwritten: string[]; skipped: string[] } {
  const filled: string[] = []; const overwritten: string[] = []; const skipped: string[] = [];
  entries.forEach(([key, value]) => {
    // 空值/未知字段不赋值也不报补全（toast 与实际赋值一致，如配图为空不报补全配图）
    if (value === undefined || value === null || String(value).trim() === '') return;
    if (key !== 'imageUrl' && !fields.some(f => f.key === key)) return;
    const cur = target[key];
    const hasCur = cur !== undefined && cur !== null && cur !== '';
    // 垃圾值校验丢弃；检索检查更新已有赛事时，省份/城市/区县已有正确值不被覆盖
    if (!validSearchValue(key, value)
        || (protectPlace && hasCur && ['province', 'city', 'district'].includes(key) && String(cur) !== value)) {
      skipped.push(fieldLabel(key)); return;
    }
    const assigned = fields.find(f => f.key === key)?.type === 'number' ? Number(value) : value;
    if (typeof assigned === 'number' && Number.isNaN(assigned)) { skipped.push(fieldLabel(key)); return; }
    if (hasCur && String(cur) !== value) overwritten.push(fieldLabel(key));
    target[key] = assigned;
    if (target[key] !== undefined && target[key] !== null && target[key] !== '')
      filled.push(key === 'imageUrl' ? '配图' : fieldLabel(key));
  });
  if (!target.seriesKey && target.shortName) target.seriesKey = target.shortName;
  return { filled, overwritten, skipped };
}
// 同系列已有记录日期（同年多场消歧：优先接近/同月份场次）；核心名去年份后包含匹配
function knownRaceDates(name: string, excludeId?: number): string[] {
  const core = name.replace(/20\d\d/g, '').replace(/副本$/, '').trim();
  if (!core) return [];
  return races.value.filter(r => r.id !== excludeId && r.raceDate && r.name.includes(core))
    .map(r => r.raceDate as string);
}
async function runSearch() {
  if (searching.value) return;
  if (!String(form.name ?? '').trim()) { message.warning('请先填写赛事名称再检索'); return; }
  searching.value = true;
  searchResult.value = null;
  try {
    const result = await raceApi.adminSearch({
      name: String(form.name), city: String(form.city ?? ''), province: String(form.province ?? ''),
      year: guessYear(),
      // 编辑/复制已有日期作锚点只取同日期场次；新增传同系列已有日期消歧
      anchorDate: String(form.raceDate ?? '') || undefined,
      knownRaceDates: knownRaceDates(String(form.name), editingId.value ?? undefined),
    });
    searchResult.value = result;
    const entries = Object.entries(result.fields);
    if (!entries.length) { message.warning(result.message, 6); return; }
    // 查到的字段直接设置到表单对应字段；已有手填值被覆盖的单独提示（与检索检查共用赋值校验）
    const { filled, overwritten, skipped } = applySearchFields(form as Record<string, unknown>, entries, false);
    message.success(`已补全 ${filled.length} 个字段：${filled.join('、')}`
      + (overwritten.length ? `；其中覆盖已有填写：${overwritten.join('、')}` : '')
      + (skipped.length ? `；校验未通过已丢弃：${skipped.join('、')}` : '')
      + (result.note ? `。${result.note}` : '')
      + '。核对后点「保存」入库', 8);
  } catch (e) { message.error(errorMessage(e), 6); }
  finally { searching.value = false; }
}
// ---- 已有赛事重新检索检查：单场 / 多选批量，查到直接更新该赛事 ----
const recheckingIds = ref<number[]>([]);
const selectedRaceIds = ref<number[]>([]);
const batchRechecking = ref(false);
const batchProgress = ref('');
const batchSummary = ref<string[]>([]);
const rowSelection = computed(() => ({
  selectedRowKeys: selectedRaceIds.value,
  preserveSelectedRowKeys: true,
  onChange: (keys: (string | number)[]) => { selectedRaceIds.value = keys.map(Number); },
}));
async function recheckRace(race: Race): Promise<string> {
  const year = Number(String(race.raceDate ?? '').match(/20\d\d/)?.[0]
    ?? String(race.name).match(/20\d\d/)?.[0] ?? new Date().getFullYear());
  const result = await raceApi.adminSearch({
    name: race.name, city: race.city ?? '', province: race.province ?? '', year,
    // 检索检查以已有比赛日期为锚，只取同日期场次候选
    anchorDate: race.raceDate || undefined,
    knownRaceDates: knownRaceDates(race.name, race.id),
  });
  const entries = Object.entries(result.fields);
  if (!entries.length) return `未检索到：${result.message}`;
  const data: Record<string, unknown> = {};
  const rec = race as unknown as Record<string, unknown>;
  fields.forEach(f => { const v = rec[f.key]; data[f.key] = v === '' || v === undefined ? null : v; });
  data.imageUrl = race.imageUrl || null;
  // 与新增检索同一赋值校验；已有省份/城市/区县正确值不被检索垃圾值覆盖
  const { filled, overwritten, skipped } = applySearchFields(data, entries, true);
  await raceApi.adminUpdate(race.id, data);
  return `已补全 ${filled.length} 个字段（${filled.join('、')}）`
    + (overwritten.length ? `，覆盖已有：${overwritten.join('、')}` : '')
    + (skipped.length ? `，校验丢弃：${skipped.join('、')}` : '')
    + (result.sources.length ? `，来源 ${result.sources.map(x => x.host).join('、')}` : '')
    + (result.note ? `。${result.note}` : '');
}
async function recheckOne(race: Race) {
  if (recheckingIds.value.includes(race.id) || batchRechecking.value) return;
  recheckingIds.value = [...recheckingIds.value, race.id];
  try {
    const summary = await recheckRace(race);
    if (summary.startsWith('已补全')) { message.success(`「${race.name}」${summary}`, 6); await load(); }
    else message.warning(`「${race.name}」${summary}`, 6);
  } catch (e) { message.error(`「${race.name}」检索失败：${errorMessage(e)}`, 6); }
  finally { recheckingIds.value = recheckingIds.value.filter(id => id !== race.id); }
}
function batchRecheck() {
  const targets = races.value.filter(r => selectedRaceIds.value.includes(r.id));
  if (!targets.length) { message.warning('请先勾选要检索的赛事'); return; }
  Modal.confirm({
    title: `批量检索补全 ${targets.length} 场赛事？`,
    content: '将逐场联网检索官方记录，查到的字段直接更新对应赛事（覆盖已有填写），来源与核实日期同步更新。逐场限速执行，避免被搜索站拦截。',
    okText: '开始批量检索',
    onOk: async () => {
      batchRechecking.value = true;
      batchSummary.value = [];
      let ok = 0;
      for (let i = 0; i < targets.length; i++) {
        const race = targets[i];
        batchProgress.value = `批量检索中 ${i + 1}/${targets.length}：${race.name}`;
        try {
          const summary = await recheckRace(race);
          if (summary.startsWith('已补全')) ok++;
          batchSummary.value = [...batchSummary.value, `${race.name}：${summary}`];
        } catch (e) {
          batchSummary.value = [...batchSummary.value, `${race.name}：检索失败 ${errorMessage(e)}`];
        }
        if (i < targets.length - 1) await new Promise(r => setTimeout(r, 1500));
      }
      batchProgress.value = '';
      batchRechecking.value = false;
      await load();
      message.success(`批量检索完成：${ok}/${targets.length} 场已补全，明细见列表上方汇总`, 6);
    },
  });
}
async function save() {
  const data: Record<string, unknown> = {};
  fields.forEach(f => { const v = form[f.key]; data[f.key] = v === '' || v === undefined ? null : (f.type === 'number' ? Number(v) : v); });
  data.imageUrl = form.imageUrl || null;
  try {
    if (editingId.value) await raceApi.adminUpdate(editingId.value, data);
    else await raceApi.adminCreate(data);
    message.success('已保存'); editOpen.value = false; await load();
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

// ---- AI 生图：单张（编辑弹窗内）+ 四宫格批量（无图赛事） ----
async function ensureAiConfigured(): Promise<boolean> {
  try {
    const settings = await imageGenApi.settings();
    if (!settings.configured) {
      message.warning('尚未配置 AI 生图 Key，请先到「系统配置 → AI 生图」填写后再生成', 5);
      return false;
    }
  } catch { /* 无 settings 读权限时不拦截，后端任务会明确提示 */ }
  return true;
}
// 纯风景提示词：只要城市地标风景，不要跑者/马拉松海报元素。
function sceneryPrompt(city?: string, landmark?: string): string {
  const c = String(city || '').trim();
  const l = String(landmark || '').trim();
  const subject = l ? `${c}${l}地标风景图` : `${c}城市地标风景图`;
  return `【${subject}，清晨阳光，真实摄影风格，画面明亮通透，不要文字、不要水印、不要边框】`;
}
function singlePrompt(): string {
  return sceneryPrompt(String(form.city || form.province || ''), String(form.landmark || ''));
}
const aiOpen = ref(false);
const aiPrompt = ref('');
const aiGenerating = ref(false);
const aiElapsed = ref(0);
const aiPreview = ref('');
async function openAiSingle() {
  if (!await ensureAiConfigured()) return;
  aiPrompt.value = singlePrompt();
  aiPreview.value = '';
  aiElapsed.value = 0;
  aiOpen.value = true;
}
async function generateSingle() {
  if (aiGenerating.value) return;
  if (!aiPrompt.value.trim()) { message.warning('提示词不能为空'); return; }
  aiGenerating.value = true;
  aiPreview.value = '';
  try {
    const job = await imageGenApi.submitSingle(aiPrompt.value.trim());
    const done = await waitImageJob(job.id, seconds => { aiElapsed.value = seconds; });
    if (done.status === 'FAILED') message.error(done.message || '生图失败，请稍后重试', 6);
    else aiPreview.value = done.imageUrls[0] ?? '';
  } catch (e) { message.error(errorMessage(e), 6); }
  finally { aiGenerating.value = false; }
}
function useSingle() {
  if (!aiPreview.value) return;
  form.imageUrl = aiPreview.value;
  aiOpen.value = false;
  message.success('已设为赛事图，点「保存」后生效');
}

const todayStr = new Date().toISOString().slice(0, 10);
const noImageRaces = computed(() => races.value
  .filter(r => !r.imageUrl && (!r.raceDate || r.raceDate >= todayStr)));
const quadOpen = ref(false);
const quadSelected = ref<number[]>([]);
const quadGenerating = ref(false);
const quadElapsed = ref(0);
const quadAssigning = ref(false);
interface QuadGroup {
  races: Race[]; prompt: string;
  status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';
  message: string; previews: { race: Race; imageUrl: string }[]; assigned: boolean;
}
const quadGroups = ref<QuadGroup[]>([]);
const quadGroupCount = computed(() => Math.ceil(quadSelected.value.length / 4));
const quadDoneGroups = computed(() => quadGroups.value.filter(g => g.status === 'SUCCEEDED' || g.status === 'FAILED').length);
const quadDoneRaces = computed(() => quadGroups.value.filter(g => g.status === 'SUCCEEDED')
  .reduce((n, g) => n + g.previews.length, 0));
const quadHasPreview = computed(() => quadGroups.value.some(g => g.status === 'SUCCEEDED' && !g.assigned));
function quadRaces(): Race[] {
  return quadSelected.value
    .map(id => races.value.find(r => r.id === id))
    .filter((r): r is Race => !!r);
}
function buildGroupPrompt(group: Race[]): string {
  const places = ['左上', '右上', '左下', '右下'];
  const cells = group.map((r, i) =>
    `${places[i]}${sceneryPrompt(r.city || r.province, r.landmark)}`).join('');
  return `2x2四宫格风景图，无边框无分隔线，每格独立完整画面：${cells}`;
}
function plannedGroups(): QuadGroup[] {
  const selected = quadRaces();
  const groups: QuadGroup[] = [];
  for (let i = 0; i < selected.length; i += 4) {
    const chunk = selected.slice(i, i + 4);
    groups.push({ races: chunk, prompt: buildGroupPrompt(chunk), status: 'PENDING',
      message: '', previews: [], assigned: false });
  }
  return groups;
}
async function openQuad() {
  if (!await ensureAiConfigured()) return;
  quadSelected.value = noImageRaces.value.slice(0, 8).map(r => r.id);
  quadGroups.value = [];
  quadElapsed.value = 0;
  quadOpen.value = true;
}
function toggleQuad(race: Race, checked: boolean) {
  quadSelected.value = checked
    ? [...quadSelected.value, race.id]
    : quadSelected.value.filter(id => id !== race.id);
}
function selectAllNoImage() { quadSelected.value = noImageRaces.value.map(r => r.id); }
function clearQuadSelection() { quadSelected.value = []; }
async function generateQuad() {
  if (quadGenerating.value) return;
  if (!quadSelected.value.length) { message.warning('请至少选择 1 场无图赛事'); return; }
  quadGenerating.value = true;
  quadGroups.value = plannedGroups();
  try {
    const job = await imageGenApi.submitQuadBatch(
      quadGroups.value.map(g => ({ prompt: g.prompt, raceIds: g.races.map(r => r.id) })));
    const done = await waitImageJob(job.id, (seconds, current) => {
      quadElapsed.value = seconds;
      (current.groups ?? []).forEach((g, i) => {
        const local = quadGroups.value[i];
        if (!local) return;
        local.status = g.status; local.message = g.message;
        if (g.status === 'SUCCEEDED')
          local.previews = local.races.map((race, j) => ({ race, imageUrl: g.imageUrls[j] ?? '' }));
      });
    });
    const failed = quadGroups.value.filter(g => g.status === 'FAILED').length;
    if (failed) message.warning(`批量生成完成：${quadGroups.value.length - failed} 组成功，${failed} 组失败可单独重试`, 6);
    else message.success(`批量生成完成，共 ${quadGroups.value.length} 组`);
    void done;
  } catch (e) { message.error(errorMessage(e), 6); }
  finally { quadGenerating.value = false; }
}
async function retryGroup(group: QuadGroup) {
  if (quadGenerating.value) return;
  quadGenerating.value = true;
  group.status = 'RUNNING'; group.message = '正在重试本组…';
  try {
    const job = await imageGenApi.submitQuad(group.prompt, group.races.map(r => r.id));
    const done = await waitImageJob(job.id, seconds => { quadElapsed.value = seconds; });
    if (done.status === 'FAILED') { group.status = 'FAILED'; group.message = done.message || '生图失败'; }
    else {
      group.status = 'SUCCEEDED'; group.message = '生成完成';
      group.previews = group.races.map((race, j) => ({ race, imageUrl: done.imageUrls[j] ?? '' }));
    }
  } catch (e) { group.status = 'FAILED'; group.message = errorMessage(e); }
  finally { quadGenerating.value = false; }
}
async function confirmGroup(group: QuadGroup) {
  if (quadAssigning.value || group.status !== 'SUCCEEDED' || group.assigned) return;
  quadAssigning.value = true;
  try {
    const result = await imageGenApi.assignRaceImages(
      group.previews.map(item => ({ raceId: item.race.id, imageUrl: item.imageUrl })));
    group.assigned = true;
    message.success(`本组已入库 ${result.assigned} 场${result.skipped ? `，${result.skipped} 场已有图已跳过` : ''}`);
    await load();
  } catch (e) { message.error(errorMessage(e), 6); }
  finally { quadAssigning.value = false; }
}
async function confirmQuad() {
  if (quadAssigning.value || !quadHasPreview.value) return;
  quadAssigning.value = true;
  try {
    const items = quadGroups.value.filter(g => g.status === 'SUCCEEDED' && !g.assigned)
      .flatMap(g => g.previews.map(item => ({ raceId: item.race.id, imageUrl: item.imageUrl })));
    const result = await imageGenApi.assignRaceImages(items);
    quadGroups.value.forEach(g => { if (g.status === 'SUCCEEDED') g.assigned = true; });
    message.success(`已为 ${result.assigned} 场赛事配图${result.skipped ? `，${result.skipped} 场已有图已跳过` : ''}`);
    await load();
  } catch (e) { message.error(errorMessage(e), 6); }
  finally { quadAssigning.value = false; }
}


// ---- 赛事轨迹维护：官方图 / 实测样本上传 / 分享审核 ----
const routeDrawerOpen = ref(false);
const routeRace = ref<Race | null>(null);
const routeAdmin = ref<RaceRouteAdmin | null>(null);
const routeCategory = ref('');
const officialUrl = ref('');
const routeBusy = ref(false);
const reviews = ref<RaceRouteReview[]>([]);
const reviewTotal = ref(0);
const reviewPage = ref(1);
const reviewStatus = ref('PENDING');
const previewReview = ref<RaceRouteReview | null>(null);
const categoryLabel = (c: string) => c === '全程' ? '全程马拉松' : c === '半程' ? '半程马拉松' : c;
const sampleStatusLabel: Record<string, string> = { PENDING: '待审核', APPROVED: '已公开', REJECTED: '已拒绝', WITHDRAWN: '已撤回' };

async function openRoute(race: Race) {
  routeRace.value = race;
  routeDrawerOpen.value = true;
  await loadRouteAdmin();
}
async function loadRouteAdmin() {
  if (!routeRace.value) return;
  try {
    routeAdmin.value = await raceRouteApi.adminView(routeRace.value.id);
    if (!routeAdmin.value.categories.includes(routeCategory.value))
      routeCategory.value = routeAdmin.value.categories[0] ?? '';
    officialUrl.value = '';
  } catch (e) { message.error(errorMessage(e)); }
}
function pickOfficialImage(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0];
  if (!file) return;
  if (!file.type.startsWith('image/')) { message.warning('请选择图片文件'); return; }
  const url = URL.createObjectURL(file);
  const img = new Image();
  img.onload = () => {
    const scale = Math.min(1, 1400 / img.width);
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(img.width * scale); canvas.height = Math.round(img.height * scale);
    canvas.getContext('2d')?.drawImage(img, 0, 0, canvas.width, canvas.height);
    officialUrl.value = canvas.toDataURL('image/jpeg', 0.85);
    URL.revokeObjectURL(url);
  };
  img.onerror = () => message.warning('图片读取失败');
  img.src = url;
}
async function saveOfficial() {
  if (!routeRace.value || !routeCategory.value || routeBusy.value) return;
  if (!officialUrl.value.trim()) { message.warning('请先上传官方路线图或填写图片链接'); return; }
  routeBusy.value = true;
  try {
    await raceRouteApi.adminSetOfficial(routeRace.value.id, routeCategory.value, officialUrl.value.trim());
    message.success(`${categoryLabel(routeCategory.value)}官方图已保存`);
    await loadRouteAdmin();
  } catch (e) { message.error(errorMessage(e)); }
  finally { routeBusy.value = false; }
}
async function removeOfficial() {
  if (!routeRace.value || !routeCategory.value) return;
  try {
    await raceRouteApi.adminDeleteOfficial(routeRace.value.id, routeCategory.value);
    message.success('已移除该组别官方图');
    await loadRouteAdmin();
  } catch (e) { message.error(errorMessage(e)); }
}
async function uploadSample(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file || !routeRace.value || !routeCategory.value || routeBusy.value) return;
  routeBusy.value = true;
  try {
    await raceRouteApi.adminUploadSample(routeRace.value.id, routeCategory.value, file);
    message.success('实测轨迹已上传并公开');
    await loadRouteAdmin();
  } catch (e) { message.error(errorMessage(e)); }
  finally { routeBusy.value = false; }
}
async function sampleFromActivity(activityId: string) {
  if (!routeRace.value || routeBusy.value) return;
  const category = routeAdmin.value?.candidateCategories[activityId];
  if (!category) return;
  routeBusy.value = true;
  try {
    await raceRouteApi.adminSampleFromActivity(routeRace.value.id, category, activityId);
    message.success('已选为实测轨迹并公开');
    await loadRouteAdmin();
  } catch (e) { message.error(errorMessage(e)); }
  finally { routeBusy.value = false; }
}
function removeSample(id: number) {
  Modal.confirm({
    title: '删除这条轨迹样本？', content: '删除后不再公开显示，不可恢复。', okType: 'danger',
    onOk: async () => { await raceRouteApi.adminDeleteSample(id); message.success('已删除'); await loadRouteAdmin(); },
  });
}
async function loadReviews() {
  try {
    const page = await raceRouteApi.adminReviews(reviewStatus.value, reviewPage.value, 10);
    reviews.value = page.items; reviewTotal.value = page.total;
  } catch (e) { message.error(errorMessage(e)); }
}
async function doReview(item: RaceRouteReview, approve: boolean) {
  try {
    await raceRouteApi.adminReview(item.id, approve);
    message.success(approve ? '已通过，轨迹已公开' : '已拒绝，不会公开');
    previewReview.value = null;
    await loadReviews();
  } catch (e) { message.error(errorMessage(e)); }
}

onMounted(() => { load(); loadSyncLogs(); loadReviews(); });
</script>

<template>
  <div class="admin-races">
    <header>
      <div><h1>赛事管理</h1><p class="subtitle">维护赛事数据，并核查官方链接与报名状态。</p></div>
      <RouterLink to="/admin/ai-races" class="ai-race-entry">AI 赛事助手</RouterLink>
    </header>
    <div class="race-tabs" role="tablist">
      <button role="tab" :class="{ on: activeTab === 'maintain' }" @click="activeTab = 'maintain'">赛事维护</button>
      <button role="tab" :class="{ on: activeTab === 'sync' }" @click="activeTab = 'sync'">赛事拉取</button>
      <button role="tab" :class="{ on: activeTab === 'route' }" @click="activeTab = 'route'; loadReviews()">轨迹审核</button>
    </div>
    <template v-if="activeTab === 'sync'">
    <section class="panel sync-panel">
      <div class="sync-head">
        <div>
          <strong>赛事数据同步</strong>
          <p>赛事内容（日期、报名时间、公告等）更新走人工/AI 检索官方来源后录入；自动同步只核查已配置官方链接的可达性与报名状态推导，不抓取、不改写赛事内容。每周一凌晨自动核查一次，也可手动触发。</p>
        </div>
        <a-button type="primary" :loading="syncing" @click="manualSync">手动同步</a-button>
      </div>
      <a-table :data-source="syncLogs" row-key="id" size="small"
        :pagination="{ pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 条记录' }"
        :scroll="{ x: 980 }" :locale="{ emptyText: '暂无同步记录，点「手动同步」核查一次。' }">
        <a-table-column title="同步时间" width="170">
          <template #default="{ record }">{{ record.triggeredAt?.replace('T', ' ').slice(0, 16) }}</template>
        </a-table-column>
        <a-table-column title="触发方式" width="110">
          <template #default="{ record }"><span class="tag" :class="record.triggerType === 'WEEKLY' ? 'blue' : 'neutral'">{{ record.triggerType === 'WEEKLY' ? '每周自动' : '手动' }}</span></template>
        </a-table-column>
        <a-table-column title="结果" width="90">
          <template #default="{ record }"><span class="tag" :class="record.message?.startsWith('同步失败') ? 'danger-tag' : 'success'">{{ record.message?.startsWith('同步失败') ? '失败' : '成功' }}</span></template>
        </a-table-column>
        <a-table-column title="核查场次" data-index="checkedCount" width="100" />
        <a-table-column title="链接可达" data-index="reachableCount" width="100" />
        <a-table-column title="状态变化" data-index="statusChanges" width="100" />
        <a-table-column title="结果说明">
          <template #default="{ record }"><span class="sync-message">{{ record.message || '-' }}</span></template>
        </a-table-column>
      </a-table>
    </section>
    </template>

    <template v-else-if="activeTab === 'route'">
    <section class="panel sync-panel">
      <div class="sync-head">
        <div>
          <strong>用户分享轨迹审核</strong>
          <p>跑友分享的参赛轨迹审核通过后才公开在赛事详情页；拒绝或撤回的不会显示。预览只含 GPS 轨迹点。</p>
        </div>
        <div class="review-filter">
          <button v-for="st in ['PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN']" :key="st"
            :class="{ on: reviewStatus === st }"
            @click="reviewStatus = st; reviewPage = 1; loadReviews()">{{ sampleStatusLabel[st] }}</button>
        </div>
      </div>
      <a-table :data-source="reviews" row-key="id" size="small"
        :pagination="{ current: reviewPage, pageSize: 10, total: reviewTotal, showSizeChanger: false, showTotal: (t: number) => '共 ' + t + ' 条', onChange: (p: number) => { reviewPage = p; loadReviews(); } }"
        :scroll="{ x: 980 }" :locale="{ emptyText: '暂无' + sampleStatusLabel[reviewStatus] + '的轨迹分享。' }">
        <a-table-column title="赛事" data-index="raceName" />
        <a-table-column title="组别" width="110">
          <template #default="{ record }">{{ categoryLabel(record.category) }}</template>
        </a-table-column>
        <a-table-column title="分享用户" width="140">
          <template #default="{ record }">{{ record.userNickname || '-' }}</template>
        </a-table-column>
        <a-table-column title="轨迹距离" width="110">
          <template #default="{ record }">{{ record.distanceM ? (record.distanceM / 1000).toFixed(2) + ' km' : '-' }}</template>
        </a-table-column>
        <a-table-column title="提交时间" width="160">
          <template #default="{ record }">{{ record.createdAt?.replace('T', ' ').slice(0, 16) }}</template>
        </a-table-column>
        <a-table-column title="操作" width="220">
          <template #default="{ record }">
            <a-button size="small" type="link" @click="previewReview = record">预览轨迹</a-button>
            <template v-if="record.status === 'PENDING'">
              <a-button size="small" type="link" @click="doReview(record, true)">通过</a-button>
              <a-button size="small" type="link" danger @click="doReview(record, false)">拒绝</a-button>
            </template>
          </template>
        </a-table-column>
      </a-table>
    </section>
    </template>
    <template v-else>
    <div class="race-toolbar">
      <a-input v-model:value="keyword" placeholder="搜索赛事、城市" allow-clear style="width:240px" @press-enter="load" @change="load" />
      <span class="tools">
        <a-button :disabled="!selectedRaceIds.length" :loading="batchRechecking" @click="batchRecheck">批量检索补全{{ selectedRaceIds.length ? `（${selectedRaceIds.length}）` : '' }}</a-button>
        <a-button @click="openQuad">批量 AI 配图（四宫格）</a-button>
        <a-button type="primary" @click="openCreate">新增赛事</a-button>
      </span>
    </div>
    <p v-if="batchProgress" class="quad-tip">{{ batchProgress }}</p>
    <div v-if="batchSummary.length" class="panel" style="margin-bottom:12px">
      <strong>批量检索结果汇总</strong>
      <p v-for="(line, i) in batchSummary" :key="i" class="quad-tip" style="margin:4px 0">{{ line }}</p>
    </div>
    <section class="panel race-table-panel">
    <a-table :data-source="races" row-key="id" :row-selection="rowSelection" :pagination="{ pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (t: number) => '共 ' + t + ' 场' }">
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
          <a-button size="small" type="link" @click="openCopy(record)">复制</a-button>
          <a-button size="small" type="link" :loading="recheckingIds.includes(record.id)" @click="recheckOne(record)">检索检查</a-button>
          <a-button size="small" type="link" @click="openRoute(record)">轨迹</a-button>
          <a-button size="small" type="link" danger @click="remove(record)">删除</a-button>
        </template>
      </a-table-column>
    </a-table>
    </section>
    </template>
    <a-modal v-model:open="editOpen" :title="editingId ? '编辑赛事' : copying ? '复制赛事（保存为新记录）' : '新增赛事'" centered
      :width="'min(880px, calc(100vw - 32px))'"
      :body-style="{ maxHeight: 'calc(100vh - 220px)', overflowY: 'auto', paddingRight: '4px' }">
      <div class="search-panel">
        <div class="search-row">
          <span class="search-tip">只填赛事名称和年份即可联网检索官方记录，省份/城市等字段自动带出填入表单（保存仍需点保存）</span>
          <a-input v-model:value="searchYear" type="number" placeholder="年份" style="width:96px" />
          <a-button :loading="searching" @click="runSearch">检索补全</a-button>
        </div>
        <template v-if="searchResult">
          <p class="quad-tip" style="margin-top:8px">{{ searchResult.message }}（核实日期 {{ searchResult.verifiedAt }}）</p>
          <p v-if="searchResult.engines?.length" class="search-sources">
            搜索引擎：<span v-for="e in searchResult.engines" :key="e.engine">{{ e.engine }} {{ e.state }}{{ e.detail ? `（${e.detail}）` : '' }}</span>
          </p>
          <p v-if="searchResult.sources.length" class="search-sources">
            来源：<a v-for="s in searchResult.sources" :key="s.url" :href="s.url" target="_blank" rel="noopener noreferrer">{{ s.host }}{{ s.official ? '（官方）' : '' }}</a>
          </p>
          <p v-if="searchResult.candidates?.length" class="search-sources">
            候选链接（可手动打开核对）：<a v-for="s in searchResult.candidates" :key="'c'+s.url" :href="s.url" target="_blank" rel="noopener noreferrer">{{ s.title || s.host }}{{ s.official ? '（官方）' : '' }}</a>
          </p>
        </template>
      </div>
      <a-form layout="vertical" class="race-edit-form">
        <a-form-item class="span-2" label="赛事图片（城市地标横图，自动裁剪 640×360）">
          <div class="image-row">
            <img v-if="form.imageUrl" :src="form.imageUrl as string" class="image-preview" alt="" />
            <div v-else class="image-empty">无图片时列表显示默认马拉松图</div>
            <label class="upload-button">上传图片<input type="file" accept="image/*" hidden @change="pickImage" /></label>
            <a-button @click="openAiSingle">AI 生成</a-button>
            <a-button v-if="form.imageUrl" type="link" danger @click="form.imageUrl = undefined">移除</a-button>
          </div>
          <a-input v-model:value="form.imageUrl as string" placeholder="或粘贴图片链接 https://…" style="margin-top:8px" />
        </a-form-item>
        <a-form-item v-for="f in fields" :key="f.key" :label="f.label" :class="{ 'span-2': f.type === 'textarea' }">
          <a-textarea v-if="f.type === 'textarea'" v-model:value="form[f.key] as string" :rows="3" />
          <a-input v-else v-model:value="form[f.key] as string" :type="f.type === 'date' ? 'date' : f.type === 'number' ? 'number' : 'text'" />
        </a-form-item>
      </a-form>
      <template #footer>
        <a-button @click="editOpen = false">取消</a-button>
        <a-button type="primary" @click="save">保存</a-button>
      </template>
    </a-modal>


    <a-drawer v-model:open="routeDrawerOpen" :title="'赛事轨迹 · ' + (routeRace?.name ?? '')" width="560">
      <template v-if="routeAdmin">
        <p v-if="!routeAdmin.categories.length" class="quad-tip">本赛事尚未填写可识别的组别（项目里填「全程马拉松、半程马拉松」等），先编辑赛事补上组别。</p>
        <template v-else>
          <div class="route-cat-tabs">
            <button v-for="c in routeAdmin.categories" :key="c" :class="{ on: routeCategory === c }"
              @click="routeCategory = c; officialUrl = ''">{{ categoryLabel(c) }}</button>
          </div>
          <h3 class="route-h">官方路线图（{{ categoryLabel(routeCategory) }}）</h3>
          <img v-if="routeAdmin.officialImages[routeCategory]" :src="routeAdmin.officialImages[routeCategory]"
            class="official-preview" alt="官方路线图" />
          <p v-else class="quad-tip">该组别暂无官方图，详情页会回退赛事的「官方路线图链接」。</p>
          <div class="image-row" style="margin-top:8px">
            <label class="upload-button">上传官方图<input type="file" accept="image/*" hidden @change="pickOfficialImage" /></label>
            <a-button v-if="routeAdmin.officialImages[routeCategory]" type="link" danger @click="removeOfficial">移除</a-button>
          </div>
          <a-input v-model:value="officialUrl" placeholder="或粘贴图片链接 https://…（上传后自动填入）" style="margin-top:8px" />
          <a-button type="primary" :loading="routeBusy" style="margin-top:8px" @click="saveOfficial">保存官方图</a-button>

          <h3 class="route-h">实测轨迹样本</h3>
          <div class="image-row">
            <label class="upload-button">上传 GPX/FIT/TCX<input type="file" accept=".gpx,.fit,.tcx" hidden @change="uploadSample" /></label>
            <span class="quad-tip">解析轨迹点后直接公开为{{ categoryLabel(routeCategory) }}样本</span>
          </div>
          <template v-if="routeAdmin.myCandidates.length">
            <p class="quad-tip" style="margin-top:12px">或选自己已标注本赛事的记录（他人轨迹走用户分享+审核）：</p>
            <div v-for="c in routeAdmin.myCandidates" :key="c.activityId" class="candidate-row">
              <span>{{ c.startTime.replace('T', ' ').slice(0, 16) }}</span>
              <span class="quad-meta">{{ categoryLabel(routeAdmin.candidateCategories[c.activityId] ?? '') }} · {{ c.distanceM ? (c.distanceM / 1000).toFixed(2) + ' km' : '-' }}</span>
              <a-button size="small" type="link" :loading="routeBusy" @click="sampleFromActivity(c.activityId)">选为样本</a-button>
            </div>
          </template>
          <div v-for="sample in routeAdmin.samples" :key="sample.id" class="candidate-row">
            <span>{{ categoryLabel(sample.category) }}</span>
            <span class="quad-meta">{{ sample.source === 'ADMIN' ? '管理端' : '用户分享' }}{{ sample.userNickname ? ' · ' + sample.userNickname : '' }} · {{ sample.distanceM ? (sample.distanceM / 1000).toFixed(2) + ' km' : '-' }} · {{ sampleStatusLabel[sample.status] }}</span>
            <a-button size="small" type="link" danger @click="removeSample(sample.id)">删除</a-button>
          </div>
          <p v-if="!routeAdmin.samples.length" class="quad-tip">暂无样本。</p>
        </template>
      </template>
    </a-drawer>

    <a-modal :open="!!previewReview" title="轨迹预览" :width="720" :footer="null" @cancel="previewReview = null">
      <template v-if="previewReview">
        <p class="quad-tip">{{ previewReview.raceName }} · {{ categoryLabel(previewReview.category) }} ·
          {{ previewReview.userNickname || '跑友' }}分享 · {{ previewReview.distanceM ? (previewReview.distanceM / 1000).toFixed(2) + ' km' : '-' }}</p>
        <RaceRouteMap :points="previewReview.points" :height="420" />
        <div v-if="previewReview.status === 'PENDING'" class="ai-actions">
          <a-button danger @click="doReview(previewReview, false)">拒绝</a-button>
          <a-button type="primary" @click="doReview(previewReview, true)">通过并公开</a-button>
        </div>
      </template>
    </a-modal>

    <a-modal v-model:open="aiOpen" title="AI 生成赛事图" :width="640" :footer="null" :mask-closable="!aiGenerating">
      <label class="ai-label">提示词（城市地标风景图自动生成，可修改）</label>
      <textarea v-model="aiPrompt" class="ai-textarea" rows="4" :disabled="aiGenerating" />
      <div v-if="aiGenerating" class="ai-progress"><a-spin /><span>正在生成图片，已等待 {{ aiElapsed }} 秒，通常约半分钟，请勿关闭…</span></div>
      <img v-if="aiPreview" :src="aiPreview" class="ai-preview" alt="AI 生成预览" />
      <div class="ai-actions">
        <a-button :disabled="aiGenerating" @click="aiOpen = false">取消</a-button>
        <a-button :loading="aiGenerating" @click="generateSingle">{{ aiPreview ? '重新生成' : '开始生成' }}</a-button>
        <a-button v-if="aiPreview" type="primary" :disabled="aiGenerating" @click="useSingle">使用这张图</a-button>
      </div>
    </a-modal>
    <a-modal v-model:open="quadOpen" title="批量 AI 配图（四宫格队列）" :width="820" :footer="null" :mask-closable="!quadGenerating">
      <p class="quad-tip">选任意多场无图赛事（8/12/16 场或全选），后端按每 4 场一组四宫格逐组生成、自动裁剪；单组失败不中断后续，可单独重试。已有图的赛事不会被覆盖。已选 {{ quadSelected.length }} 场，共 {{ quadGroupCount }} 组。</p>
      <div class="quad-tools">
        <a-button size="small" :disabled="quadGenerating" @click="selectAllNoImage">全选无图（{{ noImageRaces.length }}）</a-button>
        <a-button size="small" :disabled="quadGenerating" @click="clearQuadSelection">清空</a-button>
      </div>
      <div class="quad-list">
        <label v-for="race in noImageRaces" :key="race.id" class="quad-item">
          <a-checkbox :checked="quadSelected.includes(race.id)" :disabled="quadGenerating"
            @change="(e: any) => toggleQuad(race, e.target.checked)" />
          <span class="quad-race">{{ race.name }}</span>
          <span class="quad-meta">{{ race.raceDate ?? '日期待定' }} · {{ race.city || race.province || '' }}{{ race.landmark ? ' · ' + race.landmark : '' }}</span>
        </label>
        <p v-if="!noImageRaces.length" class="quad-tip">没有无图的未来赛事了。</p>
      </div>
      <div v-if="quadGenerating || quadGroups.length" class="quad-progress">
        <div class="quad-progress-bar"><span :style="{ width: (quadGroups.length ? quadDoneGroups / quadGroups.length * 100 : 0) + '%' }"></span></div>
        <span>进度：第 {{ Math.min(quadDoneGroups + (quadGenerating ? 1 : 0), quadGroups.length) }}/{{ quadGroups.length }} 组，已完成 {{ quadDoneRaces }} 场{{ quadGenerating ? `，已等待 ${quadElapsed} 秒` : '' }}</span>
      </div>
      <div v-for="(group, gi) in quadGroups" :key="gi" class="quad-group">
        <div class="quad-group-head">
          <strong>第 {{ gi + 1 }} 组</strong>
          <span class="quad-meta">{{ group.races.map(r => r.city || r.name).join('、') }}</span>
          <span class="quad-status">{{ group.assigned ? '已入库' : group.status === 'SUCCEEDED' ? '已生成' : group.status === 'FAILED' ? '失败：' + group.message : group.status === 'RUNNING' ? '生成中…' : '排队中' }}</span>
          <a-button v-if="group.status === 'FAILED'" size="small" :disabled="quadGenerating" @click="retryGroup(group)">重试本组</a-button>
          <a-button v-if="group.status === 'SUCCEEDED' && !group.assigned" size="small" :loading="quadAssigning" @click="confirmGroup(group)">本组确认入库</a-button>
        </div>
        <p class="quad-prompt">{{ group.prompt }}</p>
        <div v-if="group.previews.length" class="quad-preview">
          <figure v-for="item in group.previews" :key="item.race.id">
            <img :src="item.imageUrl" alt="" />
            <figcaption>{{ item.race.name }}</figcaption>
          </figure>
        </div>
      </div>
      <div class="ai-actions">
        <a-button :disabled="quadGenerating" @click="quadOpen = false">关闭</a-button>
        <a-button :loading="quadGenerating" :disabled="!quadSelected.length" @click="generateQuad">{{ quadGroups.length ? '重新生成全部' : `开始生成（${quadGroupCount} 组）` }}</a-button>
        <a-button v-if="quadHasPreview" type="primary" :loading="quadAssigning" :disabled="quadGenerating" @click="confirmQuad">全部确认入库</a-button>
      </div>
    </a-modal>
  </div>
</template>

<style scoped>
.admin-races header{margin-bottom:16px;display:flex;justify-content:space-between;align-items:flex-start;gap:16px;flex-wrap:wrap}
.ai-race-entry{display:inline-flex;align-items:center;padding:8px 18px;border-radius:8px;background:var(--green-soft);color:var(--green);font-weight:600;font-size:14px}
.ai-race-entry:hover{text-decoration:none;filter:brightness(.97)}
.admin-races h1{margin:0;font-size:24px}
.subtitle{font-size:13px;margin-top:4px}
.race-tabs{display:flex;gap:4px;border-bottom:1px solid var(--border);margin-bottom:18px}
.race-tabs button{background:none;border:none;cursor:pointer;padding:10px 18px;font-size:15px;color:var(--muted);border-bottom:2px solid transparent;margin-bottom:-1px}
.race-tabs button.on{color:var(--blue-text);font-weight:600;border-bottom-color:var(--blue)}
.race-toolbar{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:14px}
.tools{display:flex;gap:8px}
.race-table-panel{padding:8px 18px 4px}
.sync-panel{padding:20px 22px 8px}
.danger-tag{color:#dc2626;background:rgba(220,38,38,.1)}
.sync-message{color:var(--muted);font-size:13px}
.sync-panel :deep(.ant-table table){table-layout:fixed}
.sync-panel :deep(.ant-table-thead th){white-space:nowrap}
.sync-head{display:flex;justify-content:space-between;align-items:flex-start;gap:16px;margin-bottom:16px}
.sync-head p{margin:4px 0 0;color:var(--muted);font-size:13px;max-width:760px;line-height:1.7}
.sync-head .ant-btn{flex-shrink:0}
.race-thumb{width:72px;aspect-ratio:16/9;object-fit:cover;border-radius:6px}
.no-image{color:var(--muted,#84938a);font-size:12px}
.image-row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.image-preview{width:192px;aspect-ratio:16/9;object-fit:cover;border-radius:8px}
.image-empty{width:192px;aspect-ratio:16/9;display:flex;align-items:center;justify-content:center;border:1px dashed var(--border,#d9d9d9);border-radius:8px;color:var(--muted,#84938a);font-size:12px;text-align:center;padding:8px}
.upload-button{display:inline-flex;align-items:center;height:32px;padding:0 14px;border:1px solid var(--border,#d9d9d9);border-radius:8px;cursor:pointer;background:var(--surface,#fff)}

.ai-label{display:block;font-size:13px;color:var(--muted,#5b6f62);margin:10px 0 6px}
.ai-textarea{width:100%;border:1px solid var(--border,#d9d9d9);border-radius:8px;padding:8px 10px;background:var(--surface,#fff);color:inherit;font:inherit;resize:vertical}
.ai-progress{display:flex;align-items:center;gap:10px;margin-top:14px;color:var(--muted,#5b6f62);font-size:13px}
.ai-preview{width:100%;aspect-ratio:16/9;object-fit:cover;border-radius:10px;margin-top:14px}
.ai-actions{display:flex;justify-content:flex-end;gap:8px;margin-top:16px}
.quad-tip{color:var(--muted,#5b6f62);font-size:13px;margin:0 0 8px}
.quad-tools{display:flex;gap:8px;margin-bottom:8px}
.quad-progress{display:flex;align-items:center;gap:10px;margin:14px 0 4px;font-size:13px;color:var(--muted,#5b6f62)}
.quad-progress-bar{flex:1;height:8px;border-radius:99px;background:var(--border,#e5e7eb);overflow:hidden}
.quad-progress-bar span{display:block;height:100%;background:#16a34a;transition:width .4s}
.quad-group{border:1px solid var(--border,#e5e7eb);border-radius:10px;padding:10px 12px;margin-top:10px}
.quad-group-head{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.quad-status{margin-left:auto;font-size:12px;color:var(--muted,#5b6f62)}
.quad-prompt{font-size:12px;color:var(--muted,#84938a);margin:6px 0 0;word-break:break-all}
.quad-list{max-height:220px;overflow:auto;border:1px solid var(--border,#e5e7eb);border-radius:10px;padding:6px 12px}
.quad-item{display:flex;align-items:center;gap:8px;padding:6px 0;cursor:pointer}
.quad-race{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.quad-meta{color:var(--muted,#84938a);font-size:12px;flex-shrink:0}
.quad-preview{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:14px}
.quad-preview figure{margin:0}
.quad-preview img{width:100%;aspect-ratio:16/9;object-fit:cover;border-radius:8px}
.quad-preview figcaption{font-size:12px;color:var(--muted,#5b6f62);margin-top:4px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}

.route-cat-tabs{display:flex;gap:20px;border-bottom:1px solid var(--border);margin-bottom:6px}
.route-cat-tabs button{border:0;background:none;cursor:pointer;padding:8px 2px;font-size:15px;color:var(--muted);border-bottom:2px solid transparent;margin-bottom:-1px}
.route-cat-tabs button.on{color:var(--text);font-weight:700;border-bottom-color:#6d4fc2}
.route-h{font-size:15px;margin:20px 0 8px}
.official-preview{width:100%;max-height:320px;object-fit:contain;background:var(--soft,#f3f6f4);border-radius:10px}
.candidate-row{display:flex;align-items:center;gap:10px;padding:8px 0;border-top:1px solid var(--border,#eef1ee)}
.candidate-row .quad-meta{flex:1}
.review-filter{display:inline-flex;background:var(--soft,#eef3f0);border-radius:99px;padding:3px;flex-shrink:0}
.review-filter button{border:0;background:transparent;cursor:pointer;padding:5px 14px;border-radius:99px;font-size:13px;color:var(--muted)}
.review-filter button.on{background:#6d4fc2;color:#fff;font-weight:600}

.search-panel{border:1px solid var(--border,#e5e7eb);border-radius:10px;padding:12px 14px;margin-bottom:16px}
.search-row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.search-tip{flex:1;min-width:220px;color:var(--muted,#5b6f62);font-size:13px}
.search-fields{display:grid;grid-template-columns:1fr 1fr;gap:6px 16px;margin-top:6px}
.search-field{display:flex;align-items:center;gap:8px;cursor:pointer;font-size:13px}
.search-field-label{color:var(--muted,#5b6f62);flex-shrink:0}
.search-field-value{font-weight:600;word-break:break-all}
.search-sources{font-size:12px;color:var(--muted,#84938a);margin:8px 0 0;display:flex;gap:12px;flex-wrap:wrap}
@media (max-width:720px){.search-fields{grid-template-columns:1fr}}
.race-edit-form{display:grid;grid-template-columns:1fr 1fr;column-gap:20px}
.race-edit-form .span-2{grid-column:span 2}
@media (max-width:720px){.race-edit-form{grid-template-columns:1fr}.race-edit-form .span-2{grid-column:span 1}}
</style>
