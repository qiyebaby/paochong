<script setup lang="ts">
import {computed} from 'vue';import coros from '../assets/brands/coros.svg';import garmin from '../assets/brands/garmin.svg';import StudioIcon from './StudioIcon.vue';
const props=defineProps<{provider:string;label?:string;compact?:boolean}>();const name=computed(()=>({COROS:'高驰',GARMIN:'佳明',XIAOMI:'小米',HUAWEI:'华为',MANUAL:'手工录入',FIT_FILE:'FIT 文件',LOCAL_IMPORT:'文件导入'} as Record<string,string>)[props.provider]??props.label??props.provider);
</script>
<template><span class="source-brand" :class="{compact}"><span class="source-brand-mark" :class="provider.toLowerCase()"><img v-if="provider==='COROS'||provider==='GARMIN'" :src="provider==='COROS'?coros:garmin" :alt="provider==='COROS'?'COROS':'Garmin'"/><StudioIcon v-else :name="provider==='MANUAL'?'pen':'file'"/></span><span v-if="!compact">{{name}}</span></span></template>
