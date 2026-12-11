import { parsePrices, type Price } from './routing.js';

export interface Config {
  port: number;
  production: boolean;
  /**
   * "anthropic" calls Claude; "gemini" calls the Gemini API; "mock" returns deterministic local
   * edits for development and tests. Provider keys live only here, never in the app.
   */
  modelProvider: 'anthropic' | 'gemini' | 'mock';
  model: string;
  gemini: { apiKey: string; textModel: string; reasoningModel: string; imageModel: string; fallbackModel: string | null } | null;
  /** USD per million tokens (and per image) for cost estimates; see routing.ts. */
  prices: Record<string, Price>;
  /** Estimated AI spend allowed per install per day (USD); protects margins from heavy users. */
  freeDailyCostCap: number;
  plusDailyCostCap: number;
  /** Product metrics file (METRICS_FILE, default data/metrics.json); "none" keeps metrics in memory only. */
  metricsFile: string | null;
  /** Opens the operator metrics dashboard when set (at least 24 characters). */
  metricsAdminKey: string | null;
  /** Share of installs (0–100) offered IntentKey Pro, for testing pricing on a small cohort. */
  proOfferPercent: number;
  /** Offer variants: id → Play product id. Installs in the cohort are split evenly. */
  proOfferVariants: Array<{ id: string; productId: string }>;
  /** Generated images per install per day (images cost far more than text). */
  freeDailyImages: number;
  plusDailyImages: number;
  modelTimeoutMs: number;
  installTokenSecret: string;
  maxChars: number;
  freeDailyActions: number;
  plusDailyActions: number;
  installsPerIpPerHour: number;
  trustProxy: boolean;
  googlePlay: { packageName: string; serviceAccountJson: string } | null;
  plusProductIds: string[];
  /** Enables POST /v1/admin/orgs when set. Keep it out of client builds. */
  adminBootstrapKey: string | null;
  /** Hex P-256 private key for Zero-Trace sealing; generated per process when unset. */
  zeroTracePrivateKey: string | null;
  packsDir: string;
  publicDir: string;
  themesDir: string;
}

function money(env: NodeJS.ProcessEnv, name: string, fallback: number): number {
  const raw = env[name];
  if (raw === undefined || raw === '') return fallback;
  const value = Number.parseFloat(raw);
  if (!Number.isFinite(value) || value < 0) throw new Error(`${name} must be a non-negative number`);
  return value;
}

function int(env: NodeJS.ProcessEnv, name: string, fallback: number): number {
  const raw = env[name];
  if (raw === undefined || raw === '') return fallback;
  const value = Number.parseInt(raw, 10);
  if (!Number.isFinite(value) || value < 0) throw new Error(`${name} must be a non-negative integer`);
  return value;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): Config {
  const production = env.NODE_ENV === 'production';
  const secret = env.INSTALL_TOKEN_SECRET ?? '';
  if (production && secret.length < 32) {
    throw new Error('INSTALL_TOKEN_SECRET must be set to at least 32 characters in production');
  }
  const provider = (env.MODEL_PROVIDER ?? 'anthropic') as Config['modelProvider'];
  if (provider !== 'anthropic' && provider !== 'gemini' && provider !== 'mock') throw new Error('MODEL_PROVIDER must be anthropic, gemini or mock');
  const geminiKey = env.GEMINI_API_KEY ?? '';
  if (provider === 'gemini' && !geminiKey) throw new Error('GEMINI_API_KEY must be set when MODEL_PROVIDER=gemini');
  if (production && provider === 'mock') throw new Error('MODEL_PROVIDER=mock is not allowed in production');

  const playPackage = env.GOOGLE_PLAY_PACKAGE_NAME;
  const playCredentials = env.GOOGLE_SERVICE_ACCOUNT_JSON;
  return {
    port: int(env, 'PORT', 8787),
    production,
    modelProvider: provider,
    model: provider === 'gemini' ? env.GEMINI_TEXT_MODEL || 'gemini-3.1-flash-lite' : env.ANTHROPIC_MODEL || 'claude-opus-5-5',
    gemini: geminiKey
      ? {
          apiKey: geminiKey,
          // Fast tier: the quickest model on measured Smart Reply latency (Oct 2026, free tier).
          textModel: env.GEMINI_TEXT_MODEL || 'gemini-3.1-flash-lite',
          // Reasoning tier: study help, long documents.
          reasoningModel: env.GEMINI_REASONING_MODEL || 'gemini-3.5-flash',
          imageModel: env.GEMINI_IMAGE_MODEL || 'gemini-3.1-flash-image',
          // Tried once when the fast model is overloaded; "none" turns fallback off.
          fallbackModel: env.GEMINI_FALLBACK_MODEL === 'none' ? null : env.GEMINI_FALLBACK_MODEL || 'gemini-3.5-flash-lite',
        }
      : null,
    prices: parsePrices(env.MODEL_PRICES),
    freeDailyCostCap: money(env, 'FREE_DAILY_COST_CAP_USD', 0.05),
    plusDailyCostCap: money(env, 'PLUS_DAILY_COST_CAP_USD', 0.5),
    metricsFile: env.METRICS_FILE === '' || env.METRICS_FILE === 'none' ? null : env.METRICS_FILE || 'data/metrics.json',
    metricsAdminKey: env.METRICS_ADMIN_KEY && env.METRICS_ADMIN_KEY.length >= 24 ? env.METRICS_ADMIN_KEY : null,
    proOfferPercent: Math.min(100, int(env, 'PRO_OFFER_PERCENT', 0)),
    proOfferVariants: (env.PRO_OFFER_VARIANTS ?? 'A:intentkey_plus')
      .split(',')
      .map((v) => v.trim().split(':'))
      .filter((parts): parts is [string, string] => parts.length === 2 && parts[0]!.length > 0 && parts[1]!.length > 0)
      .map(([id, productId]) => ({ id, productId })),
    freeDailyImages: int(env, 'FREE_DAILY_IMAGES', 5),
    plusDailyImages: int(env, 'PLUS_DAILY_IMAGES', 50),
    modelTimeoutMs: int(env, 'MODEL_TIMEOUT_MS', 20_000),
    installTokenSecret: secret || 'development-only-secret-change-me-0000',
    maxChars: int(env, 'MAX_CHARS', 1500),
    freeDailyActions: int(env, 'FREE_DAILY_ACTIONS', 30),
    plusDailyActions: int(env, 'PLUS_DAILY_ACTIONS', 500),
    installsPerIpPerHour: int(env, 'INSTALLS_PER_IP_PER_HOUR', 20),
    trustProxy: env.TRUST_PROXY === 'true',
    googlePlay: playPackage && playCredentials ? { packageName: playPackage, serviceAccountJson: playCredentials } : null,
    plusProductIds: (env.PLUS_PRODUCT_IDS ?? 'intentkey_plus').split(',').map((s) => s.trim()).filter(Boolean),
    adminBootstrapKey: env.ADMIN_BOOTSTRAP_KEY && env.ADMIN_BOOTSTRAP_KEY.length >= 24 ? env.ADMIN_BOOTSTRAP_KEY : null,
    zeroTracePrivateKey: env.ZERO_TRACE_PRIVATE_KEY || null,
    packsDir: env.PACKS_DIR || 'packs',
    publicDir: env.PUBLIC_DIR || 'public',
    themesDir: env.THEMES_DIR || 'themes',
  };
}
