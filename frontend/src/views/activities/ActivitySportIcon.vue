<script setup lang="ts">
import {computed} from 'vue';
const props=defineProps<{sportType:string}>();
const path=computed(()=>({
 OUTDOOR_RUN:'M15 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4M5 10l5-2 4 4 5 1M10 8l-2 6 5 2-2 6M8 14l-4 7',
 INDOOR_RUN:'M15 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4M6 10l4-2 4 4 5 1M10 8l-2 6 5 2-2 4M8 14l-3 6M3 22h18',
 TRAIL_RUN:'M14 2a2 2 0 1 0 0 4 2 2 0 0 0 0-4M6 10l4-2 4 3 5 1M10 8l-2 6 5 2-1 4M8 14l-3 6M2 22l4-4 4 4m5 0 4-5 3 5',
 CYCLING:'M7 3h4m5 0h3l2 4M6 10a5 5 0 1 0 0 10 5 5 0 0 0 0-10M18 10a5 5 0 1 0 0 10 5 5 0 0 0 0-10M6 15l5-8 7 8H6m5-8-2-4',
 SWIMMING:'M17 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4M4 10l6-5 5 6M10 5l-4-3M2 15q3-3 6 0t6 0t8 0M2 20q3-3 6 0t6 0t8 0',
 WALKING:'M13 2a2 2 0 1 0 0 4 2 2 0 0 0 0-4M5 11l5-4 4 2 4 4M10 7l-1 7 5 3 1 5M9 14l-4 8',
 STRENGTH:'M7 6v12M4 8v8m13-10v12m3-10v8M7 12h10M2 10v4m20-4v4',
 OTHER:'M12 3v3m0 12v3M3 12h3m12 0h3M6 6l2 2m8 8 2 2M6 18l2-2m8-8 2-2M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8',
} as Record<string,string>)[props.sportType]??'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 7v5l3 2');
</script>
<template><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="path"/></svg></template>
