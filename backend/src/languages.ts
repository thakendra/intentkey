/** Languages offered for same-language rewrites. Quality is labelled beta in the app. */
export const REWRITE_LANGUAGES = ['en', 'es', 'fr', 'de', 'ne', 'hi', 'bn', 'ur'] as const;

/** Directed translation pairs available at launch. */
export const TRANSLATION_PAIRS: ReadonlyArray<readonly [string, string]> = [
  ['en', 'es'],
  ['es', 'en'],
];

/** Pairs that work but have not passed native-speaker evaluation; the app labels them as previews. */
export const PREVIEW_PAIRS: ReadonlyArray<readonly [string, string]> = [
  ['en', 'fr'],
  ['fr', 'en'],
  ['en', 'de'],
  ['de', 'en'],
  // South Asia wave 1 (see the Nepal product document): preview until native-speaker evaluation.
  ['en', 'ne'],
  ['ne', 'en'],
  ['en', 'hi'],
  ['hi', 'en'],
  ['ne', 'hi'],
  ['hi', 'ne'],
];

const ALL_PAIRS = [...TRANSLATION_PAIRS, ...PREVIEW_PAIRS];

export const LANGUAGE_NAMES: Record<string, string> = {
  en: 'English',
  es: 'Spanish',
  fr: 'French',
  de: 'German',
  ar: 'Arabic',
  ja: 'Japanese',
  ne: 'Nepali',
  hi: 'Hindi',
  bn: 'Bengali',
  ur: 'Urdu',
};

export function supportsRewrite(language: string): boolean {
  return (REWRITE_LANGUAGES as readonly string[]).includes(language);
}

export function supportsPair(source: string, target: string): boolean {
  return ALL_PAIRS.some(([s, t]) => s === source && t === target);
}

export function targetsFor(source: string): string[] {
  return ALL_PAIRS.filter(([s]) => s === source).map(([, t]) => t);
}

export function isTranslationTarget(target: string): boolean {
  return ALL_PAIRS.some(([, t]) => t === target);
}
