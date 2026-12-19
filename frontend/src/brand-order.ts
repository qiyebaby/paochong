// Unified brand display order everywhere brands are listed: 高驰、佳明、华为、小米,
// then manual entry and anything else.
export const BRAND_ORDER = ['COROS', 'GARMIN', 'HUAWEI', 'XIAOMI', 'MANUAL', 'FIT_FILE', 'LOCAL_IMPORT'] as const;

export function brandRank(code: string): number {
  const index = (BRAND_ORDER as readonly string[]).indexOf(code);
  return index < 0 ? BRAND_ORDER.length : index;
}

export function byBrandOrder<T>(codeOf: (item: T) => string): (a: T, b: T) => number {
  return (a, b) => brandRank(codeOf(a)) - brandRank(codeOf(b));
}
