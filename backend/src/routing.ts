/**
 * Model routing and unit economics. Every AI feature is served from a tier; each tier has a primary
 * model and an optional fallback used once when the primary is overloaded. Prices turn measured token
 * usage into an estimated cost per request, per install and per active user.
 */

export const FEATURES = [
  'fix', 'clarify', 'shorten', 'warmer', 'direct', 'formal', 'simplify', 'translate', 'clarity', 'tone', 'cleanup', 'transliterate',
  'reply', 'compose', 'ask', 'plan', 'research', 'study', 'image_ask', 'image_generate', 'theme',
] as const;
export type Feature = (typeof FEATURES)[number];

export type Tier = 'fast' | 'advanced' | 'vision' | 'image';

/** Short rewrites and chat go to the cheap fast tier; only study needs the reasoning model. */
export const FEATURE_TIERS: Record<Feature, Tier> = {
  fix: 'fast', clarify: 'fast', shorten: 'fast', warmer: 'fast', direct: 'fast', formal: 'fast', simplify: 'fast',
  translate: 'fast', clarity: 'fast', tone: 'fast', cleanup: 'fast', transliterate: 'fast',
  reply: 'fast', compose: 'fast', ask: 'fast', plan: 'fast', research: 'fast', theme: 'fast',
  study: 'advanced', image_ask: 'vision', image_generate: 'image',
};

/** USD per million tokens, plus a flat price per generated image. */
export interface Price {
  input: number;
  output: number;
  perImage?: number;
}

/**
 * Estimates for planning, not invoices: set MODEL_PRICES to your provider's current list prices
 * (JSON object keyed by model id). Unknown models are priced like the fast tier.
 */
export const DEFAULT_PRICES: Record<string, Price> = {
  'gemini-3.1-flash-lite': { input: 0.1, output: 0.4 },
  'gemini-3.5-flash-lite': { input: 0.1, output: 0.4 },
  'gemini-3.5-flash': { input: 0.3, output: 2.5 },
  'gemini-3.1-flash-image': { input: 0.3, output: 2.5, perImage: 0.039 },
  'claude-opus-5-5': { input: 5, output: 25 },
};
const FALLBACK_PRICE: Price = { input: 0.1, output: 0.4 };

export interface Usage {
  inputTokens: number;
  outputTokens: number;
  images: number;
}

export function costOf(model: string, usage: Usage, prices: Record<string, Price>): number {
  const price = prices[model] ?? FALLBACK_PRICE;
  return (usage.inputTokens * price.input + usage.outputTokens * price.output) / 1_000_000 + usage.images * (price.perImage ?? 0);
}

export function parsePrices(raw: string | undefined): Record<string, Price> {
  if (!raw) return DEFAULT_PRICES;
  try {
    const parsed = JSON.parse(raw) as Record<string, Price>;
    return { ...DEFAULT_PRICES, ...parsed };
  } catch {
    throw new Error('MODEL_PRICES must be a JSON object like {"model-id":{"input":0.1,"output":0.4}}');
  }
}

/** The primary model first, then the fallback when it differs. */
export function chain(primary: string, fallback: string | null | undefined): string[] {
  return fallback && fallback !== primary ? [primary, fallback] : [primary];
}
