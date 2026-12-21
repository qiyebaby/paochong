<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { message, Button as AButton, Tag as ATag, Descriptions as ADescriptions, DescriptionsItem as ADescriptionsItem } from 'ant-design-vue';
import { raceApi, statusColor, weekday, type Race, type RaceAnnouncement } from '../../api/race';
import { errorMessage } from '../../api/client';
import defaultRaceImage from '../../assets/images/race-default.svg';

const props = defineProps<{ id: string }>();
const router = useRouter();
const race = ref<Race | null>(null);
const announcements = ref<RaceAnnouncement[]>([]);
const categories = ['定档公告', '报名开启', '竞赛规程', '领物须知', '交通管制', '路线图', '赛事报道'];
const grouped = computed(() => categories.map(c => ({
  category: c,
  items: announcements.value.filter(a => a.category === c || (c === '定档公告' && a.category === '定档')),
})));

async function load() {
  try {
    const d = await raceApi.detail(props.id);
    race.value = d.race; announcements.value = d.announcements;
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
onMounted(load);
</script>

<template>
  <div v-if="race" class="race-detail">
    <a-button size="small" @click="router.push('/races')">← 返回赛事日历</a-button>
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
      </div>
      <div class="actions">
        <button type="button" class="fav-btn" :class="{ active: race.favorite }" :title="race.favorite ? '取消收藏' : '收藏'" :aria-label="race.favorite ? '取消收藏' : '收藏'" @click="toggleFavorite"><svg viewBox="0 0 24 24" width="28" height="28" aria-hidden="true"><path d="M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.4l-5.8 3.1 1.1-6.5L2.6 9.4l6.5-.9z" :fill="race.favorite ? '#f5a623' : 'none'" stroke="#f5a623" stroke-width="1.6" stroke-linejoin="round"/></svg></button>
        <a-button v-if="race.registrationUrl" type="primary" :href="race.registrationUrl" target="_blank">官方报名</a-button>
      </div>
    </section>

    <section class="panel">
      <h2>基本信息</h2>
      <a-descriptions :column="{ xs: 1, sm: 2, lg: 3 }" bordered size="small">
        <a-descriptions-item label="比赛日期">{{ race.raceDate ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="起跑时间">{{ race.startTime ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="项目">{{ race.events ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="规模">{{ race.scale ? race.scale + ' 人' : '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="起点">{{ race.startPoint ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="终点">{{ race.finishPoint ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="报名时间">{{ race.registrationStart ?? '待官方确认' }} 至 {{ race.registrationEnd ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="报名费">{{ race.entryFee ?? '待官方确认' }}</a-descriptions-item>
        <a-descriptions-item label="抽签日期">{{ race.lotteryDate ?? '-' }}</a-descriptions-item>
        <a-descriptions-item label="缴费截止">{{ race.paymentDeadline ?? '-' }}</a-descriptions-item>
        <a-descriptions-item label="组委会官网">
          <a v-if="race.officialWebsite" :href="race.officialWebsite" target="_blank" rel="noopener">官方网站</a>
          <span v-else>待官方确认</span>
        </a-descriptions-item>
        <a-descriptions-item label="路线图">
          <a v-if="race.routeMapUrl" :href="race.routeMapUrl" target="_blank" rel="noopener">官方路线图</a>
          <span v-else>暂未公布</span>
        </a-descriptions-item>
      </a-descriptions>
      <p class="source" v-if="race.sourceUrl">数据来源：<a :href="race.sourceUrl" target="_blank" rel="noopener">官方来源</a>
        <span v-if="race.sourceVerifiedAt"> · 核实于 {{ race.sourceVerifiedAt.slice(0, 10) }}</span></p>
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
</template>

<style scoped>
.race-detail{display:flex;flex-direction:column;gap:14px;align-items:flex-start}
.panel{width:100%;background:var(--surface,#fff);border:1px solid var(--border,#e5e7eb);border-radius:14px;padding:18px 20px}
.hero{display:flex;justify-content:space-between;gap:16px;align-items:flex-start;background:linear-gradient(120deg,#e9f5ed,#f6f9f7);color:#26352d}
:global([data-theme='dark'] .hero){background:linear-gradient(120deg,#123324,#0f1f17);color:#e6f2ea}
.hero h1{margin:0 0 8px;font-size:24px;display:flex;gap:6px;align-items:center;flex-wrap:wrap}
.hero p{margin:0;color:#5b6f62}
:global([data-theme='dark'] .hero p){color:#a9c4b2}
.warn{color:#d97706!important;margin-top:6px!important}
.actions{display:flex;gap:8px;flex-shrink:0;flex-wrap:wrap}
h2{margin:0 0 12px;font-size:17px}
.source{color:var(--muted,#84938a);font-size:13px;margin:12px 0 0}
.ann-group{display:flex;gap:12px;align-items:baseline;padding:9px 0;border-top:1px solid var(--border,#eef1ee);flex-wrap:wrap}
.ann-group strong{min-width:76px}
.none{color:var(--muted,#84938a)}
.ann-link{margin-right:10px}
.hero-thumb{width:220px;aspect-ratio:16/9;object-fit:cover;border-radius:12px;flex-shrink:0}
.hero-main{flex:1;min-width:0}
.fav-btn{display:inline-flex;align-items:center;justify-content:center;width:46px;height:46px;border:0;border-radius:50%;background:transparent;cursor:pointer;padding:0}
.fav-btn:hover{background:rgba(245,166,35,.14)}
.fav-btn svg{width:28px!important;height:28px!important}
</style>
