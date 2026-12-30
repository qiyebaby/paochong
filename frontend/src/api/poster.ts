import { get, send } from './client';

export interface PosterElement {
  elementId: string; elementType: 'DATA' | 'TEXT' | 'ROUTE' | 'LINE';
  fieldCode?: string; text?: string;
  x: number; y: number; width: number; height: number;
  fontSize: number; fontFamily: string; fontWeight: string; color: string;
  textAlign: 'left' | 'center' | 'right'; opacity: number; zIndex: number;
  showLabel?: boolean; label?: string; labelSize?: number; labelColor?: string;
  showUnit?: boolean; unitSize?: number; lineWidth?: number;
}
export interface PosterBackground { type: 'gradient' | 'image'; from?: string; to?: string; angle?: number; url?: string; overlay?: number; }
export interface PosterConfig { width: number; height: number; background: PosterBackground; elements: PosterElement[]; }
export interface PosterTemplate {
  id: number; code: string; name: string; category?: string; description?: string;
  width: number; height: number; backgroundUrl?: string; coverUrl?: string;
  configJson: string; sortOrder: number; enabled: boolean; createdAt?: string; updatedAt?: string;
}
export interface PosterData { values: Record<string, { value: string; unit: string } | null>; route: { latitude: number; longitude: number }[][]; }

export const POSTER_CATEGORIES = ['专业运动', '自然摄影', '卡通趣味', '极简风格', '科技运动', '动漫风格', '山野探索', '复古纪念'];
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
      background: c.background ?? { type: 'gradient', from: '#123524', to: '#2e7d46' }, elements: c.elements ?? [] };
  } catch { return { width: 1080, height: 1440, background: { type: 'gradient', from: '#123524', to: '#2e7d46' }, elements: [] }; }
}

export function mockPosterData(): PosterData {
  const v = (value: string, unit = '') => ({ value, unit });
  const route: { latitude: number; longitude: number }[] = [];
  for (let i = 0; i <= 60; i++) { const a = i / 60 * Math.PI * 2; route.push({ latitude: 22.54 + Math.sin(a) * 0.02 + Math.sin(a * 3) * 0.004, longitude: 114.05 + Math.cos(a) * 0.03 }); }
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
  const imgSrc = backgroundOverride || (bg.type === 'image' ? bg.url : undefined);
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
  if (bg.overlay && bg.overlay > 0) { ctx.fillStyle = `rgba(0,0,0,${Math.min(bg.overlay, 0.8)})`; ctx.fillRect(0, 0, W, H); }

  const isBrand = (el: PosterElement) => el.elementId === 'brand' || el.elementId === 'slogan' || /跑虫|PAOCHONG/i.test(el.text ?? '');
  const elements = [...config.elements].filter(el => showBrand || !isBrand(el)).sort((a, b) => (a.zIndex ?? 0) - (b.zIndex ?? 0));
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
  ctx.font = `${el.fontWeight || 'normal'} ${el.fontSize}px ${family}`;
  const valueW = ctx.measureText(value).width;
  ctx.font = `normal ${el.unitSize ?? Math.round(el.fontSize * 0.4)}px ${family}`;
  const unitW = unit ? ctx.measureText(' ' + unit).width : 0;
  const total = valueW + unitW;
  let startX = el.x;
  if (el.textAlign === 'center') startX = el.x + (el.width - total) / 2;
  if (el.textAlign === 'right') startX = el.x + el.width - total;
  ctx.textAlign = 'left';
  ctx.font = `${el.fontWeight || 'normal'} ${el.fontSize}px ${family}`;
  ctx.fillText(value, startX, y);
  if (unit) {
    ctx.font = `normal ${el.unitSize ?? Math.round(el.fontSize * 0.4)}px ${family}`;
    ctx.fillText(' ' + unit, startX + valueW, y + el.fontSize - (el.unitSize ?? Math.round(el.fontSize * 0.4)));
  }
}

function drawRoute(ctx: CanvasRenderingContext2D, el: PosterElement, segments: { latitude: number; longitude: number }[][]) {
  const pts = segments.flat();
  if (pts.length < 2) return;
  const lats = pts.map(p => p.latitude), lngs = pts.map(p => p.longitude);
  const minLat = Math.min(...lats), maxLat = Math.max(...lats), minLng = Math.min(...lngs), maxLng = Math.max(...lngs);
  const latSpan = Math.max(maxLat - minLat, 1e-6), lngSpan = Math.max(maxLng - minLng, 1e-6);
  const pad = 24;
  const scale = Math.min((el.width - pad * 2) / lngSpan, (el.height - pad * 2) / latSpan);
  const offX = el.x + (el.width - lngSpan * scale) / 2, offY = el.y + (el.height - latSpan * scale) / 2;
  const xy = (p: { latitude: number; longitude: number }) => [offX + (p.longitude - minLng) * scale, offY + (maxLat - p.latitude) * scale] as const;
  ctx.strokeStyle = el.color; ctx.lineWidth = el.lineWidth ?? 6; ctx.lineJoin = 'round'; ctx.lineCap = 'round';
  ctx.shadowColor = el.color; ctx.shadowBlur = 12;
  for (const seg of segments) {
    if (seg.length < 2) continue;
    ctx.beginPath();
    seg.forEach((p, i) => { const [x, y] = xy(p); if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y); });
    ctx.stroke();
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
  };
}
