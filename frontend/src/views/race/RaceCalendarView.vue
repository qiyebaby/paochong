<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { message, Button as AButton, Tag as ATag, Input as AInput, Spin as ASpin, Alert as AAlert, Pagination as APagination } from 'ant-design-vue';
import { raceApi, statusColor, weekday, type Race, type RaceBoard, type MyRaces } from '../../api/race';
import { errorMessage } from '../../api/client';
import defaultRaceImage from '../../assets/images/race-default.svg';

const router = useRouter();
const board = ref<RaceBoard | null>(null);
const my = ref<MyRaces>({ favorites: [], reminders: [] });
const loading = ref(true);
const tab = ref<'all' | 'my'>('all');
const keyword = ref(''); const province = ref(''); const level = ref(''); const status = ref('');
const now = new Date();
const viewYear = ref(now.getFullYear()); const viewMonth = ref(now.getMonth() + 1);
const selectedDay = ref('');
const page = ref(1); const pageSize = ref(10);

const monthKey = computed(() => `${viewYear.value}-${String(viewMonth.value).padStart(2, '0')}`);
const calendarDays = computed(() => {
  const first = new Date(viewYear.value, viewMonth.value - 1, 1);
  const startOffset = (first.getDay() + 6) % 7;
  const daysInMonth = new Date(viewYear.value, viewMonth.value, 0).getDate();
  const todayIso = iso(new Date());
  const cells: { day: number; date: string; count: number; inMonth: boolean; isToday: boolean }[] = [];
  for (let i = 0; i < startOffset; i++) {
    const d = new Date(viewYear.value, viewMonth.value - 1, i - startOffset + 1);
    cells.push({ day: d.getDate(), date: iso(d), count: 0, inMonth: false, isToday: iso(d) === todayIso });
  }
  for (let d = 1; d <= daysInMonth; d++) {
    const date = `${monthKey.value}-${String(d).padStart(2, '0')}`;
    cells.push({ day: d, date, count: (board.value?.races ?? []).filter(r => r.raceDate === date).length, inMonth: true, isToday: date === todayIso });
  }
  return cells;
});
function iso(d: Date) { return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`; }
const filtered = computed(() => {
  const list = tab.value === 'my' ? my.value.favorites : (board.value?.races ?? []);
  return selectedDay.value ? list.filter(r => r.raceDate === selectedDay.value) : list;
});
const shown = computed(() => filtered.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value));
watch([tab, selectedDay, keyword, province, level, status], () => { page.value = 1; });
function onPageChange(p: number, size: number) { page.value = p; pageSize.value = size; }

async function load() {
  loading.value = true;
  try {
    board.value = await raceApi.board({ keyword: keyword.value, province: province.value, level: level.value, status: status.value });
    my.value = await raceApi.my();
  } catch (e) { message.error(errorMessage(e)); }
  finally { loading.value = false; }
}
function shiftMonth(delta: number) {
  const d = new Date(viewYear.value, viewMonth.value - 1 + delta, 1);
  viewYear.value = d.getFullYear(); viewMonth.value = d.getMonth() + 1; selectedDay.value = '';
}
function pickDay(date: string, count: number) { selectedDay.value = selectedDay.value === date || !count ? '' : date; }
async function toggleFavorite(race: Race) {
  try {
    if (race.favorite) await raceApi.unfavorite(race.id);
    else await raceApi.favorite(race.id);
    await load();
  } catch (e) { message.error(errorMessage(e)); }
}
onMounted(load);
</script>

<template>
  <div class="race-page">
    <section class="race-hero">
      <div>
        <h1>马拉松日历</h1>
        <p>发现全国马拉松赛事，规划下一场奔跑。数据只认官方来源，查不到的标注待官方确认。</p>
        <p v-if="board" class="stats-line">
          本月 {{ board.monthCount }} 场 · 近30天 {{ board.upcomingCount }} 场 · 本年 {{ board.yearCount }} 场 · 已完赛 {{ board.finishedCount }} 场
          <span v-if="board.updatedAt"> · 数据核实于 {{ board.updatedAt.slice(0, 10) }}</span>
        </p>
      </div>
      <div class="hero-actions">
        <a-button :type="tab === 'all' ? 'primary' : 'default'" @click="tab = 'all'">全部赛事</a-button>
        <a-button :type="tab === 'my' ? 'primary' : 'default'" @click="tab = 'my'">我的收藏<span v-if="my.favorites.length">（{{ my.favorites.length }}）</span></a-button>
      </div>
    </section>

    <a-alert v-if="tab === 'my'" v-for="r in my.reminders" :key="r.raceId + r.type" type="warning" show-icon class="reminder"
      :message="`${r.raceName}：${r.type} ${r.dueDate}（${r.daysLeft === 0 ? '今天' : '还有 ' + r.daysLeft + ' 天'}）`" />

    <div class="race-layout">
      <section class="panel calendar-panel">
        <header>
          <strong>赛事日历</strong>
          <span class="month-nav">
            <a-button size="small" @click="shiftMonth(-1)">‹</a-button>
            <b>{{ viewYear }}年{{ viewMonth }}月</b>
            <a-button size="small" @click="shiftMonth(1)">›</a-button>
          </span>
        </header>
        <div class="week-head"><span v-for="w in ['一','二','三','四','五','六','日']" :key="w">周{{ w }}</span></div>
        <div class="days">
          <button v-for="c in calendarDays" :key="c.date" type="button" class="day"
            :class="{ dim: !c.inMonth, has: c.count > 0, selected: selectedDay === c.date, today: c.isToday }"
            @click="pickDay(c.date, c.count)">
            <span class="day-num">{{ c.day }}</span>
            <span v-if="c.count" class="day-count">{{ c.count }}场</span>
          </button>
        </div>
        <p class="hint">点有赛事的日期只看当天，再点一次取消。</p>
      </section>

      <section class="panel list-panel">
        <header class="filters">
          <strong>{{ tab === 'my' ? '我的收藏' : '近期赛事' }}</strong>
          <a-input v-model:value="keyword" placeholder="搜索赛事、城市" allow-clear style="width:180px" @press-enter="load" @change="load" />
          <select v-model="province" class="filter-select" @change="load"><option value="">省份</option><option v-for="p in board?.provinces ?? []" :key="p" :value="p">{{ p }}</option></select>
          <select v-model="level" class="filter-select" @change="load"><option value="">等级</option><option v-for="l in ['A','B','C','白金标','金标','精英标','标牌']" :key="l" :value="l">{{ l.length === 1 ? '田协' + l + '类' : l }}</option></select>
          <select v-model="status" class="filter-select" @change="load"><option value="">报名状态</option><option v-for="s in ['未开始','报名中','抽签中','待缴费','已截止','已完赛','待官方确认']" :key="s" :value="s">{{ s }}</option></select>
        </header>
        <a-spin :spinning="loading">
          <div v-if="!shown.length && !loading" class="empty">{{ tab === 'my' ? '还没有收藏赛事，在全部赛事里点星标收藏。' : '暂无符合条件的赛事。' }}</div>
          <article v-for="race in shown" :key="race.id" class="race-card" @click="router.push('/races/' + race.id)">
            <img class="race-thumb" :src="race.imageUrl || defaultRaceImage" :alt="race.city ? race.city + '赛事图片' : '马拉松赛事图片'" loading="lazy" />
            <div class="race-main">
              <h3>{{ race.name }}
                <a-tag v-if="race.levelCaa" color="green">田协{{ race.levelCaa }}类</a-tag>
                <a-tag v-if="race.levelWa" color="gold">{{ race.levelWa }}</a-tag>
                <span v-if="race.hasRoute" class="route-badge" title="已有轨迹"><svg viewBox="0 0 24 24" width="13" height="13" aria-hidden="true"><path d="M4 19c4-1 3-6 7-7s4-5 9-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-dasharray="3 2.4"/><circle cx="4" cy="19" r="2" fill="currentColor"/><circle cx="20" cy="6" r="2" fill="currentColor"/></svg>轨迹</span>
              </h3>
              <p>
                <span v-if="race.raceDate">{{ race.raceDate }} {{ weekday(race.raceDate) }}</span>
                <span v-else>日期待官方确认</span>
                <span v-if="race.startTime"> · {{ race.startTime }} 起跑</span>
                <span> · {{ [race.province, race.city].filter(Boolean).join('·') || '地点待官方确认' }}</span>
              </p>
              <p class="sub">
                <span>{{ race.events || '项目待官方确认' }}</span>
                <span v-if="race.registrationEnd"> · 报名截止 {{ race.registrationEnd }}</span>
                <span v-if="race.scale"> · 规模 {{ race.scale }} 人</span>
              </p>
            </div>
            <div class="race-side" @click.stop>
              <a-tag :color="statusColor[race.status] ?? 'default'">{{ race.status }}</a-tag>
              <button type="button" class="fav-btn" :class="{ active: race.favorite }" :title="race.favorite ? '取消收藏' : '收藏'" :aria-label="race.favorite ? '取消收藏' : '收藏'" @click="toggleFavorite(race)"><svg viewBox="0 0 24 24" width="28" height="28" aria-hidden="true"><path d="M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.4l-5.8 3.1 1.1-6.5L2.6 9.4l6.5-.9z" :fill="race.favorite ? '#f5a623' : 'none'" stroke="#f5a623" stroke-width="1.6" stroke-linejoin="round"/></svg></button>
            </div>
          </article>
        </a-spin>
        <div v-if="filtered.length" class="pagination-row">
          <a-pagination :current="page" :page-size="pageSize" :total="filtered.length" show-size-changer
            :page-size-options="['10', '20', '50']" :show-total="(t: number) => '共 ' + t + ' 场'" @change="onPageChange" />
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.race-page{display:flex;flex-direction:column;gap:14px}
.race-hero{display:flex;justify-content:space-between;gap:16px;align-items:flex-end;padding:20px 22px;border-radius:14px;background:linear-gradient(120deg,#e9f5ed,#f6f9f7 60%,#e3f0e8);color:#26352d}
:global([data-theme='dark'] .race-hero){background:linear-gradient(120deg,#123324,#0f1f17 60%,#14301f);color:#e6f2ea}
.race-hero h1{margin:0 0 6px;font-size:26px}
.race-hero p{margin:0;color:#5b6f62}
:global([data-theme='dark'] .race-hero) p{color:#a9c4b2}
.stats-line{margin-top:8px!important;font-size:13px}
.hero-actions{display:flex;gap:8px;flex-shrink:0}
.reminder{border-radius:10px}
.race-layout{display:grid;grid-template-columns:minmax(400px,5fr) minmax(0,7fr);gap:14px;align-items:start}
.panel{background:var(--surface,#fff);border:1px solid var(--border,#e5e7eb);border-radius:14px;padding:16px}
.panel header{display:flex;justify-content:space-between;align-items:center;gap:10px;margin-bottom:12px;flex-wrap:wrap}
.month-nav{display:flex;align-items:center;gap:8px}
.week-head,.days{display:grid;grid-template-columns:repeat(7,1fr);gap:4px;text-align:center}
.week-head{color:var(--muted,#84938a);font-size:12px;margin-bottom:6px}
.day{display:flex;flex-direction:column;align-items:center;justify-content:flex-start;gap:1px;min-height:48px;border:0;background:transparent;color:var(--text,#26352d);padding:7px 0 5px;border-radius:8px;cursor:pointer}
.day-num{font-size:14px;line-height:1.25}
.day-count{font-size:10px;line-height:1.25;font-weight:600;color:#269b65;letter-spacing:.02em}
.day.dim{opacity:.35}
.day.has .day-num{font-weight:700;color:#197a4e}
.day.today{box-shadow:inset 0 0 0 1px #269b65}
.day:hover{background:var(--surface-muted,#eef6f1)}
.day.selected{background:#269b65}
.day.selected .day-num{color:#fff}
.day.selected .day-count{color:#cdeeda}
.hint{color:var(--muted,#84938a);font-size:12px;margin:10px 0 0}
.filters{justify-content:flex-start!important}
.filters strong{margin-right:auto}
.filter-select{height:32px;padding:0 8px;border:1px solid var(--border,#d9d9d9);border-radius:8px;background:var(--surface,#fff);color:var(--text,#26352d)}
.race-card{display:flex;align-items:center;gap:14px;padding:12px 6px;border-top:1px solid var(--border,#eef1ee);cursor:pointer}
.race-card:hover{background:var(--surface-muted,#f6f9f7)}
.race-card h3{margin:0 0 6px;font-size:16px;display:flex;gap:6px;align-items:center;flex-wrap:wrap}
.race-card p{margin:0;color:var(--muted,#5b6f62);font-size:13px}
.race-card .sub{margin-top:3px}
.race-side{display:flex;flex-direction:column;align-items:flex-end;gap:8px;flex-shrink:0}
.empty{padding:36px 0;text-align:center;color:var(--muted,#84938a)}
@media(max-width:900px){.race-layout{grid-template-columns:1fr}.race-hero{flex-direction:column;align-items:flex-start}}
.race-thumb{width:148px;aspect-ratio:16/9;object-fit:cover;border-radius:10px;flex-shrink:0;background:#e9f5ed}
.race-main{flex:1;min-width:0}
.route-badge{display:inline-flex;align-items:center;gap:3px;padding:1px 7px;border-radius:999px;font-size:11px;font-weight:600;line-height:18px;color:#197a4e;background:#e3f4ea;border:1px solid #bfe6d2}
.route-badge svg{width:13px!important;height:13px!important}
:global([data-theme='dark'] .route-badge){color:#7fd6a8;background:#123324;border-color:#1f4d33}
.pagination-row{display:flex;justify-content:flex-end;padding-top:12px}
.fav-btn{display:inline-flex;align-items:center;justify-content:center;width:46px;height:46px;border:0;border-radius:50%;background:transparent;cursor:pointer;padding:0}
.fav-btn:hover{background:rgba(245,166,35,.14)}
.fav-btn svg{width:28px!important;height:28px!important}
@media(max-width:640px){.race-thumb{width:104px}}
</style>
