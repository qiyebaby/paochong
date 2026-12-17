<script setup lang="ts">import mark from '../assets/images/logo-mark.webp';defineProps<{size?:number}>();</script>
<template><img class="studio-logo" :src="mark" alt="跑虫" :style="{width:(size??42)+'px',height:(size??42)+'px'}"/></template>
