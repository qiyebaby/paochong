<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { mapRuntime } from '../../api/settings';
import { useThemeStore } from '../../stores/theme';
import { loadAmap, type AmapMap, type AmapOverlay, type AmapPoint } from '../activities/map/amap';
import { drawRoute, routeCamera } from '../activities/map/route-drawing';
import { wgs84ToGcj02 } from '../activities/map/leaflet';

// 实测轨迹地图：复用活动详情的高德底图与轨迹绘制；无 Key/加载失败时纯轨迹兜底。
// 公里标记按轨迹累计距离计算（只用轨迹点，不含配速/时间）。
const props = defineProps<{ points: [number, number][]; height?: number }>();
const theme = useThemeStore();
const canvas = ref<HTMLElement>();
const ready = ref(false);
const mapError = ref('');
let map: AmapMap | undefined;
let generation = 0;
let alive = true;

const drawing = computed(() => drawRoute({
  status: 'AVAILABLE', message: '', coordinateSystem: 'WGS84',
  segments: [props.points.map(([latitude, longitude]) => ({ latitude, longitude }))],
  pointCount: props.points.length, fetchedAt: null, retryAfter: null,
}));

function haversineM(a: [number, number], b: [number, number]): number {
  const r = 6371000, dLat = (b[0] - a[0]) * Math.PI / 180, dLng = (b[1] - a[1]) * Math.PI / 180;
  const h = Math.sin(dLat / 2) ** 2
    + Math.cos(a[0] * Math.PI / 180) * Math.cos(b[0] * Math.PI / 180) * Math.sin(dLng / 2) ** 2;
  return 2 * r * Math.asin(Math.min(1, Math.sqrt(h)));
}
const kmPoints = computed(() => {
  const marks: { km: number; point: AmapPoint }[] = [];
  let acc = 0, nextKm = 1000;
  for (let i = 1; i < props.points.length; i++) {
    acc += haversineM(props.points[i - 1]!, props.points[i]!);
    while (acc >= nextKm) {
      const [lat, lon] = wgs84ToGcj02(props.points[i]![0], props.points[i]![1]);
      marks.push({ km: nextKm / 1000, point: [lon, lat] });
      nextKm += 1000;
    }
  }
  return marks;
});

async function initialize() {
  const id = ++generation;
  ready.value = false; mapError.value = '';
  map?.destroy(); map = undefined;
  if (!drawing.value || !canvas.value) return;
  try {
    const config = await mapRuntime();
    if (!alive || id !== generation || !canvas.value) return;
    const AMap = await loadAmap(config);
    if (!alive || id !== generation || !canvas.value || !drawing.value) return;
    const camera = routeCamera(drawing.value, canvas.value.clientWidth || 600, canvas.value.clientHeight || 380);
    const instance = new AMap.Map(canvas.value, {
      viewMode: '2D', zoom: camera.zoom, center: camera.center,
      dragEnable: true, zoomEnable: true, doubleClickZoom: true,
      mapStyle: theme.theme === 'dark' ? 'amap://styles/dark' : 'amap://styles/normal',
    });
    map = instance;
    const lines = drawing.value.segments.filter(s => s.length > 1).map(path => new AMap.Polyline({
      path, strokeColor: '#6d4fc2', strokeWeight: 4, strokeOpacity: .95, lineJoin: 'round', lineCap: 'round',
    }));
    const placed: AmapPoint[] = [];
    const kmMarkers: AmapOverlay[] = kmPoints.value.map(({ km, point }) => {
      const near = placed.filter(([a, b]) => Math.abs(a - point[0]) < 0.0006 && Math.abs(b - point[1]) < 0.0006).length;
      placed.push(point);
      const off = [[-11, -11], [6, -28], [-28, 6], [6, 6], [-28, -28], [14, -11], [-11, 14]][Math.min(near, 6)]!;
      return new AMap.Marker({
        position: point, zIndex: 10,
        content: '<div style="width:22px;height:22px;border-radius:50%;background:#fff;color:#333;font-size:11px;font-weight:700;display:flex;align-items:center;justify-content:center;border:1.5px solid #6d4fc2;box-shadow:0 1px 4px rgba(0,0,0,.3)">' + km + '</div>',
        offset: new AMap.Pixel(off[0]!, off[1]!),
      });
    });
    const ends = [
      new AMap.Marker({ position: drawing.value.first, zIndex: 30, content: '<div style="padding:2px 8px;border-radius:6px;background:#16a34a;color:#fff;font-size:12px;font-weight:700;white-space:nowrap">起点</div>', offset: new AMap.Pixel(-20, -30) }),
      new AMap.CircleMarker({ center: drawing.value.last, zIndex: 31, radius: 7, strokeColor: '#fff', strokeWeight: 2, fillColor: '#ef646f', fillOpacity: 1 }),
    ];
    instance.add([...lines, ...kmMarkers, ...ends]);
    const fit = () => {
      if (id !== generation || !canvas.value || !canvas.value.clientWidth) return;
      instance.resize?.();
      instance.setFitView([...lines, ...ends], true, [30, 40, 30, 30], 18);
    };
    requestAnimationFrame(() => requestAnimationFrame(fit));
    instance.on('complete', () => { if (id === generation) { ready.value = true; fit(); } });
    instance.on('error', () => { if (id === generation) { ready.value = false; mapError.value = '底图暂时不可用，已保留实测轨迹'; } });
  } catch (cause) {
    if (id === generation) mapError.value = cause instanceof Error ? cause.message : '底图加载失败，已保留实测轨迹';
  }
}
onMounted(() => void nextTick(initialize));
watch(() => props.points, () => void nextTick(initialize));
watch(() => theme.theme, () => map?.setMapStyle?.(theme.theme === 'dark' ? 'amap://styles/dark' : 'amap://styles/normal'));
onBeforeUnmount(() => { alive = false; generation++; map?.destroy(); });
</script>

<template>
  <div class="route-map" :style="{ height: (height ?? 400) + 'px' }">
    <div v-if="drawing" ref="canvas" class="route-map-canvas" :class="{ ready }" />
    <svg v-if="drawing && !ready" class="route-map-sketch" viewBox="0 0 160 100" aria-label="实测轨迹">
      <path v-for="(path, i) in drawing.paths" :key="i" :d="path" fill="none" stroke="#6d4fc2"
        stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
      <circle :cx="drawing.start.x" :cy="drawing.start.y" r="2.2" fill="#16a34a" stroke="white" stroke-width=".6" />
      <circle :cx="drawing.end.x" :cy="drawing.end.y" r="2.6" fill="#ef646f" stroke="white" stroke-width=".6" />
    </svg>
    <span v-if="drawing && !ready && mapError" class="route-map-note">{{ mapError }}</span>
  </div>
</template>

<style scoped>
.route-map{position:relative;overflow:hidden;background:var(--soft,#f3f6f4);border-radius:10px}
.route-map-canvas,.route-map-sketch{position:absolute;inset:0;width:100%;height:100%}
.route-map-canvas{opacity:0}
.route-map-canvas.ready{opacity:1}
.route-map-note{position:absolute;left:12px;bottom:12px;padding:5px 9px;border-radius:6px;background:var(--surface,#fff);color:var(--muted,#84938a);font-size:11px}
</style>
