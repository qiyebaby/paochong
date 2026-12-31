/**
 * 海报模板参数/字段映射/校验的对外规定见 assets/poster-spec.md（后台「海报开发规定」下载的就是它）。
 * 本文件或 ActivityDetailView 的 posterData 映射有任何变更，必须同步更新该 MD。
 */
import { get, send } from './client';
import { PACE_ROUTE_COLORS, paceRouteColor, paceRouteRange } from '../utils/pace-route';
export { PACE_ROUTE_COLORS };
import '../assets/poster-condensed.css';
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
  /** 旧版字段（渐变风格/较快较慢两色），仅兼容旧 JSON 不报错；现统一用运动详情同款分段配速色阶，忽略其取值。 */
  routeStyle?: string;
  routeFastColor?: string; routeSlowColor?: string;
}

/**
 * 配速动态颜色与运动详情页完全一致（utils/pace-route）：6 档离散色阶，
 * 每段按该段配速取色、相邻同色合并，不是整条渐变。旧版渐变风格字段只兼容不生效。
 */
/** 给轨迹元素补齐默认值：动态颜色默认关闭；旧风格字段统一收敛为详情色阶两端色，老模板不报错。 */
export function normalizeRouteElement(el: PosterElement): PosterElement {
  if (el.elementType !== 'ROUTE') return el;
  el.routeColorMode = el.routeColorMode === 'pace' ? 'pace' : 'solid';
  el.routeStyle = 'detail';
  el.routeFastColor = PACE_ROUTE_COLORS[0];
  el.routeSlowColor = PACE_ROUTE_COLORS[PACE_ROUTE_COLORS.length - 1];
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
  { code: 'sport-condensed', name: '运动窄体', desc: '窄体数字（1 不占宽）+白单位，运动手表分享图风',
    apply: { fontFamily: 'condensed', fontWeight: 'bold', fontStyle: 'normal', color: '#FFFFFF', textShadow: true, unitColor: '#FFFFFF', labelColor: '#D8DEE6' } },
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
  // 运动窄体：内嵌 Poster Condensed（Barlow Condensed SemiBold 子集），中文回退黑体
  condensed: '"Poster Condensed",Bahnschrift,"Arial Narrow","Roboto Condensed","Noto Sans Condensed","PingFang SC","Microsoft YaHei","Noto Sans SC",sans-serif',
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
  // 窄体字体先就绪再绘制，避免预览/导出落到回退字体导致数字宽度不一致
  if (config.elements.some(el => el.fontFamily === 'condensed') && typeof document !== 'undefined' && document.fonts) {
    try { await Promise.all([
      document.fonts.load('400 100px "Poster Condensed"', '0123456789'),
      document.fonts.load('700 100px "Poster Condensed"', '0123456789'),
    ]); } catch { /* 加载失败自动回退系统窄体/黑体 */ }
  }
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
  // 配速动态颜色（默认关）：与运动详情同口径——10%~90% 分位、6 档色阶分段着色，
  // 相邻同色段合并成一条路径绘制，不做连续渐变、不加发光；无配速数据回退默认色
  const paces = pts.map(p => p.paceSeconds).filter((v): v is number => v != null && v > 0 && v <= 3600);
  const paceMode = el.routeColorMode === 'pace' && paces.length > 2;
  if (paceMode) {
    ctx.shadowBlur = 0;
    const { low, high } = paceRouteRange(paces);
    const colorOf = (pace?: number | null) => pace == null || !(pace > 0) ? el.color : paceRouteColor(pace, low, high);
    for (const seg of segments) {
      let runColor = ''; let run: (readonly [number, number])[] = [];
      const flush = () => {
        if (run.length > 1) {
          ctx.strokeStyle = runColor; ctx.beginPath();
          run.forEach(([x, y], i) => { if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y); });
          ctx.stroke();
        }
        run = [];
      };
      for (let i = 1; i < seg.length; i++) {
        const c = colorOf(seg[i].paceSeconds ?? seg[i - 1].paceSeconds);
        if (c !== runColor) { const last = run[run.length - 1]; flush(); run = last ? [last, xy(seg[i])] : [xy(seg[i - 1]), xy(seg[i])]; runColor = c; }
        else run.push(xy(seg[i]));
      }
      flush();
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
    routeColorMode: 'solid', routeStyle: 'detail',
    routeFastColor: PACE_ROUTE_COLORS[0], routeSlowColor: PACE_ROUTE_COLORS[PACE_ROUTE_COLORS.length - 1],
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
      fontFamily: ['condensed', 'sans', 'serif', 'mono'].includes(e.fontFamily) ? e.fontFamily : 'sans',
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
      // 旧版渐变风格/两色字段只兼容不报错，现统一运动详情同款分段配速色阶（normalize 收敛）
      routeStyle: typeof e.routeStyle === 'string' ? e.routeStyle : undefined,
      routeFastColor: e.routeFastColor ? color(e.routeFastColor, PACE_ROUTE_COLORS[0], warnings, `元素 ${id} 较快`) : undefined,
      routeSlowColor: e.routeSlowColor ? color(e.routeSlowColor, PACE_ROUTE_COLORS[PACE_ROUTE_COLORS.length - 1], warnings, `元素 ${id} 较慢`) : undefined,
    };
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
