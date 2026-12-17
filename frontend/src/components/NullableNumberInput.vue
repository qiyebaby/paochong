<script setup lang="ts">
import {InputNumber} from 'ant-design-vue';
defineProps<{modelValue:number|null;min?:number;max?:number;precision?:number;step?:number;placeholder?:string}>();
const emit=defineEmits<{(event:'update:modelValue',value:number|null):void;(event:'change',value:number|null):void}>();
function update(value:string|number|null|undefined){const normalized=typeof value==='number'&&Number.isFinite(value)?value:null;emit('update:modelValue',normalized);emit('change',normalized);}
</script>
<template><InputNumber :value="modelValue??undefined" :min="min" :max="max" :precision="precision" :step="step" :placeholder="placeholder" @update:value="update"/></template>
