<script setup lang="ts">
import { computed, type CSSProperties } from 'vue';
import { Button, Tooltip } from 'ant-design-vue';
import { useAppearanceStore } from '../../stores/appearance';
import StudioIcon from '../../components/StudioIcon.vue';
import SourceBrand from '../../components/SourceBrand.vue';
import ActivityRoutePreview from './ActivityRoutePreview.vue';
import ActivitySportIcon from './ActivitySportIcon.vue';
import ActivityTrainingLabel from './ActivityTrainingLabel.vue';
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
function number(value: number | null | undefined) { return value == null ? '—' : value.toLocaleString('zh-CN', { maximumFractionDigits: 1 }); }
</script>

<template>
    <article class="run-record">
        <div class="run-map-column">
            <ActivityRoutePreview :activity-id="record.id" :provider="record.providerCode"
                :sport-type="record.sportType" :activity-name="record.activityName" :route-status="record.routeStatus" @detail="emit('detail')" />
        </div>
        <button type="button" class="run-info" :aria-label="'查看详情：' + record.activityName + '，' + date.full"
            @click="emit('detail')"><time class="run-date-line"
                :datetime="record.startTime"><strong>{{ date.day }}</strong><span>{{ date.weekday }}</span></time><span
                class="run-info-line">
                <ActivitySportIcon :sport-type="record.sportType" /><time
                    :datetime="record.startTime">{{ date.time }}</time><span
                    class="run-type">{{ sport(record.sportType) }}</span>
            </span></button>
        <div class="run-primary run-distance" :aria-label="'运动距离：' + distance(record.distanceM) + '公里'">
            <div class="run-distance-metric">
                <div class="run-value"><strong>{{ distance(record.distanceM) }}</strong><small>km</small></div>
                <span class="run-value-label"><StudioIcon name="route"/>运动距离</span>
            </div>
            <div class="run-distance-training"><ActivityTrainingLabel :record="record" /></div>
        </div>
        <div class="run-primary run-pace" :aria-label="'平均配速：' + pace(record.averagePaceSeconds)">
            <div class="run-value">
                <strong>{{ pace(record.averagePaceSeconds).replace('/km', '') }}</strong><small>/km</small></div><span
                class="run-value-label"><StudioIcon name="gauge"/>平均配速</span>
        </div>
        <div class="run-primary run-duration" :aria-label="'总运动时长：' + duration(record.durationS)">
            <div class="run-value"><strong>{{ duration(record.durationS) }}</strong></div><span class="run-value-label">
                <StudioIcon name="clock" />总运动时长
            </span>
        </div>
        <div class="run-secondary">
            <Tooltip :title="record.maxHeartRate == null ? '平均心率' : '平均心率 · 最高心率 ' + record.maxHeartRate + ' bpm'"
                :color="appearance.surface" :overlay-inner-style="tooltipStyle" :trigger="['hover', 'focus']"
                :mouse-enter-delay="0.15"><span class="run-secondary-item heart-metric" tabindex="0"
                    :aria-label="'平均心率：' + (record.averageHeartRate ?? '暂无数据')">
                    <StudioIcon name="heart" /><b>{{ number(record.averageHeartRate) }}</b><small>bpm</small>
                </span></Tooltip>
            <Tooltip title="累计爬升" :color="appearance.surface" :overlay-inner-style="tooltipStyle"
                :trigger="['hover', 'focus']" :mouse-enter-delay="0.15"><span class="run-secondary-item ascent-metric"
                    tabindex="0" :aria-label="'累计爬升：' + (record.totalAscent ?? '暂无数据')"><svg viewBox="0 0 24 24"
                        aria-hidden="true">
                        <path d="m3 20 7-14 4 7 3-5 4 12H3Zm4-8 3 2 2-2" />
                    </svg><b>{{ number(record.totalAscent) }}</b><small>m</small></span></Tooltip>
            <Tooltip title="卡路里 · 运动消耗热量" :color="appearance.surface" :overlay-inner-style="tooltipStyle"
                :trigger="['hover', 'focus']" :mouse-enter-delay="0.15"><span class="run-secondary-item calories-metric"
                    tabindex="0" :aria-label="'卡路里：' + (record.calories ?? '暂无数据')"><svg viewBox="0 0 24 24"
                        aria-hidden="true">
                        <path
                            d="M12 3c1 5 6 6 6 11a6 6 0 0 1-12 0c0-3 2-6 4-8 0 3 1 4 2 4 2-2 1-4 0-7Zm0 12c-3 3-2 6 0 6s3-3 0-6Z" />
                    </svg><b>{{ number(record.calories) }}</b><small>kcal</small></span></Tooltip>
            <Tooltip title="平均步频" :color="appearance.surface" :overlay-inner-style="tooltipStyle"
                :trigger="['hover', 'focus']" :mouse-enter-delay="0.15"><span class="run-secondary-item cadence-metric"
                    tabindex="0" :aria-label="'平均步频：' + (record.averageCadence ?? '暂无数据')">
                    <ActivitySportIcon sport-type="OUTDOOR_RUN" />
                    <b>{{ number(record.averageCadence) }}</b><small>spm</small>
                </span></Tooltip>
        </div>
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
.run-record {
    display: grid;
    grid-template-columns: 144px 136px minmax(236px, 1fr) minmax(100px, .65fr) minmax(108px, .65fr) minmax(178px, .9fr) 104px 96px minmax(16px, .35fr);
    align-items: center;
    gap: 12px;
    padding: var(--record-padding, 14px 16px);
    background: var(--surface);
    color: var(--text);
    border: 1px solid color-mix(in srgb, var(--blue) 10%, var(--border));
    border-radius: var(--radius, 12px);
    box-shadow: 0 3px 12px #14284a04;
    transition: border-color .18s, box-shadow .18s;
    min-width: 0
}

.run-record:hover,
.run-record:focus-within {
    border-color: color-mix(in srgb, var(--blue) 35%, var(--border));
    box-shadow: 0 5px 15px color-mix(in srgb, var(--blue) 6%, transparent)
}

.run-map-column {
    min-width: 0
}

.run-info {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    min-width: 0;
    width: 100%;
    border: 0;
    background: none;
    padding: 0 0 0 8px;
    text-align: left;
    cursor: pointer;
    color: var(--text)
}

.run-info:hover .run-date-line strong {
    color: var(--blue)
}

.run-date-line {
    display: flex;
    gap: 8px;
    align-items: baseline;
    white-space: nowrap
}

.run-date-line strong {
    font-size: 14px;
    font-weight: 600;
    letter-spacing: 0
}

.run-date-line>span {
    font-size: 11px;
    color: var(--muted)
}

.run-info-line {
    display: flex;
    align-items: center;
    gap: 6px;
    color: var(--muted);
    font-size: 11px;
    white-space: nowrap
}

.run-info-line svg {
    width: 16px;
    height: 16px;
    color: var(--blue)
}

.run-info-line time {
    font-variant-numeric: tabular-nums
}

.run-type {
    color: var(--blue-text);
    font-size: 10px;
    background: var(--blue-soft);
    padding: 2px 6px;
    border-radius: 5px
}

.run-primary {
    display: flex;
    flex-direction: column;
    gap: 7px;
    min-width: 0;
    padding-left: 12px;
    border-left: 1px solid var(--border)
}

.run-distance {
    display: grid;
    grid-template-columns: 104px minmax(0, 1fr);
    align-items: center;
    column-gap: 20px;
    row-gap: 10px
}

.run-distance-metric {
    display: flex;
    flex-direction: column;
    gap: 7px;
    min-width: 0
}

.run-distance-training {
    display: flex;
    align-items: center;
    justify-content: flex-start;
    min-width: 0
}

.run-distance-training :deep(.training-label) {
    width: 100%;
    justify-content: flex-start
}

.run-distance-training :deep(.training-badge) {
    justify-content: flex-start;
    text-align: left
}

.run-value {
    display: flex;
    align-items: baseline;
    gap: 5px;
    white-space: nowrap;
    font-variant-numeric: tabular-nums
}

.run-value strong {
    font-size: var(--record-distance-size, 28px);
    font-weight: 700;
    line-height: 1.35;
    letter-spacing: -.6px
}

.run-value small {
    font-size: 11px;
    color: var(--muted);
    font-weight: 400
}

.run-pace .run-value strong {
    font-size: 24px;
    color: var(--blue);
    letter-spacing: -.3px
}

.run-duration .run-value strong {
    font-size: 21px;
    letter-spacing: 0;
    font-weight: 600
}

.run-value-label {
    display: flex;
    align-items: center;
    gap: 5px;
    font-size: 10px;
    color: var(--muted)
}

.run-value-label svg {
    width: 13px;
    height: 13px
}
.run-distance .run-value-label svg{color:var(--blue)}
.run-pace .run-value-label svg{color:var(--green)}
.run-duration .run-value-label svg{color:#d39a3f}

.run-secondary {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 12px 12px;
    border-left: 1px solid var(--border);
    padding-left: 12px;
    min-width: 0
}

.run-secondary-item {
    display: flex;
    gap: 5px;
    align-items: center;
    font-size: 12px;
    white-space: nowrap;
    font-variant-numeric: tabular-nums;
    cursor: help;
    min-width: 0
}

.run-secondary-item b {
    font-weight: 550
}

.run-secondary-item small {
    font-size: 10px;
    color: var(--muted)
}

.run-secondary-item svg {
    width: 15px;
    height: 15px;
    flex-shrink: 0;
    color: var(--muted)
}

.heart-metric svg {
    color: #e16a7c
}

.ascent-metric svg {
    color: #d79b59
}

.calories-metric svg {
    color: #e89642
}

.cadence-metric svg {
    color: var(--blue)
}

.run-source-column {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    justify-content: center;
    gap: 9px;
    border-left: 1px solid var(--border);
    padding-left: 12px;
    min-width: 0
}

.run-source-column :deep(.source-brand) {
    gap: 6px;
    font-size: 11px
}

.run-source-column :deep(.source-brand-mark) {
    width: 32px;
    height: 22px;
    padding: 3px
}

.run-source-column :deep(.source-brand-mark.manual),
.run-source-column :deep(.source-brand-mark.fit_file),
.run-source-column :deep(.source-brand-mark.local_import) {
    width: 22px
}

.run-actions {
    display: flex;
    grid-column: 8/-1;
    justify-content: center;
    align-items: center
}

.run-detail {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    padding: 4px 8px;
    font-size: 12px;
    height: 32px;
    border-radius: 8px
}

.run-detail svg {
    width: 14px;
    height: 14px
}

@container (max-width:1250px) {
    .run-record {
        grid-template-columns: 128px 132px minmax(224px, .95fr) minmax(90px, .65fr) minmax(98px, .75fr) minmax(166px, .95fr) 96px 92px minmax(12px, .2fr);
        gap: 10px;
        padding: var(--record-padding, 12px)
    }

    .run-primary,
    .run-secondary,
    .run-source-column {
        padding-left: 10px
    }

    .run-distance {
        grid-template-columns: 96px minmax(0, 1fr)
    }

    .run-value strong {
        font-size: 26px
    }

    .run-pace .run-value strong {
        font-size: 22px
    }

    .run-duration .run-value strong {
        font-size: 19px
    }

    .run-secondary {
        gap: 11px 9px
    }
}

@container (max-width:1160px) {
    .run-record {
        grid-template-columns: 124px 132px minmax(224px, 1fr) minmax(90px, .7fr) minmax(100px, .8fr) 96px 92px minmax(10px, .25fr);
        gap: 12px 10px
    }

    .run-map-column {
        grid-column: 1;
        grid-row: 1/3
    }

    .run-info {
        grid-column: 2;
        grid-row: 1;
        gap: 8px
    }

    .run-distance {
        grid-column: 3;
        grid-row: 1
    }

    .run-pace {
        grid-column: 4;
        grid-row: 1
    }

    .run-duration {
        grid-column: 5;
        grid-row: 1
    }

    .run-secondary {
        grid-column: 2/6;
        grid-row: 2;
        border-left: 0;
        border-top: 1px solid var(--border);
        padding: 10px 0 0;
        display: flex;
        flex-wrap: wrap;
        gap: 9px 16px
    }

    .run-source-column {
        grid-column: 6;
        grid-row: 1/3
    }

    .run-actions {
        grid-column: 7;
        grid-row: 1/3
    }

    .run-value strong {
        font-size: 25px
    }

    .run-pace .run-value strong {
        font-size: 21px
    }

    .run-duration .run-value strong {
        font-size: 18px
    }
}

@container (max-width:980px) {
    .run-record {
        grid-template-columns: 112px 132px minmax(224px, 1fr) minmax(82px, .8fr) minmax(90px, .9fr);
        gap: 12px 10px
    }

    .run-map-column {
        grid-row: 1/4
    }

    .run-source-column {
        grid-column: 2/5;
        grid-row: 3;
        flex-direction: row;
        justify-content: flex-start;
        align-items: center;
        border: 0;
        padding: 0;
        gap: 12px
    }

    .run-actions {
        grid-column: 5;
        grid-row: 3
    }

    .run-secondary {
        grid-column: 2/6;
        grid-row: 2
    }
}

@container (max-width:720px) {
    .run-record {
        grid-template-columns: 104px minmax(0, 1fr) minmax(0, 1fr);
        padding: var(--record-padding, 13px);
        gap: 14px 12px
    }

    .run-map-column {
        grid-column: 1;
        grid-row: 1/3;
        align-self: start
    }

    .run-info {
        grid-column: 2/4;
        grid-row: 1;
        gap: 8px
    }

    .run-distance {
        grid-column: 2;
        grid-row: 2;
        border: 0;
        padding: 0
    }

    .run-pace {
        grid-column: 3;
        grid-row: 2;
        border: 0;
        padding: 0
    }

    .run-duration {
        grid-column: 1/4;
        grid-row: 3;
        flex-direction: row;
        justify-content: space-between;
        align-items: center;
        border: 0;
        padding: 0
    }

    .run-duration .run-value-label {
        order: -1
    }

    .run-duration .run-value strong {
        font-size: 20px
    }

    .run-secondary {
        grid-column: 1/4;
        grid-row: 4;
        display: grid;
        grid-template-columns: repeat(2, minmax(0, 1fr));
        padding-top: 12px;
        gap: 12px
    }

    .run-source-column {
        grid-column: 1/3;
        grid-row: 5;
        flex-direction: column;
        gap: 6px;
        align-items: flex-start
    }

    .run-actions {
        grid-column: 3;
        grid-row: 5
    }

    .run-info-line {
        flex-wrap: wrap;
        white-space: normal
    }

    .run-info-line .run-type {
        white-space: nowrap
    }
}

@container (max-width:380px) {
    .run-record {
        grid-template-columns: 92px minmax(0, 1fr) minmax(0, 1fr);
        gap: 12px 10px;
        padding: var(--record-padding, 12px)
    }

    .run-distance .run-value strong {
        font-size: 22px
    }

    .run-pace .run-value strong {
        font-size: 18px
    }

    .run-value {
        gap: 3px
    }

    .run-value small {
        font-size: 9px
    }

    .run-date-line {
        gap: 6px
    }

    .run-date-line strong {
        font-size: 14px
    }

    .run-info-line {
        gap: 5px
    }
}

@container (max-width:520px) {
    .run-distance {
        grid-template-columns: minmax(0, 1fr);
        gap: 8px
    }

    .run-distance-metric {
        align-items: flex-start
    }
}

@media(prefers-reduced-motion:reduce) {
    .run-record {
        transition: none
    }
}
.run-date-line strong{font-size:15px}.run-date-line>span,.run-info-line,.run-type{font-size:12px}.run-value small{font-size:12px}.run-value-label{font-size:12px}.run-secondary-item{font-size:13px}.run-secondary-item b{font-weight:600}.run-secondary-item small{font-size:11px}.run-source-column :deep(.source-brand){font-size:12px}.run-detail{font-size:13px}
@container (max-width:1160px){.run-actions{grid-column:7/-1}}
@container (max-width:980px){.run-actions{grid-column:5}}
@container (max-width:720px){.run-actions{grid-column:3}.run-date-line strong{font-size:15px}}
</style>
