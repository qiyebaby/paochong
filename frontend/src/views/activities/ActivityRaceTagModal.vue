<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { Button, Modal, Select, message } from 'ant-design-vue';
import { activityApi, type RaceOption } from '../../api/activities';
import { errorMessage } from '../../api/client';
import type { Activity } from '../../types/activity';
import { raceDisplayName } from './race-label';

const props = defineProps<{ open: boolean; activity?: Activity }>();
const emit = defineEmits<{ (event: 'update:open', value: boolean): void; (event: 'saved'): void }>();

const options = ref<RaceOption[]>([]);
const searching = ref(false);
const raceId = ref<number>();
const saving = ref(false);
let searchTimer: ReturnType<typeof setTimeout> | undefined;
let searchSeq = 0;

const selectedRace = computed(() => options.value.find(item => item.id === raceId.value));
const derivedCategory = computed(() => selectedRace.value?.derivedCategory ?? undefined);
const raceSelectOptions = computed(() => options.value.map(item => ({
    value: item.id,
    label: (item.raceDate ?? '日期待定') + ' · ' + raceDisplayName(item.name, item.shortName)
        + (item.city ? '（' + item.city + '）' : ''),
})));

async function search(keyword: string) {
    const seq = ++searchSeq;
    searching.value = true;
    try {
        const rows = await activityApi.raceOptions(keyword, props.activity?.id);
        if (seq === searchSeq) options.value = rows;
    } catch (cause) {
        if (seq === searchSeq) message.error(errorMessage(cause));
    } finally {
        if (seq === searchSeq) searching.value = false;
    }
}

function onSearch(keyword: string) {
    if (searchTimer) clearTimeout(searchTimer);
    searchTimer = setTimeout(() => void search(keyword), 300);
}

watch(() => props.open, open => {
    if (!open) return;
    raceId.value = props.activity?.raceEventId ?? undefined;
    void search('');
});

async function save() {
    if (!props.activity || raceId.value == null) return;
    saving.value = true;
    try {
        await activityApi.raceTag(props.activity.id, raceId.value);
        message.success('已标注赛事');
        emit('update:open', false);
        emit('saved');
    } catch (cause) {
        message.error(errorMessage(cause));
    } finally {
        saving.value = false;
    }
}

async function dismiss() {
    if (!props.activity) return;
    saving.value = true;
    try {
        await activityApi.raceDismiss(props.activity.id);
        message.success('已取消赛事标注，之后不再自动标注这条记录');
        emit('update:open', false);
        emit('saved');
    } catch (cause) {
        message.error(errorMessage(cause));
    } finally {
        saving.value = false;
    }
}
</script>
<template>
    <Modal :open="open" title="赛事标注" :footer="null" @cancel="emit('update:open', false)">
        <p class="race-tag-hint">
            只能标注活动当天、轨迹所在城市的赛事；组别按记录距离自动计算，不能自选。
        </p>
        <label class="race-tag-field"><span>赛事</span>
            <Select v-model:value="raceId" show-search :filter-option="false" :loading="searching"
                placeholder="选择同城同日赛事" :options="raceSelectOptions" @search="onSearch" />
        </label>
        <p v-if="derivedCategory" class="race-tag-hint">按距离自动计算组别：<strong>{{ derivedCategory }}</strong></p>
        <p v-else-if="!options.length && !searching" class="race-tag-hint">没有符合条件的赛事（需活动当天、同城且距离达到组别标准）。</p>
        <div class="race-tag-actions">
            <Button v-if="activity?.raceEventId != null" danger :loading="saving" @click="dismiss">取消标注</Button>
            <span class="race-tag-spacer" />
            <Button @click="emit('update:open', false)">关闭</Button>
            <Button type="primary" :loading="saving" :disabled="raceId == null || !derivedCategory" @click="save">保存标注</Button>
        </div>
    </Modal>
</template>
<style scoped>
.race-tag-hint{font-size:13px;color:var(--muted);line-height:1.7;margin:0 0 14px}
.race-tag-field{display:flex;flex-direction:column;gap:6px;margin-bottom:12px;font-size:13px}
.race-tag-field :deep(.ant-select){width:100%}
.race-tag-actions{display:flex;align-items:center;gap:8px;margin-top:16px}
.race-tag-spacer{flex:1}
</style>
