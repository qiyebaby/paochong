import type { Activity } from '../../types/activity';

/**
 * 赛事徽章文案，如「横琴马拉松·半程」。
 * 优先 shortName；否则从全名推导：去掉年份与冠名赞助，只留地名+马拉松
 * （「2026横琴人寿保险横琴马拉松」→「横琴马拉松」，「2026漳州半程马拉松」→「漳州半程马拉松」）。
 * 推导不准时管理端填 short_name 即可覆盖。
 */
export function raceDisplayName(name?: string | null, shortName?: string | null): string {
    if (shortName && shortName.trim()) return shortName.trim();
    if (!name) return '';
    const stripped = name.trim().replace(/^\d{4}\s*年?\s*/, '');
    if (stripped.length <= 9) return stripped;
    const half = stripped.indexOf('半程马拉松');
    if (half >= 2) return stripped.slice(half - 2);
    const full = stripped.indexOf('马拉松');
    if (full >= 2) return stripped.slice(full - 2);
    return stripped;
}

export function raceBadgeLabel(activity: Activity): string {
    if (activity.raceEventId == null || !activity.raceCategory) return '';
    const name = raceDisplayName(activity.raceName, activity.raceShortName);
    return name ? name + '·' + activity.raceCategory : activity.raceCategory;
}
