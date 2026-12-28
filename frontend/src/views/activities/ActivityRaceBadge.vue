<script setup lang="ts">
import { computed } from 'vue';
import { useRouter } from 'vue-router';
import type { Activity } from '../../types/activity';
import { raceBadgeLabel } from './race-label';

const props = defineProps<{ activity: Activity }>();
const router = useRouter();
const label = computed(() => raceBadgeLabel(props.activity));
function open(event: Event) {
    event.stopPropagation();
    if (props.activity.raceEventId != null) void router.push('/races/' + props.activity.raceEventId);
}
</script>
<template>
    <span v-if="label" class="race-badge" role="link" tabindex="0"
        :title="(activity.raceName ?? label) + '，点击查看赛事详情'"
        @click="open" @keydown.enter="open">{{ label }}</span>
</template>
<style scoped>
.race-badge{display:inline-flex;align-items:center;max-width:100%;padding:1px 7px;border:1px solid #d9a441;border-radius:999px;background:#fdf6e3;color:#8a5a12;font-size:11px;font-weight:600;line-height:17px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;cursor:pointer}
.race-badge:hover{background:#fbeecb}
:global(html[data-theme='dark'] .race-badge){border-color:#8a6a24;background:#2b2110;color:#e8c476}
:global(html[data-theme='dark'] .race-badge:hover){background:#3a2d14}
</style>
