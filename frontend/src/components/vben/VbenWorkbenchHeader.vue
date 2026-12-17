<!-- Adapted from Vben 5.5.7 WorkbenchHeader, MIT. See docs/THIRD_PARTY_NOTICES.md. -->
<script setup lang="ts">import StudioIcon from '../StudioIcon.vue';defineProps<{title:string;description:string}>();</script>
<template><section class="panel vben-workbench-header"><div class="welcome-avatar"><StudioIcon name="sun-cloud"/></div><div class="welcome-text"><h2>{{title}}</h2><p>{{description}}</p><div v-if="$slots.tags" class="welcome-tags"><slot name="tags"/></div></div><div class="welcome-statistics"><slot/></div></section></template>
