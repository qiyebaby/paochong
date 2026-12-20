import { defineStore } from 'pinia';
import { computed, ref, watch } from 'vue';
import { useThemeStore } from './theme';
import { blendColor, contrastingColor, foreground, isHexColor, onAccent } from '../styles/colors';

type Mode = 'light' | 'dark';
export type AppearanceColor = 'primary' | 'routeColor' | 'background' | 'surface';
const defaults = () => ({
  primary: '#2288f6', routeColor: '#2288f6', routeWidth: 3,
  background: { light: '#f3f6fb', dark: '#000000' },
  surface: { light: '#ffffff', dark: '#141414' },
  radius: 12, tinted: true, darkPaletteVersion: 1,
});

export const useAppearanceStore = defineStore('appearance', () => {
  const theme = useThemeStore();
  const settings = ref(defaults());
  try {
    const saved = JSON.parse(localStorage.getItem('paochong-appearance-v1') ?? '{}');
    if (isHexColor(saved.primary)) settings.value.primary = saved.primary.toLowerCase();
    if (isHexColor(saved.routeColor)) settings.value.routeColor = saved.routeColor.toLowerCase();
    if ([2, 3, 4, 5, 6].includes(saved.routeWidth)) settings.value.routeWidth = saved.routeWidth;
    for (const mode of ['light', 'dark'] as Mode[]) {
      if (mode === 'dark' && saved.darkPaletteVersion !== 1) continue;
      if (isHexColor(saved.background?.[mode])) settings.value.background[mode] = saved.background[mode].toLowerCase();
      if (isHexColor(saved.surface?.[mode])) settings.value.surface[mode] = saved.surface[mode].toLowerCase();
    }
    if ([6, 8, 10, 12, 16].includes(saved.radius)) settings.value.radius = saved.radius;
    if (typeof saved.tinted === 'boolean') settings.value.tinted = saved.tinted;
  } catch { /* Invalid or unavailable storage keeps the defaults. */ }

  const mode = computed(() => theme.theme);
  const background = computed(() => settings.value.background[mode.value]);
  const surface = computed(() => settings.value.surface[mode.value]);
  const text = computed(() => foreground(surface.value));
  const muted = computed(() => contrastingColor(blendColor(text.value, surface.value, .72), surface.value));
  const placeholder = computed(() => contrastingColor(blendColor(text.value, surface.value, .62), surface.value));
  const border = computed(() => blendColor(text.value, surface.value, .15));
  const primaryInk = computed(() => contrastingColor(settings.value.primary, surface.value));
  const primarySoft = computed(() => blendColor(settings.value.primary, surface.value, .11));
  const selectedInk = computed(() => contrastingColor(settings.value.primary, primarySoft.value));
  const buttonText = computed(() => onAccent(settings.value.primary));
  const paceInk = computed(() => contrastingColor('#476e5a', surface.value));
  const routeInk = computed(() => contrastingColor(settings.value.routeColor, surface.value, 3));

  function apply() {
    const root = document.documentElement;
    const pageText = foreground(background.value);
    for (const [name, value] of Object.entries({
      '--bg': background.value, '--surface': surface.value,
      '--soft': blendColor(text.value, surface.value, .025),
      '--text': text.value, '--muted': muted.value, '--placeholder': placeholder.value,
      '--border': border.value, '--blue': primaryInk.value, '--accent': settings.value.primary,
      '--blue-text': selectedInk.value, '--blue-soft': primarySoft.value, '--on-accent': buttonText.value,
      '--pace': paceInk.value, '--route': routeInk.value, '--route-width': String(settings.value.routeWidth),
      '--page-text': pageText,
      '--page-muted': contrastingColor(blendColor(pageText, background.value, .72), background.value),
      '--radius': settings.value.radius + 'px',
    })) root.style.setProperty(name, value);
    root.dataset.cardTone = settings.value.tinted ? 'tinted' : 'plain';
    try { localStorage.setItem('paochong-appearance-v1', JSON.stringify(settings.value)); }
    catch { /* In-memory settings still work. */ }
  }

  watch([settings, () => theme.theme], apply, { deep: true, immediate: true });
  function color(kind: AppearanceColor, value: string) {
    if (!isHexColor(value)) return;
    if (kind === 'primary' || kind === 'routeColor') settings.value[kind] = value.toLowerCase();
    else settings.value[kind][mode.value] = value.toLowerCase();
  }
  function reset() { settings.value = defaults(); }
  return { settings, mode, background, surface, text, muted, placeholder, border, primaryInk, buttonText, paceInk, routeInk, color, reset };
});
