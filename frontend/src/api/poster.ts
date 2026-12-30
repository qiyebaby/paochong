import { get, send } from './client';
import posterMaleBg from '../assets/images/poster-male.svg';
import posterFemaleBg from '../assets/images/poster-female.svg';
import posterCartoonBg from '../assets/images/poster-cartoon.svg';

/** 预置模板背景（前端内置资源，config 里以 preset:xxx 引用）。 */
export const POSTER_PRESET_BACKGROUNDS: Record<string, string> = {
  'preset:poster-male': posterMaleBg, 'preset:poster-female': posterFemaleBg, 'preset:poster-cartoon': posterCartoonBg,
};
export const resolvePosterBg = (url?: string) => (url && POSTER_PRESET_BACKGROUNDS[url]) || url;

export interface PosterElement {
  elementId: string; elementType: 'DATA' | 'TEXT' | 'ROUTE' | 'LINE';
  fieldCode?: string; text?: string;
  x: number; y: number; width: number; height: number;
  fontSize: number; fontFamily: string; fontWeight: string; color: string;
  textAlign: 'left' | 'center' | 'right'; opacity: number; zIndex: number;
  showLabel?: boolean; label?: string; labelSize?: number; labelColor?: string;
  showUnit?: boolean; unitSize?: number; unitColor?: string; lineWidth?: number;
  fontStyle?: 'normal' | 'italic'; letterSpacing?: number; textShadow?: boolean;
  visible?: boolean; locked?: boolean;
  routeColorMode?: 'solid' | 'pace';
  /** 配速渐变风格预设 code（见 POSTER_ROUTE_STYLES），默认 blue-orange。 */
  routeStyle?: string;
  /** 旧版字段（较快/较慢单色），仅兼容旧 JSON：无 routeStyle 时按两色插值成渐变；新版保存时同步为所选风格两端色。 */
  routeFastColor?: string; routeSlowColor?: string;
}

/** 配速动态颜色渐变风格：stops 为较快→较慢的色标，绘制时连续插值（真渐变，不是两色分段）。 */
export interface PosterRouteStyle { code: string; name: string; desc: string; stops: string[]; }
export const POSTER_ROUTE_STYLES: PosterRouteStyle[] = [
  { code: 'blue-orange', name: '蓝橙渐变', desc: '快蓝慢橙，与运动详情同口径',
    stops: ['#2589ed', '#31b2dd', '#43bca6', '#80c876', '#d4c958', '#ed9a42'] },
  { code: 'neon-green', name: '荧光绿', desc: '荧光绿快、深蓝慢，夜跑醒目',
    stops: ['#a6ff00', '#39ff6a', '#00e676', '#00bfa5', '#00acc1', '#2979ff'] },
  { code: 'rainbow', name: '彩虹', desc: '紫蓝绿黄橙红全色谱',
    stops: ['#7c4dff', '#2979ff', '#00c853', '#ffd600', '#ff6d00', '#ff1744'] },
  { code: 'flame', name: '火焰', desc: '亮黄快、深红慢，热力感',
    stops: ['#ffea00', '#ffc400', '#ff9100', '#ff6d00', '#ff3d00', '#d50000'] },
  { code: 'sunset', name: '日落', desc: '紫粉到暖橙，晚霞氛围',
    stops: ['#651fff', '#7c4dff', '#e040fb', '#ff4081', '#ff6e40', '#ffab40'] },
  { code: 'ocean', name: '海洋', desc: '青蓝到深紫，清凉深邃',
    stops: ['#00e5ff', '#00b0ff', '#2979ff', '#304ffe', '#651fff', '#aa00ff'] },
];
export const DEFAULT_ROUTE_STYLE = POSTER_ROUTE_STYLES[0]!;
export const routeStyleOf = (code?: string) => POSTER_ROUTE_STYLES.find(s => s.code === code);

const hexRgb = (hex: string): [number, number, number] | null => {
  const m = /^#([0-9a-fA-F]{6})$/.exec(hex.trim());
  if (!m) return null;
  const n = parseInt(m[1]!, 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
};
/** 在色标间按 t(0=较快,1=较慢) 连续插值取色。 */
export function routeGradientColor(stops: string[], t: number): string {
  const clamped = Math.max(0, Math.min(1, t));
  const pos = clamped * (stops.length - 1);
  const i = Math.min(stops.length - 2, Math.floor(pos));
  const a = hexRgb(stops[i]!), b = hexRgb(stops[i + 1]!);
  if (!a || !b) return stops[Math.round(pos)]!;
  const f = pos - i;
  const mix = (x: number, y: number) => Math.round(x + (y - x) * f);
  return `rgb(${mix(a[0], b[0])},${mix(a[1], b[1])},${mix(a[2], b[2])})`;
}
/** 元素实际使用的渐变色标：优先风格预设；旧 JSON 只有较快/较慢两色时以两色为两端插值；都没有用默认蓝橙。 */
export function routeStopsOf(el: PosterElement): string[] {
  const style = routeStyleOf(el.routeStyle);
  if (style) return style.stops;
  const fast = el.routeFastColor, slow = el.routeSlowColor;
  const isDefaultPair = (!fast || fast.toLowerCase() === '#2589ed') && (!slow || slow.toLowerCase() === '#ed9a42');
  if (fast && slow && hexRgb(fast) && hexRgb(slow) && !isDefaultPair) return [fast, slow];
  return DEFAULT_ROUTE_STYLE.stops;
}
/** 给轨迹元素补齐动态颜色默认值（老模板无此字段时编辑器/导出也有初始化颜色与默认选中风格）。 */
export function normalizeRouteElement(el: PosterElement): PosterElement {
  if (el.elementType !== 'ROUTE') return el;
  el.routeColorMode = el.routeColorMode === 'pace' ? 'pace' : 'solid';
  const stops = routeStopsOf(el);
  if (!routeStyleOf(el.routeStyle) && stops === DEFAULT_ROUTE_STYLE.stops) el.routeStyle = DEFAULT_ROUTE_STYLE.code;
  el.routeFastColor = stops[0]; el.routeSlowColor = stops[stops.length - 1];
  return el;
}
export interface PosterBackground { type: 'gradient' | 'image'; from?: string; to?: string; angle?: number; url?: string; overlay?: number; }
export interface PosterConfig { width: number; height: number; background: PosterBackground; elements: PosterElement[]; }
export interface PosterTemplate {
  id: number; code: string; name: string; category?: string; description?: string;
  width: number; height: number; backgroundUrl?: string; coverUrl?: string;
  configJson: string; sortOrder: number; enabled: boolean; createdAt?: string; updatedAt?: string;
}
export interface PosterRoutePoint { latitude: number; longitude: number; paceSeconds?: number | null; }
export interface PosterData { values: Record<string, { value: string; unit: string } | null>; route: PosterRoutePoint[][]; }

export const POSTER_CATEGORIES = ['专业运动', '自然摄影', '卡通趣味', '极简风格', '科技运动', '动漫风格', '山野探索', '复古纪念', '通用'];
export const POSTER_FIELDS: { code: string; label: string; unit: string }[] = [
  { code: 'distance', label: '运动距离', unit: 'km' }, { code: 'duration', label: '总用时', unit: '' },
  { code: 'avgPace', label: '平均配速', unit: '/km' }, { code: 'bestPace', label: '最快配速', unit: '/km' },
  { code: 'avgHeartRate', label: '平均心率', unit: 'bpm' }, { code: 'maxHeartRate', label: '最大心率', unit: 'bpm' },
  { code: 'avgCadence', label: '平均步频', unit: 'spm' }, { code: 'avgStride', label: '平均步幅', unit: 'm' },
  { code: 'calories', label: '消耗热量', unit: 'kcal' }, { code: 'elevationGain', label: '累计爬升', unit: 'm' },
  { code: 'elevationLoss', label: '累计下降', unit: 'm' }, { code: 'avgPower', label: '平均功率', unit: 'W' },
  { code: 'movingPace', label: '移动平均配速', unit: '/km' }, { code: 'location', label: '运动地点', unit: '' },
  { code: 'sportDate', label: '运动日期', unit: '' }, { code: 'nickname', label: '用户昵称', unit: '' },
  { code: 'activityName', label: '运动名称', unit: '' },
];
/** 美观字体预设：一键套用到选中元素（粗斜数字/标签小字/单位小字等组合）。 */
export interface PosterFontPreset { code: string; name: string; desc: string;
  apply: Partial<PosterElement>; }
export const POSTER_FONT_PRESETS: PosterFontPreset[] = [
  { code: 'sport-italic', name: '运动粗斜', desc: '超大粗斜数字+荧光绿单位',
    apply: { fontFamily: 'sans', fontWeight: 'bold', fontStyle: 'italic', color: '#FFFFFF', textShadow: true, unitColor: '#A6FF00', labelColor: '#E8F5E9' } },
  { code: 'clean-bold', name: '清爽粗体', desc: '白色粗体+浅绿标签',
    apply: { fontFamily: 'sans', fontWeight: 'bold', fontStyle: 'normal', color: '#FFFFFF', textShadow: true, unitColor: '#CDE8D2', labelColor: '#CDE8D2' } },
  { code: 'lime-accent', name: '荧光点缀', desc: '荧光绿数字+白单位',
    apply: { fontFamily: 'sans', fontWeight: 'bold', fontStyle: 'italic', color: '#A6FF00', textShadow: true, unitColor: '#FFFFFF', labelColor: '#FFFFFF' } },
  { code: 'elegant-serif', name: '优雅衬线', desc: '衬线标题感+暖白',
    apply: { fontFamily: 'serif', fontWeight: 'bold', fontStyle: 'normal', color: '#FFF7ED', textShadow: true, unitColor: '#FFC46B', labelColor: '#FFE3C2' } },
  { code: 'minimal-dark', name: '极简深色', desc: '深色文字配浅背景',
    apply: { fontFamily: 'sans', fontWeight: 'bold', fontStyle: 'normal', color: '#1d2b1d', textShadow: false, unitColor: '#2e7d46', labelColor: '#5a6b5a' } },
  { code: 'tech-mono', name: '科技等宽', desc: '等宽数字+荧光绿',
    apply: { fontFamily: 'mono', fontWeight: 'bold', fontStyle: 'normal', color: '#39FF6A', textShadow: true, unitColor: '#9FD8C9', labelColor: '#9FD8C9' } },
];

export const fieldLabel = (code?: string) => POSTER_FIELDS.find(f => f.code === code)?.label ?? code ?? '';

export const posterApi = {
  templates: () => get<PosterTemplate[]>('/poster/templates'),
  adminList: (params: Record<string, string>) => get<PosterTemplate[]>('/admin/posters', { params }),
  create: (body: unknown) => send<number>('POST', '/admin/posters', body),
  update: (id: number, body: unknown) => send<void>('PUT', '/admin/posters/' + id, body),
  copy: (id: number) => send<number>('POST', '/admin/posters/' + id + '/copy'),
  remove: (id: number) => send<void>('DELETE', '/admin/posters/' + id),
  setEnabled: (id: number, enabled: boolean) => send<void>('PUT', '/admin/posters/' + id + '/enabled', { enabled }),
  uploadImage: (dataUrl: string) => send<{ url: string }>('POST', '/admin/posters/upload-image', { dataUrl }, { timeout: 60000 }),
};

export function parseConfig(t: PosterTemplate): PosterConfig {
  try {
    const c = JSON.parse(t.configJson) as PosterConfig;
    return { width: c.width || t.width || 1080, height: c.height || t.height || 1440,
      background: c.background ?? { type: 'gradient', from: '#123524', to: '#2e7d46' },
      elements: (c.elements ?? []).map(normalizeRouteElement) };
  } catch { return { width: 1080, height: 1440, background: { type: 'gradient', from: '#123524', to: '#2e7d46' }, elements: [] }; }
}

export function mockPosterData(): PosterData {
  const v = (value: string, unit = '') => ({ value, unit });
  const route: PosterRoutePoint[] = [];
  for (let i = 0; i <= 60; i++) { const a = i / 60 * Math.PI * 2; route.push({ latitude: 22.54 + Math.sin(a) * 0.02 + Math.sin(a * 3) * 0.004, longitude: 114.05 + Math.cos(a) * 0.03, paceSeconds: 300 + Math.sin(a * 2) * 55 }); }
  return { route: [route], values: {
    distance: v('18.11', 'km'), duration: v('1:32:45'), avgPace: v('5\'07"', '/km'), bestPace: v('4\'38"', '/km'),
    avgHeartRate: v('152', 'bpm'), maxHeartRate: v('178', 'bpm'), avgCadence: v('182', 'spm'), avgStride: v('1.08', 'm'),
    calories: v('1156', 'kcal'), elevationGain: v('128', 'm'), elevationLoss: v('121', 'm'), avgPower: v('268', 'W'),
    movingPace: v('5\'02"', '/km'), location: v('深圳湾公园'), sportDate: v('2026-12-26'), nickname: v('跑者'), activityName: v('晨跑'),
  } };
}

const FONT_STACK: Record<string, string> = {
  sans: '"PingFang SC","Microsoft YaHei","Noto Sans SC",sans-serif',
  serif: '"Songti SC","SimSun","Noto Serif SC",serif',
  mono: '"SF Mono",Consolas,"Courier New",monospace',
};

function loadImage(src: string): Promise<HTMLImageElement | null> {
  return new Promise(resolve => { const img = new Image(); img.onload = () => resolve(img); img.onerror = () => resolve(null); img.src = src; });
}

/** 按模板 JSON 坐标绘制海报到 canvas（原始像素），预览与导出同一路径，保证一致。 */
export async function renderPoster(canvas: HTMLCanvasElement, config: PosterConfig, data: PosterData,
                                   backgroundOverride?: string | null, showBrand = true): Promise<void> {
  const W = config.width, H = config.height;
  canvas.width = W; canvas.height = H;
  const ctx = canvas.getContext('2d'); if (!ctx) return;
  const bg = config.background;
  // 背景
  const imgSrc = backgroundOverride || (bg.type === 'image' ? resolvePosterBg(bg.url) : undefined);
  const img = imgSrc ? await loadImage(imgSrc) : null;
  if (img) {
    const scale = Math.max(W / img.naturalWidth, H / img.naturalHeight);
    const dw = img.naturalWidth * scale, dh = img.naturalHeight * scale;
    ctx.drawImage(img, (W - dw) / 2, (H - dh) / 2, dw, dh);
  } else {
    const angle = ((bg.angle ?? 150) * Math.PI) / 180;
    const x1 = W / 2 - Math.cos(angle) * W, y1 = H / 2 - Math.sin(angle) * H;
    const x2 = W / 2 + Math.cos(angle) * W, y2 = H / 2 + Math.sin(angle) * H;
    const g = ctx.createLinearGradient(x1, y1, x2, y2);
    g.addColorStop(0, bg.from || '#123524'); g.addColorStop(1, bg.to || '#2e7d46');
    ctx.fillStyle = g; ctx.fillRect(0, 0, W, H);
    // 装饰光晕
    const rg = ctx.createRadialGradient(W * 0.85, H * 0.12, 40, W * 0.85, H * 0.12, W * 0.75);
    rg.addColorStop(0, 'rgba(255,255,255,0.22)'); rg.addColorStop(1, 'rgba(255,255,255,0)');
    ctx.fillStyle = rg; ctx.fillRect(0, 0, W, H);
  }
  if (img) { // 图片背景底部渐暗，保证数据区可读（参考图版式）
    const shade = ctx.createLinearGradient(0, H * 0.42, 0, H);
    shade.addColorStop(0, 'rgba(0,0,0,0)'); shade.addColorStop(0.55, 'rgba(0,0,0,0.42)'); shade.addColorStop(1, 'rgba(0,0,0,0.78)');
    ctx.fillStyle = shade; ctx.fillRect(0, 0, W, H);
    const topShade = ctx.createLinearGradient(0, 0, 0, H * 0.22);
    topShade.addColorStop(0, 'rgba(0,0,0,0.45)'); topShade.addColorStop(1, 'rgba(0,0,0,0)');
    ctx.fillStyle = topShade; ctx.fillRect(0, 0, W, H * 0.22);
  }
  if (bg.overlay && bg.overlay > 0) { ctx.fillStyle = `rgba(0,0,0,${Math.min(bg.overlay, 0.8)})`; ctx.fillRect(0, 0, W, H); }

  const isBrand = (el: PosterElement) => el.elementId === 'brand' || el.elementId === 'slogan' || /跑虫|PAOCHONG/i.test(el.text ?? '');
  const elements = [...config.elements].filter(el => el.visible !== false && (showBrand || !isBrand(el))).sort((a, b) => (a.zIndex ?? 0) - (b.zIndex ?? 0));
  for (const el of elements) {
    ctx.save();
    ctx.globalAlpha = el.opacity ?? 1;
    if (el.elementType === 'ROUTE') drawRoute(ctx, el, data.route);
    else if (el.elementType === 'LINE') { ctx.fillStyle = el.color; ctx.fillRect(el.x, el.y, el.width, Math.max(2, el.lineWidth ?? 4)); }
    else if (el.elementType === 'TEXT') drawText(ctx, el, el.text ?? '', '');
    else if (el.elementType === 'DATA') {
      const item = el.fieldCode ? data.values[el.fieldCode] : null;
      if (item && item.value) drawText(ctx, el, item.value, el.showUnit === false ? '' : item.unit);
      // 缺失字段自动隐藏，不显示 null/0
    }
    ctx.restore();
  }
  if (showBrand && !config.elements.some(isBrand)) {
    ctx.save(); ctx.shadowColor = 'rgba(0,0,0,.45)'; ctx.shadowBlur = 8;
    ctx.fillStyle = '#FFFFFF'; ctx.font = `bold 34px ${FONT_STACK.sans}`;
    ctx.textAlign = 'left'; ctx.textBaseline = 'top'; ctx.fillText('跑虫 PAOCHONG', 80, 70); ctx.restore();
  }
}

function drawText(ctx: CanvasRenderingContext2D, el: PosterElement, value: string, unit: string) {
  const family = FONT_STACK[el.fontFamily] ?? FONT_STACK.sans;
  const style = el.fontStyle === 'italic' ? 'italic ' : '';
  if (el.textShadow) { ctx.shadowColor = 'rgba(0,0,0,.55)'; ctx.shadowBlur = 10; ctx.shadowOffsetY = 3; }
  try { (ctx as any).letterSpacing = `${el.letterSpacing ?? 0}px`; } catch { /* 老浏览器忽略 */ }
  let y = el.y;
  if (el.showLabel && el.label) {
    ctx.fillStyle = el.labelColor || el.color;
    ctx.font = `normal ${el.labelSize ?? 26}px ${family}`;
    ctx.textAlign = el.textAlign; ctx.textBaseline = 'top';
    const lx = el.textAlign === 'center' ? el.x + el.width / 2 : el.textAlign === 'right' ? el.x + el.width : el.x;
    ctx.fillText(el.label, lx, y);
    y += (el.labelSize ?? 26) + 10;
  }
  ctx.fillStyle = el.color; ctx.textBaseline = 'top';
  ctx.font = `${style}${el.fontWeight || 'normal'} ${el.fontSize}px ${family}`;
  const valueW = ctx.measureText(value).width;
  ctx.font = `normal ${el.unitSize ?? Math.round(el.fontSize * 0.4)}px ${family}`;
  const unitW = unit ? ctx.measureText(' ' + unit).width : 0;
  const total = valueW + unitW;
  let startX = el.x;
  if (el.textAlign === 'center') startX = el.x + (el.width - total) / 2;
  if (el.textAlign === 'right') startX = el.x + el.width - total;
  ctx.textAlign = 'left';
  ctx.font = `${style}${el.fontWeight || 'normal'} ${el.fontSize}px ${family}`;
  ctx.fillText(value, startX, y);
  if (unit) {
    ctx.fillStyle = el.unitColor || el.color;
    ctx.font = `${style}bold ${el.unitSize ?? Math.round(el.fontSize * 0.4)}px ${family}`;
    ctx.fillText(' ' + unit, startX + valueW, y + el.fontSize - (el.unitSize ?? Math.round(el.fontSize * 0.4)));
  }
}

function drawRoute(ctx: CanvasRenderingContext2D, el: PosterElement, segments: PosterRoutePoint[][]) {
  const pts = segments.flat();
  if (pts.length < 2) return;
  const lats = pts.map(p => p.latitude), lngs = pts.map(p => p.longitude);
  const minLat = Math.min(...lats), maxLat = Math.max(...lats), minLng = Math.min(...lngs), maxLng = Math.max(...lngs);
  const latSpan = Math.max(maxLat - minLat, 1e-6), lngSpan = Math.max(maxLng - minLng, 1e-6);
  const pad = 24;
  const scale = Math.min((el.width - pad * 2) / lngSpan, (el.height - pad * 2) / latSpan);
  const offX = el.x + (el.width - lngSpan * scale) / 2, offY = el.y + (el.height - latSpan * scale) / 2;
  const xy = (p: PosterRoutePoint) => [offX + (p.longitude - minLng) * scale, offY + (maxLat - p.latitude) * scale] as const;
  ctx.lineWidth = el.lineWidth ?? 6; ctx.lineJoin = 'round'; ctx.lineCap = 'round';
  ctx.shadowColor = el.color; ctx.shadowBlur = 12;
  // 配速动态颜色（默认关）：10%~90% 分位归一化，按所选渐变风格连续插值着色；无配速数据回退默认色
  const paces = pts.map(p => p.paceSeconds).filter((v): v is number => v != null && v > 0 && v <= 3600).sort((a, b) => a - b);
  const paceMode = el.routeColorMode === 'pace' && paces.length > 2;
  if (paceMode) {
    const low = paces[Math.floor(paces.length * 0.1)] ?? paces[0], high = paces[Math.floor(paces.length * 0.9)] ?? low + 1;
    const stops = routeStopsOf(el);
    const colorOf = (pace?: number | null) => pace == null || !(pace > 0) ? el.color
      : routeGradientColor(stops, (pace - low) / Math.max(1, high - low));
    for (const seg of segments) {
      for (let i = 1; i < seg.length; i++) {
        const c = colorOf(seg[i].paceSeconds ?? seg[i - 1].paceSeconds);
        ctx.strokeStyle = c; ctx.shadowColor = c;
        const [x1, y1] = xy(seg[i - 1]), [x2, y2] = xy(seg[i]);
        ctx.beginPath(); ctx.moveTo(x1, y1); ctx.lineTo(x2, y2); ctx.stroke();
      }
    }
  } else {
    ctx.strokeStyle = el.color;
    for (const seg of segments) {
      if (seg.length < 2) continue;
      ctx.beginPath();
      seg.forEach((p, i) => { const [x, y] = xy(p); if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y); });
      ctx.stroke();
    }
  }
  ctx.shadowBlur = 0;
  const [sx, sy] = xy(pts[0]); const [ex, ey] = xy(pts[pts.length - 1]);
  ctx.fillStyle = '#ffffff'; ctx.beginPath(); ctx.arc(sx, sy, 10, 0, Math.PI * 2); ctx.fill();
  ctx.fillStyle = el.color; ctx.beginPath(); ctx.arc(ex, ey, 12, 0, Math.PI * 2); ctx.fill();
  ctx.strokeStyle = '#ffffff'; ctx.lineWidth = 4; ctx.stroke();
}

export function newElement(type: PosterElement['elementType'], fieldCode?: string): PosterElement {
  return {
    elementId: type.toLowerCase() + '_' + Date.now().toString(36) + Math.floor(Math.random() * 999),
    elementType: type, fieldCode, text: type === 'TEXT' ? '自定义文案' : undefined,
    x: 80, y: 500, width: type === 'ROUTE' ? 920 : 600, height: type === 'ROUTE' ? 380 : 110,
    fontSize: 56, fontFamily: 'sans', fontWeight: 'bold', color: '#FFFFFF', textAlign: 'left',
    opacity: 1, zIndex: 2, showLabel: type === 'DATA', label: fieldLabel(fieldCode), labelSize: 26,
    labelColor: '#E8F5E9', showUnit: true, unitSize: 28, lineWidth: 6,
    routeColorMode: 'solid', routeStyle: DEFAULT_ROUTE_STYLE.code,
    routeFastColor: DEFAULT_ROUTE_STYLE.stops[0], routeSlowColor: DEFAULT_ROUTE_STYLE.stops[DEFAULT_ROUTE_STYLE.stops.length - 1],
  };
}

/** 模板 JSON 导出格式（给 AI 生成/跨环境迁移用），导入兼容裸 config 与 configJson 字符串。 */
export interface PosterTemplateExport {
  version: 1; type: 'paochong-poster-template';
  template: { code: string; name: string; category: string; description: string;
    width: number; height: number; sortOrder: number; enabled: boolean; config: PosterConfig };
}
export interface PosterImportResult {
  code: string; name: string; category: string; description: string;
  sortOrder: number; enabled: boolean; config: PosterConfig; warnings: string[];
}

export function buildPosterExport(t: { code: string; name: string; category?: string; description?: string;
  sortOrder?: number; enabled?: boolean }, config: PosterConfig): PosterTemplateExport {
  const normalized: PosterConfig = { ...config, elements: config.elements.map(el => normalizeRouteElement({ ...el })) };
  return { version: 1, type: 'paochong-poster-template', template: {
    code: t.code, name: t.name, category: t.category || '专业运动', description: t.description || '',
    width: config.width, height: config.height, sortOrder: t.sortOrder ?? 0, enabled: t.enabled ?? true, config: normalized } };
}

const num = (v: unknown, def: number, min: number, max: number) => {
  const n = typeof v === 'number' ? v : Number(v);
  return Number.isFinite(n) ? Math.min(max, Math.max(min, Math.round(n * 100) / 100)) : def;
};
const color = (v: unknown, def: string, warnings: string[], what: string) => {
  if (typeof v === 'string' && /^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(v.trim())) return v.trim();
  if (v != null && v !== '') warnings.push(`${what}颜色「${String(v)}」不合法，已用默认 ${def}`);
  return def;
};

/** 解析并规范化导入 JSON：补默认值、校验字段编码/元素类型，问题收集为 warnings，硬错误抛异常。 */
export function parsePosterImport(text: string): PosterImportResult {
  let raw: any;
  try { raw = JSON.parse(text); } catch { throw new Error('不是合法 JSON，请检查括号和逗号'); }
  if (!raw || typeof raw !== 'object') throw new Error('JSON 顶层必须是对象');
  const warnings: string[] = [];
  const tpl = (raw.template && typeof raw.template === 'object') ? raw.template : raw;
  let cfgRaw: any = tpl.config ?? raw.config;
  if (!cfgRaw && typeof tpl.configJson === 'string') { try { cfgRaw = JSON.parse(tpl.configJson); } catch { throw new Error('configJson 不是合法 JSON'); } }
  if (!cfgRaw && Array.isArray(tpl.elements)) cfgRaw = tpl;
  if (!cfgRaw || !Array.isArray(cfgRaw.elements)) throw new Error('缺少 config.elements 数组，无法导入');
  if (cfgRaw.elements.length === 0) throw new Error('elements 为空，海报没有任何元素');
  if (cfgRaw.elements.length > 100) throw new Error('元素超过 100 个');

  const width = num(cfgRaw.width ?? tpl.width, 1080, 320, 3000);
  const height = num(cfgRaw.height ?? tpl.height, 1440, 320, 4000);
  const bgRaw = cfgRaw.background ?? {};
  let background: PosterBackground;
  if (bgRaw.type === 'image' && typeof bgRaw.url === 'string' && (/^\/api\/generated-images\/[0-9a-fA-F-]{36}\.jpg$/.test(bgRaw.url) || bgRaw.url in POSTER_PRESET_BACKGROUNDS)) {
    background = { type: 'image', url: bgRaw.url, overlay: num(bgRaw.overlay, 0.25, 0, 0.8) };
    warnings.push('背景图引用的是本系统已上传图片，换环境导入前需先上传背景图再改 url');
  } else {
    if (bgRaw.type === 'image') warnings.push('背景图 url 不是本系统上传路径，已改用渐变背景，导入后可在编辑器上传背景图');
    background = { type: 'gradient', from: color(bgRaw.from, '#123524', warnings, '背景起始'),
      to: color(bgRaw.to, '#2e7d46', warnings, '背景结束'), angle: num(bgRaw.angle, 150, 0, 360),
      overlay: num(bgRaw.overlay, 0.2, 0, 0.8) };
  }

  const fieldCodes = new Set(POSTER_FIELDS.map(f => f.code));
  const seen = new Set<string>();
  const elements: PosterElement[] = cfgRaw.elements.map((e: any, i: number) => {
    if (!e || typeof e !== 'object') throw new Error(`第 ${i + 1} 个元素不是对象`);
    const type = String(e.elementType || 'TEXT').toUpperCase();
    if (!['DATA', 'TEXT', 'ROUTE', 'LINE'].includes(type)) throw new Error(`第 ${i + 1} 个元素类型「${e.elementType}」不支持，只支持 DATA/TEXT/ROUTE/LINE`);
    let id = typeof e.elementId === 'string' && e.elementId ? e.elementId : `${type.toLowerCase()}_${i + 1}`;
    if (seen.has(id)) { warnings.push(`元素 id「${id}」重复，已自动改名`); id = `${id}_${i + 1}`; }
    seen.add(id);
    const el: PosterElement = {
      elementId: id, elementType: type as PosterElement['elementType'],
      x: num(e.x, 80, -width, width * 2), y: num(e.y, 100, -height, height * 2),
      width: num(e.width, 600, 10, width * 2), height: num(e.height, 110, 2, height * 2),
      fontSize: num(e.fontSize, 56, 10, 400),
      fontFamily: ['sans', 'serif', 'mono'].includes(e.fontFamily) ? e.fontFamily : 'sans',
      fontWeight: e.fontWeight === 'bold' || e.fontWeight === 'normal' ? e.fontWeight : 'bold',
      color: color(e.color, '#FFFFFF', warnings, `元素 ${id} `),
      textAlign: ['left', 'center', 'right'].includes(e.textAlign) ? e.textAlign : 'left',
      opacity: num(e.opacity, 1, 0.05, 1), zIndex: num(e.zIndex, 2, -10, 99),
      visible: e.visible !== false, locked: e.locked === true,
      showLabel: e.showLabel !== false, label: typeof e.label === 'string' ? e.label.slice(0, 30) : '',
      labelSize: num(e.labelSize, 26, 10, 120),
      labelColor: color(e.labelColor, '#E8F5E9', warnings, `元素 ${id} 标签`),
      showUnit: e.showUnit !== false, unitSize: num(e.unitSize, 28, 10, 200),
      lineWidth: num(e.lineWidth, 6, 1, 40),
      unitColor: e.unitColor ? color(e.unitColor, '#A6FF00', warnings, `元素 ${id} 单位`) : undefined,
      fontStyle: e.fontStyle === 'italic' ? 'italic' : 'normal',
      letterSpacing: num(e.letterSpacing, 0, -5, 30), textShadow: e.textShadow === true,
      routeColorMode: e.routeColorMode === 'pace' ? 'pace' : 'solid',
      // 渐变风格：合法 code 直接用；旧 JSON 只有较快/较慢两色时保留两色插值兼容；都没有默认蓝橙
      routeStyle: routeStyleOf(e.routeStyle)?.code
        ?? (e.routeFastColor || e.routeSlowColor ? undefined : DEFAULT_ROUTE_STYLE.code),
      routeFastColor: e.routeFastColor ? color(e.routeFastColor, DEFAULT_ROUTE_STYLE.stops[0]!, warnings, `元素 ${id} 较快`) : undefined,
      routeSlowColor: e.routeSlowColor ? color(e.routeSlowColor, DEFAULT_ROUTE_STYLE.stops[DEFAULT_ROUTE_STYLE.stops.length - 1]!, warnings, `元素 ${id} 较慢`) : undefined,
    };
    if (e.routeStyle && !routeStyleOf(e.routeStyle)) warnings.push(`元素 ${id} 轨迹风格「${e.routeStyle}」不存在，已忽略并用默认/旧版颜色`);
    normalizeRouteElement(el);
    if (type === 'DATA') {
      if (!fieldCodes.has(e.fieldCode)) throw new Error(`元素 ${id} 的 fieldCode「${e.fieldCode}」不支持，见字段编码表`);
      el.fieldCode = e.fieldCode;
      if (!el.label) el.label = fieldLabel(e.fieldCode);
    }
    if (type === 'TEXT') el.text = typeof e.text === 'string' ? e.text.slice(0, 200) : '';
    if (el.x < 0 || el.y < 0 || el.x > width || el.y > height) warnings.push(`元素 ${id} 位置 (${el.x},${el.y}) 超出画布，可能看不见`);
    return el;
  });

  const codeRaw = typeof tpl.code === 'string' ? tpl.code.trim() : '';
  const code = /^[A-Za-z0-9_-]{1,64}$/.test(codeRaw) ? codeRaw : 'poster-import-' + Date.now().toString(36);
  if (code !== codeRaw) warnings.push('模板编码缺失或不合法，已自动生成，导入前可修改');
  const category = POSTER_CATEGORIES.includes(tpl.category) ? tpl.category : '专业运动';
  if (tpl.category && category !== tpl.category) warnings.push(`分类「${tpl.category}」不在现有分类中，已归入专业运动`);
  return {
    code, name: (typeof tpl.name === 'string' && tpl.name.trim() ? tpl.name.trim() : '导入的海报模板').slice(0, 100),
    category, description: typeof tpl.description === 'string' ? tpl.description.slice(0, 500) : '',
    sortOrder: num(tpl.sortOrder, 99, 0, 9999), enabled: tpl.enabled !== false,
    config: { width, height, background, elements }, warnings,
  };
}
