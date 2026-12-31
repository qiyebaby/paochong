<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { message, Modal, Button as AButton, Tag as ATag, Modal as AModal } from 'ant-design-vue';
import {
  raceApi, raceRouteApi, statusColor, weekday,
  type Race, type RaceAnnouncement, type RaceEdition, type RaceRouteCategory,
} from '../../api/race';
import { errorMessage } from '../../api/client';
import defaultRaceImage from '../../assets/images/race-default.svg';
import RaceRouteMap from './RaceRouteMap.vue';
import ActivitySeriesChart from '../activities/ActivitySeriesChart.vue';

const props = defineProps<{ id: string }>();
const route = useRoute();
const router = useRouter();
const editions = ref<RaceEdition[]>([]);
const race = ref<Race | null>(null);
const announcements = ref<RaceAnnouncement[]>([]);
const routeCategories = ref<RaceRouteCategory[]>([]);
const activeCategory = ref('');
const routeMode = ref<'measured' | 'official'>('measured');
const shareOpen = ref(false);
const shareActivityId = ref<string | null>(null);
const sharing = ref(false);
const announcementCategories = ['定档公告', '报名开启', '竞赛规程', '领物须知', '交通管制', '路线图', '赛事报道'];
const grouped = computed(() => announcementCategories.map(c => ({
  category: c,
  items: announcements.value.filter(a => a.category === c || (c === '定档公告' && a.category === '定档')),
})));
const currentRoute = computed(() =>
  routeCategories.value.find(c => c.category === activeCategory.value) ?? routeCategories.value[0]);
// 官方路线文字按组别分段（全程/半程），左官方图区无图片时直接显示对应组别路线
const officialRouteText = computed(() => {
  const desc = race.value?.routeDescription?.trim();
  if (!desc) return '';
  const cat = currentRoute.value?.category;
  const lines = desc.split(/\n+/).map(x => x.trim()).filter(Boolean);
  const hit = lines.find(x => cat === '半程' ? /半程|半马/.test(x) : /全程|全马/.test(x));
  return (hit ?? desc).replace(/^(全程马拉松|半程马拉松|全马|半马)\s*[:：]\s*/, '');
});
const categoryLabel = (c: string) => c === '全程' ? '全程马拉松' : c === '半程' ? '半程马拉松' : c;
// 组别奖牌图标：全马 42 / 半马 21 / 其他按距离取整；有公开实测样本或官方图彩色、无轨迹灰色
const categoryHasRoute = (c: RaceRouteCategory) => c.sampleCount > 0 || !!c.officialImageUrl || c.points.length > 0 || !!race.value?.routeDescription;
const categoryIconText = (c: RaceRouteCategory) =>
  c.category === '全程' ? '42' : c.category === '半程' ? '21' : String(Math.round(c.distanceM / 1000));
const categoryIconClass = (c: RaceRouteCategory) =>
  !categoryHasRoute(c) ? 'none' : c.category === '全程' ? 'full' : c.category === '半程' ? 'half' : 'other';

// 统一 16px 线性图标（viewBox 24），档案与基本信息共用，保证图标同尺寸、标签同宽对齐
const icons: Record<string, string> = {
  distance: 'M4 19.5A2.5 2.5 0 0 1 6.5 17H20V4H6.5A2.5 2.5 0 0 0 4 6.5v13zM4 19.5A2.5 2.5 0 0 0 6.5 22H20v-5',
  route: 'M9 20l-5.5-2.5v-13L9 7l6-2.5L20.5 7v13L15 17.5 9 20zM9 7v13M15 4.5v13',
  elevation: 'M3 20l6-11 4 6 3-4 5 9H3z',
  clock: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5l3 2',
  level: 'M12 3l2.5 5.3 5.8.8-4.2 4 1 5.8L12 16.2 6.9 18.9l1-5.8-4.2-4 5.8-.8L12 3z',
  start: 'M5 21V4m0 1h11l-2.5 3.5L16 12H5',
  finish: 'M5 21V4m0 1h12v7H5m7-7v7m-7-3.5h12',
  calendar: 'M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM4 10h16M8 3v4M16 3v4',
  users: 'M16 20v-1.5A3.5 3.5 0 0 0 12.5 15h-5A3.5 3.5 0 0 0 4 18.5V20M10 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM20 20v-1.5a3.5 3.5 0 0 0-2.5-3.4M15.5 4.2a3.5 3.5 0 0 1 0 6.6',
  ticket: 'M4 8a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v2a2.5 2.5 0 0 0 0 5v1a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-1a2.5 2.5 0 0 0 0-5V8zM13 6v2m0 3v2m0 3v2',
  globe: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM3.5 9h17M3.5 15h17M12 3c2.5 2.6 3.8 5.7 3.8 9S14.5 18.4 12 21c-2.5-2.6-3.8-5.7-3.8-9S9.5 5.6 12 3z',
  source: 'M6 3h9l4 4v14H6zM14 3v5h5M9 13h6M9 17h6',
  upload: 'M12 16V4m0 0L7.5 8.5M12 4l4.5 4.5M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3',
};
const officialDistance = computed(() => {
  const m = currentRoute.value?.distanceM;
  if (!m) return '待官方确认';
  const km = m / 1000;
  return (Number.isInteger(km) ? String(km) : km.toFixed(4).replace(/0+$/, '').replace(/\.$/, '')) + ' km';
});
const archiveItems = computed(() => {
  const r = race.value;
  if (!r) return [];
  const level = [r.levelCaa ? r.levelCaa + '类' : '', r.levelWa ?? ''].filter(Boolean).join(' · ');
  const dateOnly = (v?: string | null) => v ? v.slice(0, 10) : '待官方确认';
  const items: { icon: string; label: string; value: string; center?: boolean; wide?: boolean; compact?: boolean }[] = [
    { icon: 'route', label: '官方距离', value: officialDistance.value },
    { icon: 'elevation', label: '累计爬升', value: r.elevationGain ?? '待官方确认' },
    // 两列：左起跑时间、右关门时间；关门分全马/半马时保留两行
    { icon: 'clock', label: '起跑时间', value: r.startTime ?? '待官方确认' },
    { icon: 'clock', label: '关门时间', value: r.cutoffTime ?? '待官方确认' },
    { icon: 'start', label: '起点', value: r.startPoint ?? '待官方确认' },
    { icon: 'finish', label: '终点', value: r.finishPoint ?? '待官方确认' },
    { icon: 'calendar', label: '比赛日期', value: r.raceDate ? `${r.raceDate} ${weekday(r.raceDate)}` : '待官方确认' },
    { icon: 'level', label: '赛事级别', value: level || '待官方确认' },
    { icon: 'route', label: '项目', value: r.events ?? '待官方确认' },
    { icon: 'users', label: '规模', value: r.scale ? r.scale + ' 人' : '待官方确认' },
    { icon: 'calendar', label: '报名时间', compact: true, value: `${dateOnly(r.registrationStart)} ~ ${dateOnly(r.registrationEnd)}` },
    { icon: 'ticket', label: '报名费', value: r.entryFee ?? '待官方确认' },
  ];
  if (r.lotteryDate) items.push({ icon: 'calendar', label: '抽签日期', value: r.lotteryDate });
  if (r.paymentDeadline) items.push({ icon: 'clock', label: '缴费截止', value: r.paymentDeadline });
  return items;
});
const hasAnnouncements = computed(() => announcements.value.length > 0);

async function load() {
  try {
    const d = await raceApi.detail(props.id);
    race.value = d.race; announcements.value = d.announcements; editions.value = d.editions ?? [];
    const route = await raceRouteApi.view(d.race.id);
    routeCategories.value = route.categories;
    if (!routeCategories.value.some(c => c.category === activeCategory.value))
      activeCategory.value = routeCategories.value[0]?.category ?? '';
    // 当前组别无实测但有官方图时默认看官方图，反之默认实测
    const cur = routeCategories.value.find(c => c.category === activeCategory.value);
    if (cur && !cur.points.length && (cur.officialImageUrl || race.value?.routeDescription)) routeMode.value = 'official';
  } catch (e) { message.error(errorMessage(e)); }
}
async function toggleFavorite() {
  if (!race.value) return;
  try {
    if (race.value.favorite) await raceApi.unfavorite(race.value.id);
    else await raceApi.favorite(race.value.id);
    await load();
  } catch (e) { message.error(errorMessage(e)); }
}
const shareCandidates = computed(() => {
  const seen = new Set<string>();
  return routeCategories.value.flatMap(c => c.myCandidates).filter(c =>
    seen.has(c.activityId) ? false : (seen.add(c.activityId), true));
});
function openShare() {
  const all = shareCandidates.value;
  if (!all.length) {
    message.info('暂无已标注到本赛事的记录：先把参赛记录标注到本赛事（运动记录详情里可标注，自动识别的也可以），再回来上传。');
    return;
  }
  if (!all.some(c => c.hasRoute !== false)) {
    message.info('已标注到本赛事的记录还没有 GPS 轨迹点：先打开该记录详情等轨迹同步完成，再回来上传。');
    return;
  }
  // 当前 TAB 组别没有候选、其他组别有时，自动切到记录所在组别，不再误报未标注
  const preferred = currentRoute.value?.myCandidates.find(c => c.hasRoute !== false)
    ?? all.find(c => c.hasRoute !== false) ?? all[0];
  if (preferred.category && preferred.category !== currentRoute.value?.category)
    activeCategory.value = preferred.category;
  shareActivityId.value = preferred.activityId;
  shareOpen.value = true;
}
async function confirmShare() {
  if (!race.value || !shareActivityId.value || sharing.value) return;
  sharing.value = true;
  try {
    await raceRouteApi.share(race.value.id, shareActivityId.value);
    shareOpen.value = false;
    message.success('已提交，审核通过后轨迹会公开在本页');
    await load();
  } catch (e) { message.error(errorMessage(e)); }
  finally { sharing.value = false; }
}
function withdrawShare() {
  const share = currentRoute.value?.myShare;
  if (!race.value || !share) return;
  Modal.confirm({
    title: '撤回轨迹分享？',
    content: '撤回后这条轨迹立即不再公开显示，你之后可以重新分享。',
    okText: '撤回', cancelText: '取消',
    onOk: async () => {
      await raceRouteApi.withdraw(race.value!.id, share.id);
      message.success('已撤回');
      await load();
    },
  });
}
const fmtKm = (m?: number) => m == null ? '-' : (m / 1000).toFixed(2) + ' km';
// 候选记录 startTime 为 UTC 存储的无时区时间，显示转 Asia/Shanghai（原直接截取会慢 8 小时）
const fmtCandidateTime = (t: string) => {
  const d = new Date(t.replace(' ', 'T').replace(/Z$/, '') + 'Z');
  if (Number.isNaN(d.getTime())) return t.replace('T', ' ').slice(0, 16);
  return d.toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false,
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }).replace(/\//g, '-');
};
// 分圈详情：只展示赛道聚合列（公里/累计距离/海拔/爬升/下降/坡度/配速建议），无分享者个人数据
const splits = computed(() => currentRoute.value?.splits ?? []);
const hasSplits = computed(() => !!currentRoute.value?.points.length && splits.value.length > 0);
// 海拔剖面直接复用运动详情「海拔变化趋势」组件，只喂公开样本剖面点（累计距离+海拔）
const elevationSeriesPoints = computed(() =>
  (currentRoute.value?.elevationProfile ?? []).map(([km, alt]) =>
    ({ distanceM: km * 1000, pace: null, heartRate: null, cadence: null, altitude: alt })));
const fmtSplitNum = (v?: number | null, digits = 0) =>
  v == null ? '-' : v.toFixed(digits);
const fmtGrade = (v?: number | null) => v == null ? '-' : (v > 0 ? '+' : '') + v.toFixed(1) + '%';
const fmtAdvice = (v?: number | null) => v == null ? '-' : (v > 0 ? '+' : '') + v + 's';
// 跑友实测汇总：后端按已公开样本聚合（多份取平均），距离偏差相对官方距离
const measuredSummary = computed(() => currentRoute.value?.measuredSummary ?? null);
const summaryItems = computed(() => {
  const m = measuredSummary.value;
  if (!m) return [];
  const officialKm = (currentRoute.value?.distanceM ?? 0) / 1000;
  const dev = m.avgDistanceKm != null && officialKm > 0 ? m.avgDistanceKm - officialKm : null;
  const devText = dev == null ? '-'
    : `${dev > 0 ? '+' : ''}${dev.toFixed(2)} km (${dev > 0 ? '+' : ''}${(dev / officialKm * 100).toFixed(2)}%)`;
  const num = (v?: number | null, unit = '', digits = 0) =>
    v == null ? '-' : v.toFixed(digits) + unit;
  return [
    { label: '实测样本', value: `${m.sampleCount} 份实测` },
    { label: '实测平均距离', value: num(m.avgDistanceKm, ' km', 2) },
    { label: '距离偏差', value: devText },
    { label: '累计爬升', value: num(m.avgAscentM, ' m') },
    { label: '累计下降', value: num(m.avgDescentM, ' m') },
    { label: '最高海拔', value: num(m.avgMaxAltitudeM, ' m', 1) },
    { label: '最低海拔', value: num(m.avgMinAltitudeM, ' m', 1) },
    { label: '平均坡度', value: num(m.avgGradePercent, '%', 2) },
    { label: '最大坡度', value: num(m.maxGradePercent, '%', 1) },
  ];
});
function switchEdition(e: RaceEdition) {
  if (e.current || String(e.id) === props.id) return;
  // 整页切到该届赛事（轨迹/档案/分圈/汇总/公告随详情接口刷新），保留当前组别，URL 同步可分享/后退
  router.push({ path: `/races/${e.id}`,
    query: activeCategory.value ? { category: activeCategory.value } : undefined });
}
onMounted(() => {
  const q = route.query.category;
  if (typeof q === 'string' && q) activeCategory.value = q;
  load();
});
watch(() => props.id, () => { shareOpen.value = false; load(); });
</script>

<template>
  <div v-if="race" class="race-detail">
    <section class="panel hero">
      <img class="hero-thumb" :src="race.imageUrl || defaultRaceImage" alt="赛事图片" />
      <div class="hero-main">
        <h1>{{ race.name }}
          <a-tag v-if="race.levelCaa" color="green">田协{{ race.levelCaa }}类</a-tag>
          <a-tag v-if="race.levelWa" color="gold">{{ race.levelWa }}</a-tag>
          <a-tag :color="statusColor[race.status] ?? 'default'">{{ race.status }}</a-tag>
        </h1>
        <p>{{ race.raceDate ? race.raceDate + ' ' + weekday(race.raceDate) : '日期待官方确认' }}
          <span v-if="race.startTime"> · {{ race.startTime }} 起跑</span>
          · {{ [race.province, race.city, race.district].filter(Boolean).join('·') || '地点待官方确认' }}</p>
        <p v-if="race.intro" class="hero-intro">{{ race.intro }}</p>
        <p v-if="race.statusNote" class="warn">{{ race.statusNote }}</p>
      </div>
      <div class="actions">
        <button type="button" class="fav-btn" :class="{ active: race.favorite }" :title="race.favorite ? '取消收藏' : '收藏'" :aria-label="race.favorite ? '取消收藏' : '收藏'" @click="toggleFavorite"><svg viewBox="0 0 24 24" width="28" height="28" aria-hidden="true"><path d="M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.4l-5.8 3.1 1.1-6.5L2.6 9.4l6.5-.9z" :fill="race.favorite ? '#f5a623' : 'none'" stroke="#f5a623" stroke-width="1.6" stroke-linejoin="round"/></svg></button>
        <a-button v-if="race.registrationUrl" type="primary" :href="race.registrationUrl" target="_blank">官方报名</a-button>
      </div>
    </section>

    <div class="detail-columns">
      <section class="panel route-panel">
        <div class="route-head">
          <h2>路线轨迹</h2>
          <div v-if="currentRoute" class="route-switch" role="tablist" aria-label="轨迹类型">
            <button role="tab" :class="{ on: routeMode === 'measured' }" @click="routeMode = 'measured'">实测轨迹</button>
            <button role="tab" :class="{ on: routeMode === 'official' }" @click="routeMode = 'official'">官方图</button>
          </div>
        </div>
        <div v-if="editions.length" class="year-switch" role="tablist" aria-label="年份届次">
          <button v-for="e in editions" :key="e.id" type="button" role="tab"
            class="year-card" :class="{ on: e.current }" :title="e.name"
            @click="switchEdition(e)">
            <strong>{{ e.year }}</strong><span>{{ e.label }}</span>
          </button>
        </div>
        <div v-if="routeCategories.length" class="category-tabs" role="tablist" aria-label="组别">
          <button v-for="c in routeCategories" :key="c.category" role="tab"
            :class="{ on: currentRoute?.category === c.category }"
            :title="categoryHasRoute(c) ? '已有轨迹' : '暂无轨迹'"
            @click="activeCategory = c.category">
            <svg class="cat-medal" :class="categoryIconClass(c)" viewBox="0 0 24 24" aria-hidden="true">
              <path class="ribbon" d="M8.5 3L12 9l3.5-6h-2.2L12 5.6 10.7 3z" />
              <circle cx="12" cy="15.5" r="6.5" />
              <text x="12" y="18.2" text-anchor="middle">{{ categoryIconText(c) }}</text>
            </svg>{{ categoryLabel(c.category) }}</button>
        </div>
        <template v-if="currentRoute">
          <p class="route-note">
            数据来自跑友上传的手表轨迹，样本越多越接近真实；受设备精度影响，距离、爬升、海拔可能有偏差。
            <span v-if="currentRoute.sampleCount">当前{{ categoryLabel(currentRoute.category) }}已公开 {{ currentRoute.sampleCount }} 条样本。</span>
          </p>
          <RaceRouteMap v-if="routeMode === 'measured' && currentRoute.points.length"
            :key="currentRoute.category" :points="currentRoute.points" :height="380" />
          <div v-else-if="routeMode === 'measured'" class="route-empty">
            暂无实测轨迹{{ currentRoute.myCandidates.length ? '，把你的参赛轨迹分享出来，帮后来跑友看清路线' : '' }}
          </div>
          <template v-else>
            <img v-if="currentRoute.officialImageUrl" class="official-img"
              :src="currentRoute.officialImageUrl" alt="官方路线图" />
            <div v-else-if="officialRouteText" class="official-text">
              <h3>官方路线 · {{ categoryLabel(currentRoute.category) }}</h3>
              <p>{{ officialRouteText }}</p>
              <a v-if="race.routePageUrl" :href="race.routePageUrl" target="_blank" rel="noopener">官网比赛路线页 ↗</a>
            </div>
            <div v-else class="route-empty">官方路线图暂未公布</div>
            <a v-if="currentRoute.officialImageUrl && race.routePageUrl" class="official-page-link"
              :href="race.routePageUrl" target="_blank" rel="noopener">官网比赛路线页 ↗</a>
          </template>

        </template>
        <div v-else class="route-empty">本赛事组别待官方确认，暂无轨迹</div>
      </section>

      <section class="panel profile-panel">
        <div class="profile-head">
          <h2>赛道档案</h2>
          <div class="profile-upload">
            <template v-if="currentRoute?.myShare">
              <span class="share-state">{{ currentRoute.myShare.status === 'PENDING' ? '轨迹待审核' : '轨迹已公开' }}</span>
              <button type="button" class="upload-btn ghost" @click="withdrawShare">撤回</button>
            </template>
            <button v-else type="button" class="upload-btn" @click="openShare">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="icons.upload" /></svg>
              上传我的轨迹
            </button>
          </div>
        </div>
        <div class="archive-list">
          <div v-for="item in archiveItems" :key="item.label" class="kv-row" :class="{ center: item.center, wide: item.wide }">
            <span class="kv-icon"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="icons[item.icon]" /></svg></span>
            <span class="kv-label">{{ item.label }}</span>
            <strong class="kv-value" :class="{ 'kv-value-center': item.center, compact: item.compact }"><span class="kv-value-block"><span v-for="(line, i) in item.value.split('\n')" :key="i">{{ line }}</span></span></strong>
          </div>
          <div v-if="race.officialWebsite" class="kv-row">
          <span class="kv-icon"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="icons.globe" /></svg></span>
          <span class="kv-label">组委会官网</span>
          <strong class="kv-value"><a :href="race.officialWebsite" target="_blank" rel="noopener">官方网站</a></strong>
        </div>
          <div v-if="race.sourceUrl" class="kv-row center">
          <span class="kv-icon"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="icons.source" /></svg></span>
          <span class="kv-label">数据来源</span>
          <strong class="kv-value kv-value-center"><span class="kv-value-block"><a :href="race.sourceUrl" target="_blank" rel="noopener">官方来源</a><span v-if="race.sourceVerifiedAt" class="verified">核实于 {{ race.sourceVerifiedAt.slice(0, 10) }}</span></span></strong>
        </div>
        </div>
      </section>
    </div>

    <div v-if="hasSplits" class="splits-columns">
      <section class="panel splits-panel">
        <h2>分圈详情</h2>
        <div class="splits-table-wrap">
          <table class="splits-table">
            <thead><tr>
              <th>公里</th><th>累计距离</th><th>海拔(m)</th><th>爬升(m)</th>
              <th>下降(m)</th><th>坡度</th><th>配速建议</th>
            </tr></thead>
            <tbody>
              <tr v-for="sp in splits" :key="sp.km">
                <td>{{ sp.km }}</td>
                <td>{{ sp.cumulativeKm.toFixed(2) }} km</td>
                <td>{{ fmtSplitNum(sp.altitudeM, 1) }}</td>
                <td>{{ fmtSplitNum(sp.ascentM) }}</td>
                <td>{{ fmtSplitNum(sp.descentM) }}</td>
                <td>{{ fmtGrade(sp.gradePercent) }}</td>
                <td>{{ fmtAdvice(sp.paceAdviceSeconds) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="splits-note">分圈由已公开实测轨迹计算（不含分享者个人数据）；配速建议按坡度以平地 5'00"/km 为基准估算增减秒数，仅供参考。</p>
      </section>
      <div class="splits-side-column">
        <section class="panel elevation-panel">
          <div class="profile-wrap">
            <ActivitySeriesChart v-if="elevationSeriesPoints.length >= 2" :key="currentRoute?.category"
              title="海拔变化趋势" metric="altitude" :points="elevationSeriesPoints" source="轨迹采样" />
            <div v-else class="profile-empty">该轨迹无海拔数据，暂无海拔剖面</div>
          </div>
        </section>
        <section v-if="measuredSummary" class="panel measured-summary">
            <h3>跑友实测汇总</h3>
            <div class="summary-grid">
              <div v-for="item in summaryItems" :key="item.label" class="summary-item">
                <span>{{ item.label }}</span><strong>{{ item.value }}</strong>
              </div>
            </div>
            <p class="summary-note">基于已公开实测样本聚合，多份取平均；平均坡度=累计爬升/实测距离，最大坡度为分圈坡度绝对值最大者。</p>
        </section>
      </div>
    </div>

    <section v-if="hasAnnouncements" class="panel">
      <h2>官方公告</h2>
      <div v-for="g in grouped" :key="g.category" class="ann-group">
        <strong>{{ g.category }}</strong>
        <span v-if="!g.items.length" class="none">暂未公布</span>
        <a v-for="a in g.items" :key="a.id" :href="a.url" target="_blank" rel="noopener" class="ann-link">
          {{ a.title }}<small v-if="a.sourceName">（{{ a.sourceName }}）</small>
        </a>
      </div>
    </section>

    <a-modal v-model:open="shareOpen" title="分享我的参赛轨迹" :width="520" :footer="null">
      <p class="share-tip">
        分享后，仅这条记录的 <strong>GPS 轨迹点与海拔</strong> 会在审核通过后公开显示在本赛事
        {{ currentRoute ? categoryLabel(currentRoute.category) : '' }}组别的路线图上，所有能访问马历的用户可见；
        海拔只用于生成分圈详情与海拔剖面；心率、配速、时间等其他数据不会公开。你可以随时在本页撤回。
      </p>
      <label v-for="c in shareCandidates" :key="c.activityId" class="candidate">
        <input type="radio" name="share-activity" :value="c.activityId" v-model="shareActivityId" :disabled="c.hasRoute === false" />
        <span>{{ fmtCandidateTime(c.startTime) }}</span>
        <span v-if="c.category" class="candidate-cat">{{ categoryLabel(c.category) }}</span>
        <span class="candidate-dist">{{ fmtKm(c.distanceM) }}{{ c.hasRoute === false ? ' · 无GPS轨迹' : '' }}</span>
      </label>
      <div class="share-actions">
        <a-button @click="shareOpen = false">取消</a-button>
        <a-button type="primary" :loading="sharing" :disabled="!shareActivityId" @click="confirmShare">
          确认分享，提交审核
        </a-button>
      </div>
    </a-modal>
  </div>
</template>

<style scoped>
.race-detail{display:flex;flex-direction:column;gap:12px}
.panel{width:100%;background:var(--surface,#fff);border:1px solid var(--border,#e5e7eb);border-radius:14px;padding:14px 18px}
.hero{display:flex;justify-content:space-between;gap:20px;align-items:center;padding:14px 20px;background:linear-gradient(120deg,#e9f5ed,#f6f9f7);color:#26352d}
:global([data-theme='dark'] .hero){background:linear-gradient(120deg,#123324,#0f1f17);color:#e6f2ea}
.hero h1{margin:0 0 8px;font-size:26px;line-height:1.3;display:flex;gap:6px;align-items:center;flex-wrap:wrap}
.hero p{margin:0;color:#5b6f62;font-size:15px;line-height:1.6}
.hero-intro{margin-top:10px!important;font-size:14.5px;line-height:1.75;color:#43564a!important;max-width:860px}
:global([data-theme='dark'] .hero-intro){color:#c2d8c9!important}
:global([data-theme='dark'] .hero p){color:#a9c4b2}
.warn{color:#d97706!important;margin-top:6px!important}
.actions{display:flex;gap:8px;flex-shrink:0;flex-wrap:wrap;align-items:center}
h2{margin:0;font-size:18px}
.hero-thumb{width:224px;aspect-ratio:16/9;object-fit:cover;border-radius:12px;flex-shrink:0}
.hero-main{flex:1;min-width:0}
.fav-btn{display:inline-flex;align-items:center;justify-content:center;width:40px;height:40px;border:0;border-radius:50%;background:transparent;cursor:pointer;padding:0}
.fav-btn:hover{background:rgba(245,166,35,.14)}
.archive-list{margin-top:10px;display:grid;grid-template-columns:1fr 1fr;gap:4px 28px;flex:1;align-content:space-evenly}
@media(max-width:640px){.archive-list{grid-template-columns:1fr}}
.kv-row{display:flex;align-items:flex-start;gap:9px;min-height:44px;padding:8px 0;border-bottom:1px solid var(--border,#eef1ee);min-width:0}
.kv-row.wide{grid-column:1/-1;align-items:center;min-height:40px}
.kv-row.wide .kv-value{white-space:normal}
.kv-value.compact{font-size:clamp(13px,1.55vw,15px);white-space:nowrap}

.kv-icon{margin-top:2px;flex:0 0 20px;width:20px;height:20px;display:inline-flex;align-items:center;justify-content:center;color:#2e7d4f}
:global([data-theme='dark'] .kv-icon){color:#7bc79a}
.kv-icon svg{width:16px!important;height:16px!important;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
.kv-label{flex:0 0 68px;padding-top:1px;font-size:13.5px;color:var(--muted,#7d8f83);white-space:nowrap}
.kv-value{flex:1;min-width:0;font-size:15px;font-weight:600;line-height:1.55;overflow-wrap:anywhere;white-space:pre-line}
.kv-row.center{align-items:center}
.kv-row.center .kv-label{padding-top:0}
.kv-row.center .kv-value,.kv-value-center{display:flex;justify-content:flex-start;text-align:left}
.kv-value-block{display:flex;flex-direction:column;align-items:flex-start;width:fit-content;max-width:100%;text-align:left}
.kv-value-block>span,.kv-value-block>a{display:block;text-align:left}
.verified{display:block;font-weight:400;color:var(--muted,#84938a);font-size:12px;line-height:1.5}
.detail-columns{display:grid;grid-template-columns:1fr 1fr;gap:14px;align-items:stretch}
.route-panel,.profile-panel{display:flex;flex-direction:column;height:100%}
@media(max-width:1100px){.detail-columns{grid-template-columns:1fr}}
.route-panel{padding:12px 16px}
.route-head{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.route-switch{display:inline-flex;background:var(--soft,#eef3f0);border-radius:99px;padding:3px}
.route-switch button{border:0;background:transparent;cursor:pointer;padding:4px 14px;border-radius:99px;font-size:13px;color:var(--muted,#5b6f62)}
.route-switch button.on{background:#6d4fc2;color:#fff;font-weight:600}
.year-switch{display:flex;gap:6px;margin-top:8px;overflow-x:auto;padding-bottom:1px}
.year-card{flex:0 0 auto;display:flex;flex-direction:row;align-items:baseline;gap:6px;min-width:0;padding:4px 10px;border:1px solid var(--border,#e5e7eb);border-radius:8px;background:var(--surface,#fff);cursor:pointer;color:var(--muted,#5b6f62)}
.year-card strong{font-size:14px;line-height:1.3;color:var(--text,#26352d)}
.year-card span{font-size:11px;line-height:1.3;white-space:nowrap}
.year-card:hover{border-color:#2e7d4f}
.year-card.on{border-color:#6d4fc2;background:rgba(109,79,194,.08);box-shadow:inset 0 0 0 1px #6d4fc2}
.year-card.on strong{color:#6d4fc2}
.category-tabs{display:flex;gap:20px;margin-top:6px;border-bottom:1px solid var(--border,#e5e7eb)}
.category-tabs button{display:inline-flex;align-items:center;gap:5px;border:0;background:none;cursor:pointer;padding:5px 2px;font-size:14.5px;color:var(--muted,#5b6f62);border-bottom:2px solid transparent;margin-bottom:-1px}
.category-tabs button.on{color:var(--text,#26352d);font-weight:700;border-bottom-color:#6d4fc2}
.cat-medal{width:20px!important;height:20px!important;flex-shrink:0}
.cat-medal circle{fill:currentColor}
.cat-medal .ribbon{fill:currentColor;opacity:.55}
.cat-medal text{fill:#fff;font-size:7.5px;font-weight:800}
.cat-medal.full{color:#d97706}
.cat-medal.half{color:#0e9f6e}
.cat-medal.other{color:#6d4fc2}
.cat-medal.none{color:#b6beb8}
.route-note{margin:8px 0;padding:5px 10px;border-left:3px solid #6d4fc2;background:rgba(109,79,194,.07);border-radius:0 8px 8px 0;color:var(--muted,#5b6f62);font-size:12px;line-height:1.5}
.route-empty{flex:1;min-height:380px;display:flex;align-items:center;justify-content:center;color:var(--muted,#84938a);background:var(--soft,#f3f6f4);border-radius:10px;font-size:14px;padding:20px;text-align:center}
.official-img{width:100%;max-height:560px;object-fit:contain;background:var(--soft,#f3f6f4);border-radius:10px}
.official-text{flex:1;min-height:380px;background:var(--soft,#f3f6f4);border-radius:10px;padding:22px 24px;overflow-y:auto}
.official-text h3{margin:0 0 14px;font-size:16px;color:#6d4fc2}
.official-text p{margin:0;font-size:15px;line-height:2;white-space:pre-line;overflow-wrap:anywhere}
.official-text a,.official-page-link{display:inline-block;margin-top:16px;font-size:13px;color:#2e7d4f}
.official-page-link{margin-top:10px}
.profile-head{display:flex;align-items:center;justify-content:space-between;gap:12px}
.profile-upload{display:flex;align-items:center;gap:8px;flex-shrink:0}
.upload-btn{display:inline-flex;align-items:center;gap:5px;height:28px;padding:0 11px;border:1px solid #2e7d4f;border-radius:7px;background:#2e7d4f;color:#fff;font-size:12.5px;font-weight:600;cursor:pointer;white-space:nowrap}
.upload-btn:hover{background:#276b43}
.upload-btn svg{width:13px!important;height:13px!important;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
.upload-btn.ghost{background:transparent;color:var(--muted,#5b6f62);border-color:var(--border,#d8ded9);font-weight:500}
.upload-btn.ghost:hover{color:#c0392b;border-color:#c0392b;background:transparent}
.share-state{color:#16a34a;font-size:12px;white-space:nowrap}
.share-tip{color:var(--muted,#5b6f62);font-size:13px;line-height:1.7;margin:0 0 12px}
.candidate{display:flex;align-items:center;gap:10px;padding:9px 12px;border:1px solid var(--border,#e5e7eb);border-radius:10px;margin-bottom:8px;cursor:pointer}
.candidate-cat{color:#6d4fc2;font-weight:600;font-size:13px}
.candidate-dist{margin-left:auto;color:var(--muted,#84938a)}
.share-actions{display:flex;justify-content:flex-end;gap:8px;margin-top:16px}
.splits-columns{display:grid;grid-template-columns:1fr 1fr;gap:14px;align-items:stretch}
@media(max-width:1100px){.splits-columns{grid-template-columns:1fr}}
.splits-panel{display:flex;flex-direction:column;height:100%}
.splits-side-column{display:flex;flex-direction:column;gap:14px;height:100%;min-width:0}
.elevation-panel{display:flex;flex-direction:column}
.splits-side-column>.measured-summary{flex:1}
.splits-table-wrap{flex:1;min-height:0;overflow:auto;max-height:760px;margin-top:12px;border:1px solid var(--border,#eef1ee);border-radius:10px}
.splits-table{width:100%;border-collapse:collapse;font-size:14px}
.splits-table th{position:sticky;top:0;background:var(--soft,#f3f6f4);color:var(--muted,#5b6f62);font-weight:600;padding:13px 10px;text-align:center;white-space:nowrap}
.splits-table td{padding:13px 10px;text-align:center;border-top:1px solid var(--border,#eef1ee);white-space:nowrap}
.profile-wrap{display:flex;align-items:flex-start}
.profile-wrap>:deep(.overview-chart){flex:1;width:100%;border:none;background:transparent;border-radius:0;padding:0}
.profile-empty{flex:1;display:flex;align-items:center;justify-content:center;color:var(--muted,#84938a);font-size:14px;min-height:240px}
.measured-summary{display:flex;flex-direction:column}
.measured-summary h3{margin:0 0 6px;font-size:15px;font-weight:650}
.summary-grid{display:flex;flex-direction:column;flex:1;justify-content:space-evenly}
.summary-item{display:flex;align-items:center;justify-content:space-between;gap:16px;min-width:0;padding:9px 2px;border-top:1px solid var(--border,#eef1ee)}
.summary-item:first-child{border-top:none}
.summary-item span{font-size:13px;color:var(--muted,#84938a);white-space:nowrap}
.summary-item strong{font-size:16px;font-weight:650;white-space:nowrap;text-align:right}
.summary-note{margin:12px 0 0;font-size:12px;line-height:1.5;color:var(--muted,#84938a)}
.splits-note{margin:10px 0 0;color:var(--muted,#84938a);font-size:12px;line-height:1.5}
.ann-group{display:flex;gap:12px;align-items:baseline;padding:9px 0;border-top:1px solid var(--border,#eef1ee);flex-wrap:wrap}
.ann-group strong{min-width:76px}
.none{color:var(--muted,#84938a)}
.ann-link{margin-right:10px}
@media(max-width:700px){.hero{flex-direction:column}.hero-thumb{width:100%}}
</style>
