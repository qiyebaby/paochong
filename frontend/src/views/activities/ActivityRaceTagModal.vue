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
const category = ref<string>();
const saving = ref(false);
let searchTimer: ReturnType<typeof setTimeout> | undefined;
let searchSeq = 0;

const selectedRace = computed(() => options.value.find(item => item.id === raceId.value));
const categoryOptions = computed(() =>
    (selectedRace.value?.categories ?? []).map(item => ({ value: item.label, label: item.label })));
const raceSelectOptions = computed(() => options.value.map(item => ({
    value: item.id,
    label: (item.raceDate ?? '日期待定') + ' · ' + raceDisplayName(item.name, item.shortName)
        + (item.city ? '（' + item.city + '）' : ''),
})));

function activityDate(): string | undefined {
    if (!props.activity?.startTime) return undefined;
    return new Date(props.activity.startTime).toLocaleDateString('en-CA', { timeZone: 'Asia/Shanghai' });
}

async function search(keyword: string) {
    const seq = ++searchSeq;
    searching.value = true;
    try {
        const rows = await activityApi.raceOptions(keyword, activityDate());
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
    category.value = props.activity?.raceCategory ?? undefined;
    void search('').then(() => {
        // 当前已标注的赛事不在首批结果里时，补一条选项保证回显
        if (raceId.value != null && !options.value.some(item => item.id === raceId.value)
            && props.activity?.raceName) {
            options.value = [{
                id: raceId.value, name: props.activity.raceName,
                shortName: props.activity.raceShortName, raceDate: activityDate(),
                categories: category.value ? [{ label: category.value, distanceM: 0 }] : [],
            }, ...options.value];
        }
    });
});

watch(raceId, () => {
    const categories = selectedRace.value?.categories ?? [];
    if (!categories.length) return; // 选项还没加载完，别把已标注的组别清掉
    if (!categories.some(item => item.label === category.value))
        category.value = categories.length === 1 ? categories[0]!.label : undefined;
});

async function save() {
    if (!props.activity || raceId.value == null || !category.value) return;
    saving.value = true;
    try {
        await activityApi.raceTag(props.activity.id, raceId.value, category.value);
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
            同步时系统会按日期、距离和轨迹起点自动识别赛事；识别错了或没识别到，可以在这里手动标注。
        </p>
        <label class="race-tag-field"><span>赛事</span>
            <Select v-model:value="raceId" show-search :filter-option="false" :loading="searching"
                placeholder="搜索赛事名称或城市" :options="raceSelectOptions" @search="onSearch" />
        </label>
        <label class="race-tag-field"><span>组别</span>
            <Select v-model:value="category" placeholder="选择组别" :options="categoryOptions"
                :disabled="raceId == null" />
        </label>
        <div class="race-tag-actions">
            <Button v-if="activity?.raceEventId != null" danger :loading="saving" @click="dismiss">取消标注</Button>
            <span class="race-tag-spacer" />
            <Button @click="emit('update:open', false)">关闭</Button>
            <Button type="primary" :loading="saving" :disabled="raceId == null || !category" @click="save">保存标注</Button>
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
