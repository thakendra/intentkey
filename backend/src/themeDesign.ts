import { randomBytes } from 'node:crypto';
import { ThemeSpecSchema, type ThemeDesign, type ThemeSpec } from './schema.js';

/** The same thresholds the app enforces before it applies any theme (WCAG AA for key labels). */
const MIN_LABEL_CONTRAST = 4.5;
const MIN_HINT_CONTRAST = 3;
const CATEGORIES: ThemeSpec['category'][] = ['minimal', 'dark', 'amoled', 'neon', 'nature', 'gradient', 'glass', 'productivity', 'gaming'];

/**
 * Turns a model's theme design into a valid ThemeSpec. Colors the model got wrong are replaced, and
 * text colors are adjusted until labels, hints and accent text are readable on their keys.
 */
export function buildTheme(design: ThemeDesign, description: string): ThemeSpec {
  const fallbackKey = design.dark ? '#2A2A2E' : '#FFFFFF';
  const key = hex(design.key, fallbackKey);
  const special = hex(design.specialKey, key);
  const background = (design.background ?? []).map((c) => hex(c, '')).filter(Boolean).slice(0, 3);
  const accent = hex(design.accent, '#4F46E5');
  const label = readable(hex(design.label, '#000000'), [key, special], MIN_LABEL_CONTRAST);
  const hint = readable(hex(design.hint, label), [key], MIN_HINT_CONTRAST, label);
  const spec: ThemeSpec = {
    schema: 1,
    id: `ai-${slug(design.name || description)}-${randomBytes(3).toString('hex')}`,
    version: 1,
    name: (design.name || 'My theme').trim().slice(0, 40),
    creator: 'IntentKey AI',
    category: CATEGORIES.includes(design.category) ? design.category : design.dark ? 'dark' : 'minimal',
    description: (design.description || description).trim().slice(0, 400),
    dark: Boolean(design.dark),
    colors: {
      background: background.length ? background : [design.dark ? '#111114' : '#E9EAEE'],
      key,
      keyPressed: hex(design.keyPressed, key),
      specialKey: special,
      specialKeyPressed: hex(design.specialKeyPressed, special),
      label,
      hint,
      accent,
      onAccent: readable(hex(design.onAccent, '#FFFFFF'), [accent], MIN_LABEL_CONTRAST),
      ...(hex(design.keyBorder, '') ? { keyBorder: hex(design.keyBorder, '') } : {}),
    },
    shape: { cornerRadius: clamp(design.cornerRadius, 0, 20, 8), borderWidth: clamp(design.borderWidth, 0, 3, 0), shadow: 1 },
    typography: { weight: ['regular', 'medium', 'bold'].includes(design.weight) ? design.weight : 'regular' },
  };
  return ThemeSpecSchema.parse(spec);
}

/** Keeps [color] when it reads well on every background; otherwise the best of near-black and white. */
export function readable(color: string, backgrounds: string[], min: number, fallback?: string): string {
  const ok = (c: string) => backgrounds.every((b) => contrast(c, b) >= min);
  if (ok(color)) return color;
  if (fallback && ok(fallback)) return fallback;
  const candidates = ['#FFFFFF', '#111111', '#000000'];
  return candidates.find(ok) ?? candidates.reduce((best, c) => (Math.min(...backgrounds.map((b) => contrast(c, b))) > Math.min(...backgrounds.map((b) => contrast(best, b))) ? c : best));
}

/** WCAG contrast ratio between two #RRGGBB colors. */
export function contrast(a: string, b: string): number {
  const [la, lb] = [luminance(a), luminance(b)];
  return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
}

function luminance(color: string): number {
  const value = parseInt(color.slice(1, 7), 16);
  const channel = (shift: number) => {
    const c = ((value >> shift) & 0xff) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0);
}

/** Opaque #RRGGBB only: generated themes don't use transparency, which the contrast check can't judge. */
function hex(value: string | undefined, fallback: string): string {
  const v = (value ?? '').trim();
  if (/^#[0-9A-Fa-f]{6}$/.test(v)) return v.toUpperCase();
  if (/^#[0-9A-Fa-f]{8}$/.test(v)) return ('#' + v.slice(3)).toUpperCase();
  return fallback;
}

function clamp(value: number, min: number, max: number, fallback: number): number {
  return Number.isFinite(value) ? Math.min(max, Math.max(min, Math.round(value))) : fallback;
}

function slug(text: string): string {
  const s = text.toLowerCase().normalize('NFKD').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 24).replace(/-+$/, '');
  return s.length >= 2 ? s : 'theme';
}
