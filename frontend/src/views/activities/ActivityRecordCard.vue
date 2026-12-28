<script setup lang="ts">
import { computed, type CSSProperties } from 'vue';
import { Button, Tooltip } from 'ant-design-vue';
import { useAppearanceStore } from '../../stores/appearance';
import StudioIcon from '../../components/StudioIcon.vue';
import SourceBrand from '../../components/SourceBrand.vue';
import ActivityRoutePreview from './ActivityRoutePreview.vue';
import ActivitySportIcon from './ActivitySportIcon.vue';
import ActivityTrainingLabel from './ActivityTrainingLabel.vue';
import ActivityRaceBadge from './ActivityRaceBadge.vue';
import type { Activity } from '../../types/activity';
import { distance, duration, pace, sport } from './format';

const props = defineProps<{ record: Activity }>(); const emit = defineEmits<{ (event: 'detail'): void }>(); const appearance = useAppearanceStore();
const tooltipStyle = computed<CSSProperties>(() => ({ color: appearance.text, backgroundColor: appearance.surface, border: '1px solid ' + appearance.border, borderRadius: '8px', padding: '7px 10px', fontSize: '13px', lineHeight: '1.6', minHeight: 'auto', boxShadow: '0 5px 18px #00000018' }));
const date = computed(() => {
    const value = new Date(props.record.startTime); return {
        day: value.toLocaleDateString('zh-CN', { timeZone: 'Asia/Shanghai', month: 'long', day: 'numeric' }), weekday: value.toLocaleDateString('zh-CN', { timeZone: 'Asia/Shanghai', weekday: 'short' }),
        time: value.toLocaleTimeString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false, hour: '2-digit', minute: '2-digit' }), full: value.toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false }),
    };
});
function number(value: number | null | undefined) { return value == null || !Number.isFinite(value) ? '—' : String(Math.round(value)); }
</script>

<template>
    <article class="run-record">
        <div class="run-map-column">
            <ActivityRoutePreview :activity-id="record.id" :provider="record.providerCode"
                :sport-type="record.sportType" :activity-name="record.activityName" :route-status="record.routeStatus" @detail="emit('detail')" />
        </div>
        <button type="button" class="run-info" :aria-label="'查看详情：' + record.activityName + '，' + date.full"
            @click="emit('detail')"><time class="run-date-line"
                :datetime="record.startTime"><StudioIcon name="calendar"/><strong>{{ date.day }}</strong><span>{{ date.weekday }}</span></time><span
                class="run-info-line">
                <StudioIcon name="clock" /><time
                    :datetime="record.startTime">{{ date.time }}</time><ActivitySportIcon :sport-type="record.sportType" /><span
                    class="run-type">{{ sport(record.sportType) }}</span>
            </span><ActivityRaceBadge v-if="record.raceEventId != null" :activity="record" /></button>
        <button type="button" class="run-primary run-distance" :aria-label="'查看详情：运动距离 ' + distance(record.distanceM) + '公里'" @click="emit('detail')">
            <div class="cell-content run-distance-content"><div class="run-distance-metric">
                <div class="run-value"><strong>{{ distance(record.distanceM) }}</strong><small>km</small></div>
                <span class="run-value-label"><StudioIcon name="route"/>运动距离</span>
            </div>
            <div class="run-distance-training"><ActivityTrainingLabel :record="record" /></div></div>
        </button>
        <div class="run-primary run-pace" :aria-label="'平均配速：' + pace(record.averagePaceSeconds)"><div class="cell-content run-pace-content">
            <div class="run-value">
                <strong>{{ pace(record.averagePaceSeconds).replace('/km', '') }}</strong><small>/km</small></div><span
                class="run-value-label"><StudioIcon name="gauge"/>平均配速</span>
        </div></div>
        <div class="run-primary run-duration" :aria-label="'总运动时长：' + duration(record.durationS)"><div class="cell-content run-duration-content">
            <div class="run-value"><strong>{{ duration(record.durationS) }}</strong></div><span class="run-value-label">
                <StudioIcon name="clock" />总运动时长
            </span>
        </div></div>
        <div class="run-secondary"><div class="cell-content run-secondary-content">
            <Tooltip :title="record.maxHeartRate == null ? '平均心率' : '平均心率 · 最高心率 ' + number(record.maxHeartRate) + ' bpm'"
                :color="appearance.surface" :overlay-inner-style="tooltipStyle" :trigger="['hover', 'focus']"
                :mouse-enter-delay="0.15"><span class="run-secondary-item heart-metric" tabindex="0"
                    :aria-label="'平均心率：' + (record.averageHeartRate == null ? '暂无数据' : number(record.averageHeartRate))">
                    <StudioIcon name="heart" /><b>{{ number(record.averageHeartRate) }}</b><small>bpm</small>
                </span></Tooltip>
            <Tooltip title="累计爬升" :color="appearance.surface" :overlay-inner-style="tooltipStyle"
                :trigger="['hover', 'focus']" :mouse-enter-delay="0.15"><span class="run-secondary-item ascent-metric"
                    tabindex="0" :aria-label="'累计爬升：' + (record.totalAscent == null ? '暂无数据' : number(record.totalAscent))"><svg viewBox="0 0 24 24"
                        aria-hidden="true">
                        <path d="m3 20 7-14 4 7 3-5 4 12H3Zm4-8 3 2 2-2" />
                    </svg><b>{{ number(record.totalAscent) }}</b><small>m</small></span></Tooltip>
            <Tooltip title="卡路里 · 运动消耗热量" :color="appearance.surface" :overlay-inner-style="tooltipStyle"
                :trigger="['hover', 'focus']" :mouse-enter-delay="0.15"><span class="run-secondary-item calories-metric"
                    tabindex="0" :aria-label="'卡路里：' + (record.calories == null ? '暂无数据' : number(record.calories))"><svg viewBox="0 0 24 24"
                        aria-hidden="true">
                        <path
                            d="M12 3c1 5 6 6 6 11a6 6 0 0 1-12 0c0-3 2-6 4-8 0 3 1 4 2 4 2-2 1-4 0-7Zm0 12c-3 3-2 6 0 6s3-3 0-6Z" />
                    </svg><b>{{ number(record.calories) }}</b><small>kcal</small></span></Tooltip>
            <Tooltip title="平均步频" :color="appearance.surface" :overlay-inner-style="tooltipStyle"
                :trigger="['hover', 'focus']" :mouse-enter-delay="0.15"><span class="run-secondary-item cadence-metric"
                    tabindex="0" :aria-label="'平均步频：' + (record.averageCadence == null ? '暂无数据' : number(record.averageCadence))">
                    <ActivitySportIcon sport-type="OUTDOOR_RUN" />
                    <b>{{ number(record.averageCadence) }}</b><small>spm</small>
                </span></Tooltip>
        </div></div>
        <div class="run-source-column">
            <SourceBrand :provider="record.providerCode" :label="record.sourceLabel" />
        </div>
        <div class="run-actions"><Button class="run-detail" @click="emit('detail')"
                :aria-label="'查看详情：' + record.activityName">查看详情
                <StudioIcon name="arrow" />
            </Button></div>
    </article>
</template>

<style scoped>
.run-record{display:grid;grid-template-columns:112px minmax(108px,1fr) minmax(200px,1.6fr) minmax(92px,1.1fr) minmax(106px,1.2fr) minmax(164px,1.5fr) minmax(94px,.95fr) 94px;align-items:center;gap:var(--record-row-gap,6px) 10px;padding:var(--record-padding,9px 12px);background:var(--surface);color:var(--text);border:1px solid var(--border);border-radius:var(--radius,12px);box-shadow:0 2px 8px #14284a04;transition:border-color .18s,box-shadow .18s;min-width:0;line-height:1.4}
.run-record:hover,.run-record:focus-within{border-color:color-mix(in srgb,var(--accent) 40%,var(--border));box-shadow:0 3px 12px #14284a08}
.run-map-column{min-width:0}
.run-info{display:flex;flex-direction:column;align-items:flex-start;gap:4px;min-width:0;width:100%;border:0;background:none;padding:0 0 0 4px;text-align:left;cursor:pointer;color:var(--text)}
.run-info:hover .run-date-line strong{color:var(--blue)}
.run-date-line{display:flex;gap:6px;align-items:center;justify-content:flex-start;white-space:nowrap}.run-date-line svg{width:16px;height:16px;color:var(--muted);flex-shrink:0}.run-date-line strong{font-size:var(--record-date-size,17px);font-weight:600;letter-spacing:0}.run-date-line>span{font-size:12px;color:var(--muted)}
.run-info-line{display:flex;align-items:center;justify-content:flex-start;gap:5px;color:var(--muted);font-size:13px;white-space:nowrap}.run-info-line svg{width:15px;height:15px;color:var(--muted)}.run-info-line time{font-variant-numeric:tabular-nums}
.run-type{color:var(--muted);font-size:12px;background:var(--soft);padding:1px 4px;border-radius:4px;line-height:16px}
.run-primary{min-width:0;padding-inline:8px;border-left:1px solid var(--border)}
.cell-content{width:fit-content;max-width:100%;margin:0 auto;text-align:left}
.run-pace-content,.run-duration-content{display:flex;flex-direction:column;align-items:flex-start;gap:3px}
.run-pace-content{min-width:88px}.run-duration-content{min-width:100px}
.run-distance{display:block;width:100%;padding-block:0;background:none;border-top:0;border-right:0;border-bottom:0;font:inherit;color:inherit;text-align:left;cursor:pointer}.run-distance:hover .run-value strong{color:var(--blue)}.run-distance:focus-visible{outline:2px solid var(--blue);outline-offset:2px;border-radius:6px}
.run-distance-content{display:grid;grid-template-columns:88px minmax(0,1fr);align-items:center;column-gap:14px;width:264px}
.run-distance-metric{display:flex;flex-direction:column;align-items:flex-start;gap:3px;min-width:0}.run-distance-training{display:flex;align-items:center;justify-content:flex-start;min-width:0}
.run-distance-training :deep(.training-label){justify-content:flex-start}.run-distance-training :deep(.training-badge){justify-content:flex-start;text-align:left}
.run-value{display:flex;align-items:baseline;gap:4px;white-space:nowrap;font-variant-numeric:tabular-nums}.run-value strong{font-size:var(--record-distance-size,26px);font-weight:700;line-height:1.1;letter-spacing:-.4px}.run-value small{font-size:12px;color:var(--muted);font-weight:400}
.run-pace .run-value strong{font-size:var(--record-pace-size,25px);color:var(--pace);letter-spacing:-.2px}.run-duration .run-value strong{font-size:var(--record-duration-size,22px);letter-spacing:0;font-weight:600}
.run-value-label{display:flex;align-items:center;gap:4px;font-size:var(--record-label-size,13px);line-height:17px;color:var(--muted);font-weight:500;white-space:nowrap}.run-value-label svg{width:13px;height:13px}
.run-distance .run-value-label svg{color:var(--muted)}.run-pace .run-value-label svg{color:var(--pace)}.run-duration .run-value-label svg{color:var(--muted)}
.run-secondary{border-left:1px solid var(--border);padding-inline:8px;min-width:0}
.run-secondary-content{display:grid;align-content:center;grid-template-columns:92px auto;justify-content:start;justify-items:start;gap:7px 20px;min-width:186px}
.run-secondary-item{display:flex;gap:5px;align-items:center;justify-content:flex-start;text-align:left;font-size:var(--record-secondary-size,15px);line-height:18px;white-space:nowrap;font-variant-numeric:tabular-nums;cursor:help;min-width:0}
.run-secondary-item b{font-weight:600}.run-secondary-item small{font-size:11px;color:var(--muted)}.run-secondary-item svg{width:16px;height:16px;flex-shrink:0;color:var(--muted)}
.heart-metric svg{color:#cd586c}.ascent-metric svg{color:var(--muted)}.calories-metric svg{color:#bb752b}.cadence-metric svg{color:var(--muted)}
.run-source-column{display:flex;align-items:center;justify-content:center;flex-direction:column;gap:6px;border-left:1px solid var(--border);padding-inline:8px;min-width:0}
.run-source-column :deep(.source-brand){gap:8px;font-size:15px;font-weight:550}.run-source-column :deep(.source-brand-mark){width:46px;height:32px;padding:4px}.run-source-column :deep(.source-brand-mark.garmin){padding:2px}.run-source-column :deep(.source-brand-mark.huawei){padding:1px}.run-source-column :deep(.source-brand-mark.manual),.run-source-column :deep(.source-brand-mark.fit_file),.run-source-column :deep(.source-brand-mark.local_import){width:34px;height:32px}
.run-actions{display:flex;justify-content:flex-end;align-items:center;min-width:0;padding-right:12px}.run-detail{display:inline-flex;align-items:center;justify-content:center;gap:4px;padding:5px 9px;font-size:var(--record-detail-size,14px);height:var(--record-detail-height,34px);border-radius:6px}.run-detail svg{width:13px;height:13px}
@container (max-width:1180px){
 .run-record{grid-template-columns:96px 122px minmax(180px,1fr) minmax(84px,.7fr) minmax(100px,.8fr) 86px}
 .run-map-column{grid-column:1;grid-row:1/3}.run-info{grid-column:2;grid-row:1;gap:4px}
 .run-distance{grid-column:3;grid-row:1}.run-distance-content{grid-template-columns:78px minmax(0,1fr);column-gap:8px;min-width:0;width:100%}
 .run-pace{grid-column:4;grid-row:1}.run-duration{grid-column:5;grid-row:1}
 .run-source-column{grid-column:2;grid-row:2;flex-direction:row;justify-content:flex-start;align-items:center;border:0;padding:0 0 0 4px}
 .run-secondary{grid-column:3/6;grid-row:2;padding-left:8px}.run-secondary-content{grid-template-columns:84px 76px 92px auto;gap:6px 18px;min-width:0}
 .run-actions{grid-column:6;grid-row:1/3}
 .run-pace .run-value strong{font-size:calc(var(--record-pace-size,25px) - 1px)}.run-duration .run-value strong{font-size:calc(var(--record-duration-size,22px) - 1px)}
}
@container (max-width:740px){
 .run-record{grid-template-columns:92px minmax(0,1fr) minmax(0,1fr);gap:10px 12px;padding:var(--record-padding,12px)}
 .run-map-column{grid-column:1;grid-row:1/3}.run-info{grid-column:2/-1;grid-row:1;padding-left:0}
 .run-source-column{grid-column:2/-1;grid-row:2;padding:0}
 .run-distance{grid-column:1;grid-row:3;border:0;padding:0}.run-distance-content{grid-template-columns:minmax(0,1fr);gap:5px;min-width:0;margin:0}
 .run-pace{grid-column:2;grid-row:3}.run-duration{grid-column:3;grid-row:3}
 .run-secondary{grid-column:1/-1;grid-row:4;border:0;border-top:1px solid var(--border);padding:8px 0 0}.run-secondary-content{grid-template-columns:84px 76px 92px auto;gap:8px 18px;min-width:0;margin:0}
 .run-actions{grid-column:1/-1;grid-row:5}.run-value strong{font-size:24px}
}
@container (max-width:420px){
 .run-record{grid-template-columns:80px minmax(0,1fr) minmax(0,1fr);gap:10px 8px}
 .run-secondary-content{grid-template-columns:92px auto}.run-pace .run-value strong{font-size:calc(var(--record-pace-size,25px) - 3px)}.run-duration .run-value strong{font-size:calc(var(--record-duration-size,22px) - 3px)}
 .run-primary{padding-left:6px}.run-distance{padding-left:0}.run-value{gap:2px}.run-value small{font-size:11px}
}
@media(prefers-reduced-motion:reduce){.run-record{transition:none}}
</style>
