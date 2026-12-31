<script setup lang="ts">
import type {StudioIconName} from '../types/icon';
defineProps<{name:StudioIconName}>();
const paths: Record<string, string> = {
  brand: 'M3 16l5-8 4 5 4-9 5 12M3 20h18', dashboard: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  sun: 'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5',
  moon: 'M20.9 13A9 9 0 0 1 11 3.1 9 9 0 1 0 20.9 13Z', refresh: 'M20 7v5h-5M4 17v-5h5M6 7a7 7 0 0 1 12-1l2 6M4 12l2 6a7 7 0 0 0 12-1',
  run: 'M15 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4M5 10l5-2 4 4 5 1M10 8l-2 6 5 2-2 6M8 14l-4 7',
  database: 'M4 5c0-4 16-4 16 0s-16 4-16 0M4 5v14c0 4 16 4 16 0V5M4 12c0 4 16 4 16 0',
  arrow: 'M5 12h14m-6-6 6 6-6 6', check: 'm5 12 4 4L19 6', info: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 11v6m0-10v.1',
  route:'M5 4a2 2 0 1 0 0 4 2 2 0 0 0 0-4M19 16a2 2 0 1 0 0 4 2 2 0 0 0 0-4M7 6h8a4 4 0 0 1 0 8H9a4 4 0 0 0 0 4h8',heart:'M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8',gauge:'M4 18a9 9 0 1 1 16 0M12 12l5-5M4 18h16M5 9l2 1M11 3v2',clock:'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 7v5l3 2',calendar:'M4 5h16v16H4zM8 3v4m8-4v4M4 10h16M8 14h2m4 0h2m-8 3h2',settings:'M9 3h6l1 3 3 1 2 5-2 5-3 1-1 3H9l-1-3-3-1-2-5 2-5 3-1 1-3M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6','sun-cloud':'M9 3v2M3 9h2M4 4l2 2M16 4l-2 2M8 14a5 5 0 1 1 7-6M9 20h10a3 3 0 0 0 0-6 5 5 0 0 0-10-1 3.5 3.5 0 0 0 0 7',trophy:'M8 3h8v7a4 4 0 0 1-8 0V3M8 5H4v3a4 4 0 0 0 4 4m8-7h4v3a4 4 0 0 1-4 4M12 14v5M8 21h8',file:'M6 3h8l4 4v14H6zM14 3v5h4M9 12h6m-6 4h6',pen:'M4 20l4-1L20 7l-3-3L5 16l-1 4M14 7l3 3',
  flame:'M12 3c1 3-2 4.5-2 7a4.5 4.5 0 0 0 9 0c0-1.5-.5-2.5-1.5-4C16 8 15 9 14 9c0-2.5-.8-4.5-2-6zM12 21a6.5 6.5 0 0 1-6.5-6.5C5.5 11 8 9 9.5 6.5 11 9 12 10 12.5 12',footprints:'M7 4c1.7 0 3 2 3 4.5S8.7 13 7 13 4 11 4 8.5 5.3 4 7 4zM7 16c1.7 0 3 .8 3 2s-1.3 2-3 2-3-.8-3-2 1.3-2 3-2zM17 11c1.7 0 3 2 3 4.5S18.7 20 17 20s-3-2-3-4.5S15.3 11 17 11z',mountain:'M3 19l6-11 4 6 3-4 5 9z',zap:'M13 2L4 14h6l-1 8 9-12h-6z',
  list:'M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01',chart:'M4 20V10M10 20V4M16 20v-7M22 20H2',
  zones:'M4 6h16M4 12h11M4 18h6',
  users:'M16 20v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M9 10a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM22 20v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8',
  user:'M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z',
  image:'M4 5h16v14H4zM4 16l5-5 3 3 3-3 5 5M9 9a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3',share:'M14 4h6v6M20 4l-9 9M20 14v6H4V4h6',
  eye:'M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6',
  'eye-off':'M3 3l18 18M10.6 5.2A9.8 9.8 0 0 1 12 5c6.5 0 10 7 10 7a17 17 0 0 1-3.2 3.9M6.6 6.9A16.6 16.6 0 0 0 2 12s3.5 7 10 7c1.5 0 2.9-.4 4.1-1M9.9 9.9a3 3 0 0 0 4.2 4.2',
  lock:'M5 11h14v10H5zM8 11V7a4 4 0 0 1 8 0v4', unlock:'M5 11h14v10H5zM8 11V7a4 4 0 0 1 7.8-1.3',
  layers:'M12 3l9 5-9 5-9-5 9-5zM3 13l9 5 9-5', type:'M5 6V4h14v2M12 4v16M9 20h6',
  plus:'M12 5v14M5 12h14', minus:'M5 12h14', maximize:'M8 3H3v5M16 3h5v5M8 21H3v-5M16 21h5v-5',
  'chevron-down':'m6 9 6 6 6-6', 'chevron-left':'m15 6-6 6 6 6', 'chevron-right':'m9 6 6 6-6 6',
  copy:'M9 9h11v11H9zM5 15H4V4h11v1', trash:'M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6M14 11v6',
  play:'M7 4l13 8-13 8z', save:'M5 3h12l4 4v14H5zM8 3v5h8V3M8 21v-8h8v8', x:'M6 6l12 12M18 6L6 18',
  server: 'M3 3h18v7H3zM3 14h18v7H3zM7 6h.1M7 17h.1',
  download: 'M12 3v12m0 0 5-5m-5 5-5-5M4 17v3h16v-3',
};
</script>
<template><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="paths[name]" /></svg></template>
