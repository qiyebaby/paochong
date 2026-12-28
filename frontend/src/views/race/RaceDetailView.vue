<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { message, Modal, Button as AButton, Tag as ATag, Modal as AModal } from 'ant-design-vue';
import {
  raceApi, raceRouteApi, statusColor, weekday,
  type Race, type RaceAnnouncement, type RaceRouteCategory,
} from '../../api/race';
import { errorMessage } from '../../api/client';
import defaultRaceImage from '../../assets/images/race-default.svg';
import RaceRouteMap from './RaceRouteMap.vue';

const props = defineProps<{ id: string }>();
const race = ref<Race | null>(null);
const announcements = ref<RaceAnnouncement[]>([]);
const routeCategories = ref<RaceRouteCategory[]>([]);
const activeCategory = ref('');
const routeMode = ref<'measured' | 'official'>('measured');
const shareOpen = ref(false);
const shareActivityId = ref<number | null>(null);
const sharing = ref(false);
const announcementCategories = ['定档公告', '报名开启', '竞赛规程', '领物须知', '交通管制', '路线图', '赛事报道'];
const grouped = computed(() => announcementCategories.map(c => ({
  category: c,
  items: announcements.value.filter(a => a.category === c || (c === '定档公告' && a.category === '定档')),
})));
const currentRoute = computed(() =>
  routeCategories.value.find(c => c.category === activeCategory.value) ?? routeCategories.value[0]);
const categoryLabel = (c: string) => c === '全程' ? '全程马拉松' : c === '半程' ? '半程马拉松' : c;

const infoItems = computed(() => {
  const r = race.value;
  if (!r) return [];
  const items: { label: string; value: string }[] = [
    { label: '比赛日期', value: r.raceDate ? `${r.raceDate} ${weekday(r.raceDate)}` : '待官方确认' },
    { label: '起跑时间', value: r.startTime ?? '待官方确认' },
    { label: '项目', value: r.events ?? '待官方确认' },
    { label: '规模', value: r.scale ? r.scale + ' 人' : '待官方确认' },
    { label: '起点', value: r.startPoint ?? '待官方确认' },
    { label: '终点', value: r.finishPoint ?? '待官方确认' },
    { label: '报名时间', value: `${r.registrationStart ?? '待官方确认'} 至 ${r.registrationEnd ?? '待官方确认'}` },
    { label: '报名费', value: r.entryFee ?? '待官方确认' },
  ];
  if (r.lotteryDate) items.push({ label: '抽签日期', value: r.lotteryDate });
  if (r.paymentDeadline) items.push({ label: '缴费截止', value: r.paymentDeadline });
  return items;
});

async function load() {
  try {
    const d = await raceApi.detail(props.id);
    race.value = d.race; announcements.value = d.announcements;
    const route = await raceRouteApi.view(d.race.id);
    routeCategories.value = route.categories;
    if (!routeCategories.value.some(c => c.category === activeCategory.value))
      activeCategory.value = routeCategories.value[0]?.category ?? '';
    // 当前组别无实测但有官方图时默认看官方图，反之默认实测
    const cur = routeCategories.value.find(c => c.category === activeCategory.value);
    if (cur && !cur.points.length && cur.officialImageUrl) routeMode.value = 'official';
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
function openShare() {
  shareActivityId.value = currentRoute.value?.myCandidates[0]?.activityId ?? null;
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
onMounted(load);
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
        <p v-if="race.statusNote" class="warn">{{ race.statusNote }}</p>
        <div class="info-grid">
          <div v-for="item in infoItems" :key="item.label" class="info-item">
            <span>{{ item.label }}</span><strong>{{ item.value }}</strong>
          </div>
          <div v-if="race.officialWebsite" class="info-item">
            <span>组委会官网</span>
            <strong><a :href="race.officialWebsite" target="_blank" rel="noopener">官方网站</a></strong>
          </div>
        </div>
        <p class="source" v-if="race.sourceUrl">数据来源：<a :href="race.sourceUrl" target="_blank" rel="noopener">官方来源</a>
          <span v-if="race.sourceVerifiedAt"> · 核实于 {{ race.sourceVerifiedAt.slice(0, 10) }}</span></p>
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
        <div v-if="routeCategories.length > 1" class="category-tabs" role="tablist" aria-label="组别">
          <button v-for="c in routeCategories" :key="c.category" role="tab"
            :class="{ on: currentRoute?.category === c.category }"
            @click="activeCategory = c.category">{{ categoryLabel(c.category) }}</button>
        </div>
        <template v-if="currentRoute">
          <p class="route-note">
            数据来自跑友上传的手表轨迹，样本越多越接近真实；受设备精度影响，距离、爬升、海拔可能有偏差。
            <span v-if="currentRoute.sampleCount">当前{{ categoryLabel(currentRoute.category) }}已公开 {{ currentRoute.sampleCount }} 条样本。</span>
          </p>
          <RaceRouteMap v-if="routeMode === 'measured' && currentRoute.points.length"
            :key="currentRoute.category" :points="currentRoute.points" :height="420" />
          <div v-else-if="routeMode === 'measured'" class="route-empty">
            暂无实测轨迹{{ currentRoute.myCandidates.length ? '，把你的参赛轨迹分享出来，帮后来跑友看清路线' : '' }}
          </div>
          <img v-else-if="currentRoute.officialImageUrl" class="official-img"
            :src="currentRoute.officialImageUrl" alt="官方路线图" />
          <div v-else class="route-empty">官方路线图暂未公布</div>

          <div class="share-row">
            <template v-if="currentRoute.myShare">
              <span class="share-state">{{ currentRoute.myShare.status === 'PENDING' ? '你的轨迹已提交，待审核' : '你的轨迹已公开在本页' }}</span>
              <a-button size="small" @click="withdrawShare">撤回分享</a-button>
            </template>
            <a-button v-else-if="currentRoute.myCandidates.length" size="small" type="primary" @click="openShare">
              上传我的轨迹
            </a-button>
            <span v-else class="share-hint">参赛记录标注到本赛事后，可在此分享轨迹</span>
          </div>
        </template>
        <div v-else class="route-empty">本赛事组别待官方确认，暂无轨迹</div>
      </section>

      <section class="panel">
        <h2>官方公告</h2>
        <div v-for="g in grouped" :key="g.category" class="ann-group">
          <strong>{{ g.category }}</strong>
          <span v-if="!g.items.length" class="none">暂未公布</span>
          <a v-for="a in g.items" :key="a.id" :href="a.url" target="_blank" rel="noopener" class="ann-link">
            {{ a.title }}<small v-if="a.sourceName">（{{ a.sourceName }}）</small>
          </a>
        </div>
      </section>
    </div>

    <a-modal v-model:open="shareOpen" title="分享我的参赛轨迹" :width="520" :footer="null">
      <p class="share-tip">
        分享后，仅这条记录的 <strong>GPS 轨迹点</strong> 会在审核通过后公开显示在本赛事
        {{ currentRoute ? categoryLabel(currentRoute.category) : '' }}组别的路线图上，所有能访问马历的用户可见；
        心率、配速、时间等其他数据不会公开。你可以随时在本页撤回。
      </p>
      <label v-for="c in currentRoute?.myCandidates ?? []" :key="c.activityId" class="candidate">
        <input type="radio" name="share-activity" :value="c.activityId" v-model="shareActivityId" />
        <span>{{ c.startTime.replace('T', ' ').slice(0, 16) }}</span>
        <span class="candidate-dist">{{ fmtKm(c.distanceM) }}</span>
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
.race-detail{display:flex;flex-direction:column;gap:14px}
.panel{width:100%;background:var(--surface,#fff);border:1px solid var(--border,#e5e7eb);border-radius:14px;padding:16px 20px}
.hero{display:flex;justify-content:space-between;gap:16px;align-items:flex-start;background:linear-gradient(120deg,#e9f5ed,#f6f9f7);color:#26352d}
:global([data-theme='dark'] .hero){background:linear-gradient(120deg,#123324,#0f1f17);color:#e6f2ea}
.hero h1{margin:0 0 6px;font-size:22px;display:flex;gap:6px;align-items:center;flex-wrap:wrap}
.hero p{margin:0;color:#5b6f62}
:global([data-theme='dark'] .hero p){color:#a9c4b2}
.warn{color:#d97706!important;margin-top:6px!important}
.actions{display:flex;gap:8px;flex-shrink:0;flex-wrap:wrap;align-items:center}
h2{margin:0;font-size:17px}
.source{color:var(--muted,#84938a);font-size:12px;margin:10px 0 0}
.hero-thumb{width:200px;aspect-ratio:16/9;object-fit:cover;border-radius:12px;flex-shrink:0}
.hero-main{flex:1;min-width:0}
.fav-btn{display:inline-flex;align-items:center;justify-content:center;width:46px;height:46px;border:0;border-radius:50%;background:transparent;cursor:pointer;padding:0}
.fav-btn:hover{background:rgba(245,166,35,.14)}
.info-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:8px 18px;margin-top:12px}
.info-item{display:flex;flex-direction:column;gap:1px;min-width:0}
.info-item span{font-size:12px;color:#7d8f83}
:global([data-theme='dark'] .info-item span){color:#8fae9a}
.info-item strong{font-size:14px;font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.detail-columns{display:grid;grid-template-columns:1fr 1fr;gap:14px;align-items:start}
@media(max-width:1100px){.detail-columns{grid-template-columns:1fr}}
.route-head{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.route-switch{display:inline-flex;background:var(--soft,#eef3f0);border-radius:99px;padding:3px}
.route-switch button{border:0;background:transparent;cursor:pointer;padding:5px 16px;border-radius:99px;font-size:13px;color:var(--muted,#5b6f62)}
.route-switch button.on{background:#6d4fc2;color:#fff;font-weight:600}
.category-tabs{display:flex;gap:22px;margin-top:12px;border-bottom:1px solid var(--border,#e5e7eb)}
.category-tabs button{border:0;background:none;cursor:pointer;padding:8px 2px;font-size:15px;color:var(--muted,#5b6f62);border-bottom:2px solid transparent;margin-bottom:-1px}
.category-tabs button.on{color:var(--text,#26352d);font-weight:700;border-bottom-color:#6d4fc2}
.route-note{margin:12px 0;padding:9px 12px;border-left:3px solid #6d4fc2;background:rgba(109,79,194,.07);border-radius:0 8px 8px 0;color:var(--muted,#5b6f62);font-size:13px;line-height:1.6}
.route-empty{height:420px;display:flex;align-items:center;justify-content:center;color:var(--muted,#84938a);background:var(--soft,#f3f6f4);border-radius:10px;font-size:14px;padding:20px;text-align:center}
.official-img{width:100%;max-height:560px;object-fit:contain;background:var(--soft,#f3f6f4);border-radius:10px}
.share-row{display:flex;align-items:center;gap:10px;margin-top:12px;flex-wrap:wrap}
.share-state{color:#16a34a;font-size:13px}
.share-hint{color:var(--muted,#84938a);font-size:12px}
.share-tip{color:var(--muted,#5b6f62);font-size:13px;line-height:1.7;margin:0 0 12px}
.candidate{display:flex;align-items:center;gap:10px;padding:9px 12px;border:1px solid var(--border,#e5e7eb);border-radius:10px;margin-bottom:8px;cursor:pointer}
.candidate-dist{margin-left:auto;color:var(--muted,#84938a)}
.share-actions{display:flex;justify-content:flex-end;gap:8px;margin-top:16px}
.ann-group{display:flex;gap:12px;align-items:baseline;padding:9px 0;border-top:1px solid var(--border,#eef1ee);flex-wrap:wrap}
.ann-group strong{min-width:76px}
.none{color:var(--muted,#84938a)}
.ann-link{margin-right:10px}
@media(max-width:700px){.hero{flex-direction:column}.hero-thumb{width:100%}}
</style>
