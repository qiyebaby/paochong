/**
 * 轨迹按配速着色：运动详情页与分享海报共用同一套。
 * 不是整条渐变：每段按该段配速落入 6 档色阶之一，相邻同色段合并绘制。
 * 色阶较快→较慢：蓝→青→绿→黄绿→黄→橙。
 */
export const PACE_ROUTE_COLORS = ['#2589ed', '#31b2dd', '#43bca6', '#80c876', '#d4c958', '#ed9a42'] as const;

/** 配速归一化区间：全部有效配速的 10%~90% 分位（与运动详情一致）。 */
export function paceRouteRange(paces: number[]): { low: number; high: number } {
  const valid = paces.filter(v => v > 0 && v <= 3600).sort((a, b) => a - b);
  const low = valid[Math.floor(valid.length * 0.1)] ?? 0;
  const high = valid[Math.floor(valid.length * 0.9)] ?? low + 1;
  return { low, high };
}

/** 某段配速对应的色阶颜色（离散分档，不插值）。 */
export function paceRouteColor(paceSeconds: number, low: number, high: number): string {
  const idx = Math.max(0, Math.min(5, Math.floor((paceSeconds - low) / Math.max(1, high - low) * 5)));
  return PACE_ROUTE_COLORS[idx]!;
}
