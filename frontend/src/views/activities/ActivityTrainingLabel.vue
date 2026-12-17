<script setup lang="ts">
import {computed} from 'vue';
import {useThemeStore} from '../../stores/theme';
import {trainingTone,trainingColor} from './training-tone';
import type {Activity} from '../../types/activity';
import {recordTraining,type TrainingTag} from './training';
const props=defineProps<{record:Activity}>();
const label=computed<TrainingTag|undefined>(()=>props.record.trainingLabel?{kind:props.record.trainingKind??'type',label:props.record.trainingLabel,english:props.record.trainingLabelEn??undefined}:props.record.providerCode==='COROS'?undefined:recordTraining(props.record));
const theme=useThemeStore();const tone=computed(()=>trainingTone(label.value));const color=computed(()=>trainingColor(tone.value,theme.theme==='dark'));
</script>
<template><span class="training-label" :class="[{'unmarked':!label},'tone-'+tone]" :style="{'--training-color':color}" :aria-label="(label?.kind==='focus'?'训练目标':'训练类型')+'：'+(label?.label??'未标注')"><span class="training-badge"><span>{{label?.label??'未标注'}}</span><small v-if="label?.english">{{label.english}}</small></span></span></template>
<style scoped>
.training-label{display:inline-flex;align-items:center;min-width:0;max-width:100%;font-size:12px;line-height:19px}.training-badge{display:flex;align-items:baseline;flex-wrap:wrap;gap:2px 5px;color:var(--training-color);background:color-mix(in srgb,var(--training-color) 9%,var(--surface));border:1px solid color-mix(in srgb,var(--training-color) 18%,var(--border));border-radius:5px;padding:3px 6px;overflow-wrap:anywhere;line-height:18px;max-width:100%;font-weight:500}.training-badge small{font-size:11px;color:inherit;line-height:16px;font-weight:400}.training-label.unmarked .training-badge{background:var(--soft);color:var(--muted);border-color:var(--border)}
</style>
