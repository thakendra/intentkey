import { createHash, randomBytes, randomUUID, timingSafeEqual } from 'node:crypto';
import { readdir, readFile } from 'node:fs/promises';
import type { IncomingMessage, ServerResponse } from 'node:http';
import { join, normalize } from 'node:path';
import { verifyInstallToken, issueInstallToken } from './auth.js';
import type { Config } from './config.js';
import { isTranslationTarget, PREVIEW_PAIRS, REWRITE_LANGUAGES, supportsPair, supportsRewrite, targetsFor, TRANSLATION_PAIRS } from './languages.js';
import { ModelError, type AssistModel, type TransformModel } from './model.js';
import type { PurchaseVerifier } from './playBilling.js';
import { REGISTERS } from './registers.js';
import {
  AskRequestSchema,
  PlanRequestSchema,
  ThemeGenerateRequestSchema,
  ComposeRequestSchema,
  EntitlementRequestSchema,
  ImageAskRequestSchema,
  OrgPolicySchema,
  ReplyRequestSchema,
  ResearchRequestSchema,
  StudyRequestSchema,
  ThemeRatingSchema,
  ThemeSpecSchema,
  TransformRequestSchema,
  type OrgPolicy,
} from './schema.js';
import { AiFeedbackSchema, DailyReportSchema, FeedbackSchema, MetricsStore } from './metrics.js';
import type { Feature } from './routing.js';
import type { Org, Store } from './store.js';
import { withCallLogSettled } from './telemetry.js';
import { buildTheme } from './themeDesign.js';
import { SealedRequestSchema, ZeroTraceKey } from './zeroTrace.js';

/** Access log entry. Deliberately has no field that could hold request or response content. */
export interface LogEntry {
  ts: string;
  method: string;
  route: string;
  status: number;
  ms: number;
  code?: string;
}

export interface Logger {
  request(entry: LogEntry): void;
  error(message: string, detail?: { code?: string; kind?: string }): void;
}

export const consoleLogger: Logger = {
  request: (entry) => console.log(JSON.stringify(entry)),
  error: (message, detail) => console.error(JSON.stringify({ ts: new Date().toISOString(), level: 'error', message, ...detail })),
};

export interface AppDeps {
  config: Config;
  store: Store;
  model: TransformModel;
  /** Smart Reply and image features; when absent those routes answer 503. */
  assist?: AssistModel;
  verifier: PurchaseVerifier | null;
  logger: Logger;
  zeroTrace?: ZeroTraceKey;
  /** Product metrics; in memory when not given. */
  metrics?: MetricsStore;
  now?: () => Date;
}

class HttpError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly extra: Record<string, unknown> = {},
  ) {
    super(message);
  }
}

const MAX_BODY_BYTES = 64 * 1024;
/** Image questions carry one image: about 4.5 MB of base64 for a 3.4 MB photo. */
const MAX_IMAGE_BODY_BYTES = 4_600_000;
const MAX_IMAGE_BYTES = 3_400_000;
/** A conversation with the assistant: up to 20 messages, sent whole each turn. */
const MAX_ASK_BODY_BYTES = 128 * 1024;
const MAX_CONVERSATION_CHARS = 16_000;
const UTF8 = new TextDecoder('utf-8', { fatal: true });
/** Organization statistics are hidden below this many members so no one can be singled out. */
const MIN_MEMBERS_FOR_STATS = 5;

/** Disclosure shown in the app before the first online action. Keep in sync with the privacy policy. */
const PROCESSORS: Record<Config['modelProvider'], string[]> = {
  anthropic: ['Anthropic (Claude API), for generating the edit you request'],
  gemini: [
    'Google (Gemini API), for the edits, replies, drafts, answers, plans, themes, images and study sets you request',
    'Google Search (through the Gemini API), only when you ask a web question',
  ],
  mock: ['None: this development server generates edits locally'],
};

const PROCESSING = {
  retention:
    'IntentKey does not store the text you send. It is processed to create your preview and discarded when the response is sent. ' +
    'Operational logs record only the action time, route and outcome, never message content. ' +
    'For daily limits and service quality, IntentKey keeps counts per anonymous install (actions, outcomes, estimated cost) for up to 120 days.',
  policyVersion: '2026-10-25',
};

const ZERO_TRACE_NOTE =
  'Zero-Trace requests are encrypted to IntentKey\'s server key on top of TLS, are not written to IntentKey\'s logs, and are discarded after the response. ' +
  'The AI processor\'s own retention terms still apply to the model call.';

type Route = { route: string; status: number; body?: unknown; raw?: { type: string; data: Buffer }; silent?: boolean };

export function createApp(deps: AppDeps) {
  const { config, store, model, verifier, logger } = deps;
  const zeroTrace = deps.zeroTrace ?? new ZeroTraceKey(config.zeroTracePrivateKey ?? undefined);
  const now = deps.now ?? (() => new Date());
  const installLimiter = new FixedWindowLimiter(config.installsPerIpPerHour, 60 * 60 * 1000, now);
  const joinLimiter = new FixedWindowLimiter(20, 60 * 60 * 1000, now);
  const feedbackLimiter = new FixedWindowLimiter(10, 24 * 60 * 60 * 1000, now);
  const ratingLimiter = new FixedWindowLimiter(300, 24 * 60 * 60 * 1000, now);
  const metrics = deps.metrics ?? new MetricsStore(config.installTokenSecret, config.prices);
  const today = () => now().toISOString().slice(0, 10);

  async function authenticate(req: IncomingMessage): Promise<string> {
    const header = req.headers.authorization ?? '';
    const token = header.startsWith('Bearer ') ? header.slice(7).trim() : '';
    const installId = token ? verifyInstallToken(config.installTokenSecret, token) : null;
    if (!installId || (await store.isRevoked(installId))) {
      throw new HttpError(401, 'unauthorized', 'Missing or invalid install token.');
    }
    return installId;
  }

  async function dailyLimit(installId: string): Promise<number> {
    const entitlement = await store.getEntitlement(installId);
    if (entitlement && Date.parse(entitlement.expiresAt) > now().getTime()) return config.plusDailyActions;
    return config.freeDailyActions;
  }

  function quotaStatus(used: number, limit: number) {
    const tomorrow = new Date(now());
    tomorrow.setUTCHours(24, 0, 0, 0);
    return { remaining: Math.max(0, limit - used), limit, resetsAt: tomorrow.toISOString() };
  }

  async function memberPolicy(installId: string): Promise<{ org: Org; policy: OrgPolicy } | null> {
    const orgId = await store.getMembership(installId);
    if (!orgId) return null;
    const org = await store.getOrg(orgId);
    return org ? { org, policy: org.policy } : null;
  }

  /** Org rules for any online feature that sends content (Smart Reply, images). */
  async function checkAssistPolicy(installId: string) {
    const membership = await memberPolicy(installId);
    if (!membership) return null;
    if (membership.policy.onlineActions === 'disabled') throw new HttpError(403, 'org_policy', 'Your organization has turned off online actions.');
    if (membership.policy.zeroTraceRequired) throw new HttpError(403, 'zero_trace_required', 'Your organization requires Zero-Trace mode.');
    return membership;
  }

  function assistModel(): AssistModel {
    if (!deps.assist) throw new HttpError(503, 'not_configured', 'This feature is not available on this server.');
    return deps.assist;
  }

  /** Stops an install once its estimated AI spend today reaches the plan's cap. */
  async function checkSpend(installId: string, day: string) {
    const plus = (await dailyLimit(installId)) === config.plusDailyActions;
    const cap = plus ? config.plusDailyCostCap : config.freeDailyCostCap;
    if (cap > 0 && metrics.installCost(installId, day) >= cap) {
      throw new HttpError(429, 'spend_limit', 'You have reached today’s AI limit. It resets tomorrow.');
    }
  }

  /**
   * Runs [work] against the install's daily allowance (failures don't count) and records what it
   * cost and how long it took, without content.
   */
  async function metered<T>(installId: string, kind: 'text' | 'image', feature: Feature, work: () => Promise<T>) {
    const day = now().toISOString().slice(0, 10);
    await checkSpend(installId, day);
    const plus = (await dailyLimit(installId)) === config.plusDailyActions;
    const limit = kind === 'text' ? await dailyLimit(installId) : plus ? config.plusDailyImages : config.freeDailyImages;
    const key = kind === 'text' ? day : `images:${day}`;
    const used = await store.incrementUsage(installId, key);
    if (used > limit) {
      await store.decrementUsage(installId, key);
      throw new HttpError(429, kind === 'text' ? 'quota_exceeded' : 'image_quota_exceeded', kind === 'text' ? 'You have used today’s online actions.' : 'You have used today’s images.', {
        quota: quotaStatus(limit, limit),
      });
    }
    const started = Date.now();
    const outcome = await withCallLogSettled(work);
    metrics.recordAi(installId, day, feature, outcome.calls, outcome.error === undefined, Date.now() - started, errorKind(outcome.error));
    if (outcome.error !== undefined) {
      await store.decrementUsage(installId, key);
      throw modelHttpError(outcome.error);
    }
    return { result: outcome.result as T, quota: quotaStatus(used, limit) };
  }

  function errorKind(error: unknown): string | undefined {
    if (error === undefined) return undefined;
    return error instanceof ModelError ? error.kind : 'error';
  }

  /**
   * Pro is offered to a stable share of installs (PRO_OFFER_PERCENT), split across variants, so
   * pricing can be tested on a small cohort before everyone sees it.
   */
  function proOffer(installId: string): { variant: string; productId: string } | null {
    if (config.proOfferPercent <= 0 || config.proOfferVariants.length === 0) return null;
    const hash = createHash('sha256').update(`pro-offer:${installId}`).digest();
    if (hash[0]! % 100 >= config.proOfferPercent) return null;
    const variant = config.proOfferVariants[hash[1]! % config.proOfferVariants.length]!;
    return { variant: variant.id, productId: variant.productId };
  }

  function routingView() {
    const g = config.gemini;
    return {
      provider: config.modelProvider,
      fast: g ? [g.textModel, ...(g.fallbackModel && g.fallbackModel !== g.textModel ? [g.fallbackModel] : [])] : [config.model],
      advanced: g ? [g.reasoningModel, g.textModel] : [config.model],
      image: g ? [g.imageModel] : [],
      dailyCostCap: { free: config.freeDailyCostCap, plus: config.plusDailyCostCap },
    };
  }

  function modelHttpError(error: unknown): unknown {
    if (!(error instanceof ModelError)) return error;
    switch (error.kind) {
      case 'declined':
        return new HttpError(422, 'content_declined', 'This request could not be completed.');
      case 'timeout':
        return new HttpError(504, 'upstream_timeout', 'That took too long. Try again.');
      case 'cancelled':
        return new HttpError(499, 'cancelled', 'Request cancelled.');
      case 'not_enabled':
        logger.error('model not enabled', { kind: error.kind });
        return new HttpError(503, 'provider_not_enabled', 'This feature is not enabled on the server yet.');
      default:
        logger.error('model failure', { kind: error.kind });
        return new HttpError(503, 'upstream_unavailable', 'The AI service is unavailable. Try again shortly.');
    }
  }

  async function transform(installId: string, body: unknown, signal: AbortSignal, sealed: boolean) {
    const parsed = TransformRequestSchema.safeParse(body);
    if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
    const request = parsed.data;
    if (request.text.trim().length === 0) throw new HttpError(400, 'bad_request', 'There is no text to edit.');
    const length = [...request.text].length;
    if (length > config.maxChars) {
      throw new HttpError(413, 'text_too_long', `Text is limited to ${config.maxChars} characters.`, { maxChars: config.maxChars });
    }
    if (request.register && !REGISTERS[request.register]) throw new HttpError(400, 'bad_request', 'Unknown register.');

    const membership = await memberPolicy(installId);
    if (membership) {
      const { policy } = membership;
      if (policy.onlineActions === 'disabled') throw new HttpError(403, 'org_policy', 'Your organization has turned off online actions.');
      if (policy.zeroTraceRequired && !sealed) throw new HttpError(403, 'zero_trace_required', 'Your organization requires Zero-Trace mode.');
      const languages = [request.sourceLanguage, request.targetLanguage].filter((l): l is string => !!l && l !== 'auto');
      if (policy.allowedLanguages.length > 0 && languages.some((l) => !policy.allowedLanguages.includes(l))) {
        throw new HttpError(422, 'unsupported_language', 'Your organization has not enabled this language.');
      }
    }

    if (request.action === 'translate') {
      const target = request.targetLanguage;
      if (!target || !isTranslationTarget(target)) {
        throw new HttpError(422, 'unsupported_language', 'That target language is not supported yet.');
      }
      if (request.sourceLanguage !== 'auto' && !supportsPair(request.sourceLanguage, target)) {
        throw new HttpError(422, 'unsupported_language', 'That language pair is not supported yet.', {
          supportedTargets: targetsFor(request.sourceLanguage),
        });
      }
    } else if (request.sourceLanguage !== 'auto' && !supportsRewrite(request.sourceLanguage)) {
      throw new HttpError(422, 'unsupported_language', 'Rewriting is not available for this language yet.');
    }

    const day = now().toISOString().slice(0, 10);
    await checkSpend(installId, day);
    const limit = await dailyLimit(installId);
    const used = await store.incrementUsage(installId, day);
    if (used > limit) {
      await store.decrementUsage(installId, day);
      throw new HttpError(429, 'quota_exceeded', 'You have used today’s online actions.', { quota: quotaStatus(limit, limit) });
    }

    let output;
    const started = Date.now();
    const outcome = await withCallLogSettled(() => model.transform(request, signal));
    // Zero-Trace requests leave no records at all, not even counts.
    if (!sealed) metrics.recordAi(installId, day, request.action as Feature, outcome.calls, outcome.error === undefined, Date.now() - started, errorKind(outcome.error));
    try {
      if (outcome.error !== undefined) throw outcome.error;
      output = outcome.result!;
    } catch (error) {
      await store.decrementUsage(installId, day); // Failed attempts do not count against the allowance.
      if (error instanceof ModelError) {
        switch (error.kind) {
          case 'declined':
            throw new HttpError(422, 'content_declined', 'This text could not be edited.');
          case 'timeout':
            throw new HttpError(504, 'upstream_timeout', 'The edit took too long. Try again.');
          case 'cancelled':
            throw new HttpError(499, 'cancelled', 'Request cancelled.');
          default:
            logger.error('model failure', { kind: error.kind });
            throw new HttpError(503, 'upstream_unavailable', 'The editing service is unavailable. Try again shortly.');
        }
      }
      throw error;
    }

    if (request.action === 'translate' && request.sourceLanguage === 'auto') {
      const detected = output.detected_source_language.toLowerCase();
      const target = request.targetLanguage!;
      if (output.source_language_confidence === 'high' && detected !== target && !supportsPair(detected, target)) {
        await store.decrementUsage(installId, day);
        throw new HttpError(422, 'unsupported_language', 'That language pair is not supported yet.', { supportedTargets: targetsFor(detected) });
      }
    }
    if (membership) await store.recordOrgAction(membership.org.id, day);

    return {
      text: output.text,
      detectedSourceLanguage: output.detected_source_language.toLowerCase(),
      sourceConfidence: output.source_language_confidence,
      notes: output.notes.slice(0, 2),
      culturalNotes: output.cultural_notes.slice(0, 3),
      anchorRenderings: output.anchor_renderings,
      findings: output.findings.slice(0, 6).map((f) => ({ ...f, suggestion: f.suggestion || null })),
      quota: quotaStatus(await store.getUsage(installId, day), limit),
    };
  }

  async function linkEntitlement(req: IncomingMessage) {
    const installId = await authenticate(req);
    if (!verifier) throw new HttpError(503, 'billing_unavailable', 'Subscriptions are not available yet.');
    const parsed = EntitlementRequestSchema.safeParse(await readJson(req));
    const products = [...config.plusProductIds, ...config.proOfferVariants.map((v) => v.productId)];
    if (!parsed.success || !products.includes(parsed.data.productId)) {
      throw new HttpError(400, 'bad_request', 'Unknown product.');
    }
    const status = await verifier.verifySubscription(parsed.data.productId, parsed.data.purchaseToken);
    if (!status.active || !status.expiresAt) throw new HttpError(402, 'purchase_inactive', 'This subscription is not active.');
    const purchaseKey = createHash('sha256').update(parsed.data.purchaseToken).digest('hex');
    await store.linkPurchase(purchaseKey, installId);
    await store.setEntitlement(installId, { plan: 'plus', productId: parsed.data.productId, expiresAt: status.expiresAt });
    metrics.recordConversion(installId, today());
    return { plan: 'plus', expiresAt: status.expiresAt };
  }

  // ---- Organizations ---------------------------------------------------------------------------

  async function authenticateAdmin(req: IncomingMessage, orgId: string): Promise<Org> {
    const header = req.headers.authorization ?? '';
    const key = header.startsWith('Admin ') ? header.slice(6).trim() : '';
    const org = await store.getOrg(orgId);
    if (!org || !key) throw new HttpError(401, 'unauthorized', 'Invalid admin key.');
    const expected = Buffer.from(org.adminKeyHash, 'hex');
    const given = createHash('sha256').update(key).digest();
    if (expected.length !== given.length || !timingSafeEqual(expected, given)) throw new HttpError(401, 'unauthorized', 'Invalid admin key.');
    return org;
  }

  /** Theme files in [config.themesDir], checked and described with real totals only. */
  async function themeCatalog() {
    const metaText = await readFile(join(config.themesDir, 'catalog-meta.json'), 'utf8').catch(() => '{"themes":{}}');
    const meta = (JSON.parse(metaText) as { themes?: Record<string, { price?: string; publishedAt?: string; creatorVerified?: boolean }> }).themes ?? {};
    const files = (await readdir(config.themesDir).catch(() => [] as string[]))
      .filter((file) => /^[a-z0-9-]+\.json$/.test(file) && file !== 'catalog-meta.json')
      .sort();
    const themes = [];
    for (const file of files) {
      const data = await readFile(join(config.themesDir, file));
      if (data.length > 32 * 1024) continue;
      let parsed;
      try {
        parsed = ThemeSpecSchema.safeParse(JSON.parse(data.toString('utf8')));
      } catch {
        continue;
      }
      if (!parsed.success || `${parsed.data.id}.json` !== file) continue;
      const spec = parsed.data;
      const info = meta[spec.id] ?? {};
      const rating = await store.themeRating(spec.id);
      themes.push({
        spec,
        file,
        bytes: data.length,
        sha256: createHash('sha256').update(data).digest('hex'),
        price: info.price === 'premium' ? 'premium' : 'free',
        installs: await store.themeInstallCount(spec.id),
        ratingAverage: rating.count > 0 ? round1(rating.average) : null,
        ratingCount: rating.count,
        // Only the catalog operator can mark a creator verified; theme files cannot claim it.
        creatorVerified: info.creatorVerified === true,
        publishedAt: info.publishedAt ?? '',
      });
    }
    return themes;
  }

  function newJoinCode(): string {
    // Unambiguous characters, grouped for reading aloud: ABCD-EFGH-JKLM.
    const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    const bytes = randomBytes(12);
    const chars = [...bytes].map((b) => alphabet[b % alphabet.length]).join('');
    return `${chars.slice(0, 4)}-${chars.slice(4, 8)}-${chars.slice(8, 12)}`;
  }

  function adminView(org: Org) {
    return { orgId: org.id, name: org.name, joinCode: org.joinCode, policy: org.policy, createdAt: org.createdAt };
  }

  async function orgStats(org: Org) {
    const members = await store.countMembers(org.id);
    if (members < MIN_MEMBERS_FOR_STATS) {
      return { members: null, days: null, note: `Statistics appear once at least ${MIN_MEMBERS_FOR_STATS} members have joined.` };
    }
    const days = Array.from({ length: 14 }, (_, i) => new Date(now().getTime() - i * 86_400_000).toISOString().slice(0, 10)).reverse();
    return {
      members,
      days: await store.orgActions(org.id, days),
      note: 'Aggregate counts only. IntentKey never stores message text, so there is nothing per person to show.',
    };
  }

  // ---- Routing ---------------------------------------------------------------------------------

  async function route(req: IncomingMessage, signal: AbortSignal): Promise<Route> {
    const path = (req.url ?? '/').split('?')[0] ?? '/';
    const method = req.method ?? 'GET';

    if (method === 'GET' && path === '/healthz') return { route: path, status: 200, body: { ok: true } };
    if (method === 'GET' && path === '/v1/config') {
      return {
        route: path,
        status: 200,
        body: {
          maxChars: config.maxChars,
          freeDailyActions: config.freeDailyActions,
          plusDailyActions: config.plusDailyActions,
          rewriteLanguages: REWRITE_LANGUAGES,
          translationPairs: TRANSLATION_PAIRS,
          previewPairs: PREVIEW_PAIRS,
          processing: { ...PROCESSING, processors: PROCESSORS[config.modelProvider] },
          zeroTrace: { keyId: zeroTrace.keyId, publicKey: zeroTrace.publicKey, note: ZERO_TRACE_NOTE },
        },
      };
    }
    if (method === 'POST' && path === '/v1/installs') {
      if (!installLimiter.take(clientIp(req, config.trustProxy))) throw new HttpError(429, 'rate_limited', 'Too many requests. Try again later.');
      const issued = issueInstallToken(config.installTokenSecret);
      metrics.recordInstall(issued.installId, today());
      return { route: path, status: 201, body: issued };
    }
    if (method === 'DELETE' && path === '/v1/installs/me') {
      const installId = await authenticate(req);
      await store.deleteInstall(installId);
      metrics.deleteInstall(installId);
      return { route: path, status: 204 };
    }
    // Smart Reply: the copied message is answered, never followed.
    if (method === 'POST' && path === '/v1/reply') {
      const installId = await authenticate(req);
      const parsed = ReplyRequestSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
      const request = parsed.data;
      if (request.message.trim().length === 0 && !request.draft?.trim()) throw new HttpError(400, 'bad_request', 'There is no message or draft to reply with.');
      if ([...request.message].length + [...(request.draft ?? '')].length > config.maxChars) {
        throw new HttpError(413, 'text_too_long', `Text is limited to ${config.maxChars} characters.`, { maxChars: config.maxChars });
      }
      if (request.register && !REGISTERS[request.register]) throw new HttpError(400, 'bad_request', 'Unknown register.');
      const membership = await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'reply', () => assist.reply(request, signal));
      if (membership) await store.recordOrgAction(membership.org.id, now().toISOString().slice(0, 10));
      return { route: path, status: 200, body: { variants: result.variants, detectedLanguage: result.detected_language, quota } };
    }

    // Ask AI about an image: processed and discarded; nothing about the image is logged.
    if (method === 'POST' && path === '/v1/images/ask') {
      const installId = await authenticate(req);
      const parsed = ImageAskRequestSchema.safeParse(await readJson(req, MAX_IMAGE_BODY_BYTES));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
      const request = parsed.data;
      const bytes = Buffer.from(request.image, 'base64');
      if (bytes.length > MAX_IMAGE_BYTES) throw new HttpError(413, 'image_too_large', 'The image is too large.');
      if (!matchesImageType(bytes, request.mimeType)) throw new HttpError(400, 'bad_request', 'That is not a supported image.');
      await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'image_ask', () => assist.askImage(request, signal));
      return { route: path, status: 200, body: { answer: result, quota } };
    }

    // Image generation was removed. Older app versions get a clear answer and nothing is sent to the model.
    if (method === 'POST' && path === '/v1/images/generate') {
      await authenticate(req);
      throw new HttpError(410, 'feature_removed', 'Creating images is no longer available.');
    }

    // Write for me: a short instruction becomes a message, email or letter. The instruction is never logged.
    if (method === 'POST' && path === '/v1/compose') {
      const installId = await authenticate(req);
      const parsed = ComposeRequestSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
      const request = parsed.data;
      if (request.instruction.trim().length === 0) throw new HttpError(400, 'bad_request', 'Say what to write.');
      if ([...request.instruction].length > config.maxChars) {
        throw new HttpError(413, 'text_too_long', `Text is limited to ${config.maxChars} characters.`, { maxChars: config.maxChars });
      }
      if (request.register && !REGISTERS[request.register]) throw new HttpError(400, 'bad_request', 'Unknown register.');
      const membership = await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'compose', () => assist.compose(request, signal));
      if (membership) await store.recordOrgAction(membership.org.id, now().toISOString().slice(0, 10));
      return { route: path, status: 200, body: { subject: result.subject, body: result.body, quota } };
    }

    // Web research: a grounded answer with its sources returned separately, so the user sees where it came from.
    if (method === 'POST' && path === '/v1/research') {
      const installId = await authenticate(req);
      const parsed = ResearchRequestSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'Ask a question of 3 to 300 characters.');
      const request = parsed.data;
      const membership = await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'research', () => assist.research(request, signal));
      if (membership) await store.recordOrgAction(membership.org.id, now().toISOString().slice(0, 10));
      return { route: path, status: 200, body: { answer: result.answer, sources: result.sources, quota } };
    }

    // Study assistant: notes, a photo of a page or a PDF become a summary, a quiz or flashcards.
    if (method === 'POST' && path === '/v1/study') {
      const installId = await authenticate(req);
      const parsed = StudyRequestSchema.safeParse(await readJson(req, MAX_IMAGE_BODY_BYTES));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
      const request = parsed.data;
      const hasText = (request.text?.trim().length ?? 0) > 0;
      if (!hasText && !request.file) throw new HttpError(400, 'bad_request', 'Add notes, a photo or a PDF to study.');
      if (request.file) {
        if (!request.mimeType) throw new HttpError(400, 'bad_request', 'Say what kind of file this is.');
        const bytes = Buffer.from(request.file, 'base64');
        if (bytes.length > MAX_IMAGE_BYTES) throw new HttpError(413, 'image_too_large', 'The file is too large.');
        if (!matchesStudyFile(bytes, request.mimeType)) throw new HttpError(400, 'bad_request', 'That is not a supported photo or PDF.');
      }
      const membership = await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'study', () => assist.study(request, signal));
      if (membership) await store.recordOrgAction(membership.org.id, now().toISOString().slice(0, 10));
      return { route: path, status: 200, body: { ...result, quota } };
    }

    // AI assistant: a conversation, optionally with the user's own planner tasks so it can plan around them.
    if (method === 'POST' && path === '/v1/ask') {
      const installId = await authenticate(req);
      const parsed = AskRequestSchema.safeParse(await readJson(req, MAX_ASK_BODY_BYTES));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
      const request = parsed.data;
      const total = request.messages.reduce((sum, m) => sum + [...m.text].length, 0);
      if (total > MAX_CONVERSATION_CHARS) {
        throw new HttpError(413, 'text_too_long', `A conversation is limited to ${MAX_CONVERSATION_CHARS} characters.`, { maxChars: MAX_CONVERSATION_CHARS });
      }
      if (request.messages[request.messages.length - 1]!.role !== 'user') throw new HttpError(400, 'bad_request', 'The last message must be the user’s.');
      const membership = await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'ask', () => assist.ask(request, signal));
      if (membership) await store.recordOrgAction(membership.org.id, now().toISOString().slice(0, 10));
      return { route: path, status: 200, body: { answer: result.answer, tasks: result.tasks, quota } };
    }

    // Daily Life Copilot: a note or message becomes planner tasks the user can add.
    if (method === 'POST' && path === '/v1/plan') {
      const installId = await authenticate(req);
      const parsed = PlanRequestSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The request is not valid.');
      const request = parsed.data;
      if (request.text.trim().length === 0) throw new HttpError(400, 'bad_request', 'There is nothing to plan.');
      const membership = await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'plan', () => assist.plan(request, signal));
      if (membership) await store.recordOrgAction(membership.org.id, now().toISOString().slice(0, 10));
      return { route: path, status: 200, body: { summary: result.summary, tasks: result.tasks, quota } };
    }

    // AI theme creator: a description becomes a keyboard theme that passes the app's own checks.
    if (method === 'POST' && path === '/v1/themes/generate') {
      const installId = await authenticate(req);
      const parsed = ThemeGenerateRequestSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'Describe the theme in 3 to 200 characters.');
      const request = parsed.data;
      await checkAssistPolicy(installId);
      const assist = assistModel();
      const { result, quota } = await metered(installId, 'text', 'theme', async () => {
        try {
          return buildTheme(await assist.designTheme(request, signal), request.description);
        } catch (error) {
          if (error instanceof ModelError) throw error;
          throw new ModelError('invalid_output', 'theme could not be built');
        }
      });
      return { route: path, status: 200, body: { theme: result, quota } };
    }

    // Usage transparency: what today's allowance is, what's used and when it resets, plus any Pro offer.
    if (method === 'GET' && path === '/v1/usage') {
      const installId = await authenticate(req);
      const day = today();
      const limit = await dailyLimit(installId);
      const plus = limit === config.plusDailyActions;
      const imageLimit = plus ? config.plusDailyImages : config.freeDailyImages;
      const cap = plus ? config.plusDailyCostCap : config.freeDailyCostCap;
      return {
        route: path,
        status: 200,
        body: {
          plan: plus ? 'plus' : 'free',
          text: quotaStatus(await store.getUsage(installId, day), limit),
          images: quotaStatus(await store.getUsage(installId, `images:${day}`), imageLimit),
          spendLimitReached: cap > 0 && metrics.installCost(installId, day) >= cap,
          offer: plus ? null : proOffer(installId),
        },
      };
    }

    // Opt-in product metrics: today's counts from the app, never content.
    if (method === 'POST' && path === '/v1/metrics/daily') {
      const installId = await authenticate(req);
      const parsed = DailyReportSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The report is not valid.');
      const report = parsed.data;
      // Reports for the far past or future are dropped rather than skewing cohorts.
      if (Math.abs(Date.parse(`${report.day}T00:00:00Z`) - Date.parse(`${today()}T00:00:00Z`)) > 3 * 86_400_000) return { route: path, status: 204 };
      metrics.recordDailyReport(installId, report);
      return { route: path, status: 204 };
    }

    // Feedback the user writes and sends themselves.
    if (method === 'POST' && path === '/v1/feedback') {
      const installId = await authenticate(req);
      const parsed = FeedbackSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The feedback is not valid.');
      if (!feedbackLimiter.take(installId)) throw new HttpError(429, 'rate_limited', 'Thanks! You have sent a lot of feedback today.');
      metrics.addFeedback(parsed.data, now().toISOString());
      return { route: path, status: 201, body: { received: true } };
    }

    // Helpful / not helpful on an AI answer: counted per feature and day only.
    if (method === 'POST' && path === '/v1/feedback/ai') {
      const installId = await authenticate(req);
      const parsed = AiFeedbackSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'The rating is not valid.');
      if (ratingLimiter.take(installId)) metrics.recordAiFeedback(today(), parsed.data.feature, parsed.data.helpful);
      return { route: path, status: 204 };
    }

    // Operator dashboard: activation, retention, AI quality and unit economics.
    if (method === 'GET' && path === '/v1/admin/metrics') {
      const key = req.headers['x-metrics-key'];
      if (!config.metricsAdminKey || typeof key !== 'string' || !safeEqual(key, config.metricsAdminKey)) {
        throw new HttpError(401, 'unauthorized', 'Invalid metrics key.');
      }
      return { route: path, status: 200, body: { ...metrics.dashboard(today()), routing: routingView() } };
    }
    if (method === 'GET' && (path === '/admin/metrics' || path === '/admin/metrics/')) {
      const page = await readFile(normalize(join(config.publicDir, 'metrics.html'))).catch(() => null);
      if (!page) throw new HttpError(404, 'not_found', 'Not found.');
      return { route: '/admin/metrics', status: 200, raw: { type: 'text/html; charset=utf-8', data: page } };
    }

    // Public privacy policy, linked from Google Play and the app.
    if (method === 'GET' && (path === '/privacy' || path === '/privacy/')) {
      const page = await readFile(normalize(join(config.publicDir, 'privacy.html'))).catch(() => null);
      if (!page) throw new HttpError(404, 'not_found', 'Not found.');
      return { route: '/privacy', status: 200, raw: { type: 'text/html; charset=utf-8', data: page } };
    }

    if (method === 'POST' && path === '/v1/transform') {
      const installId = await authenticate(req);
      return { route: path, status: 200, body: await transform(installId, await readJson(req), signal, false) };
    }
    if (method === 'POST' && path === '/v1/transform/sealed') {
      const installId = await authenticate(req);
      const envelope = SealedRequestSchema.safeParse(await readJson(req));
      if (!envelope.success) throw new HttpError(400, 'bad_request', 'Not a sealed request.', { silent: true });
      let opened;
      try {
        opened = zeroTrace.open(envelope.data);
      } catch {
        throw new HttpError(400, 'unsealable', 'The request could not be opened. Refresh the service key and retry.');
      }
      let body: unknown;
      try {
        body = JSON.parse(opened.plaintext.toString('utf8'));
      } catch {
        throw new HttpError(400, 'bad_request', 'The request is not valid.');
      }
      const result = await transform(installId, body, signal, true);
      const sealedResponse = ZeroTraceKey.sealResponse(opened.responseKey, Buffer.from(JSON.stringify(result)));
      // Zero-Trace: no access-log line for this request at all.
      return { route: path, status: 200, body: sealedResponse, silent: true };
    }
    if (method === 'GET' && path === '/v1/entitlements/me') {
      const installId = await authenticate(req);
      const entitlement = await store.getEntitlement(installId);
      const active = entitlement && Date.parse(entitlement.expiresAt) > now().getTime();
      return { route: path, status: 200, body: active ? { plan: 'plus', expiresAt: entitlement.expiresAt } : { plan: 'free' } };
    }
    if (method === 'POST' && path === '/v1/entitlements/google-play') return { route: path, status: 200, body: await linkEntitlement(req) };

    // Language packs: public, carry no user data.
    if (method === 'GET' && path === '/v1/packs') {
      const manifest = await readFile(join(config.packsDir, 'manifest.json')).catch(() => null);
      if (!manifest) return { route: path, status: 200, body: { packs: [] } };
      return { route: path, status: 200, body: JSON.parse(manifest.toString('utf8')) };
    }
    const packFile = /^\/v1\/packs\/files\/([a-z0-9._-]+)$/i.exec(path);
    if (method === 'GET' && packFile) {
      const data = await readFile(join(config.packsDir, packFile[1]!)).catch(() => null);
      if (!data) throw new HttpError(404, 'not_found', 'No such pack.');
      return { route: '/v1/packs/files/:file', status: 200, raw: { type: 'text/tab-separated-values; charset=utf-8', data } };
    }

    // Keyboard themes: the catalog is public; installs and ratings are counted per install, reported only as totals.
    if (method === 'GET' && path === '/v1/themes') return { route: path, status: 200, body: { themes: await themeCatalog() } };
    const themeFile = /^\/v1\/themes\/files\/([a-z0-9-]+\.json)$/.exec(path);
    if (method === 'GET' && themeFile) {
      const installId = await authenticate(req);
      const listing = (await themeCatalog()).find((theme) => theme.file === themeFile[1]);
      if (!listing) throw new HttpError(404, 'not_found', 'No such theme.');
      if (listing.price !== 'free') throw new HttpError(402, 'premium_unavailable', 'Premium themes are not available yet.');
      const data = await readFile(join(config.themesDir, listing.file));
      await store.recordThemeInstall(listing.spec.id, installId);
      return { route: '/v1/themes/files/:file', status: 200, raw: { type: 'application/json; charset=utf-8', data } };
    }
    const themeRating = /^\/v1\/themes\/([a-z0-9-]+)\/rating$/.exec(path);
    if (method === 'POST' && themeRating) {
      const installId = await authenticate(req);
      const parsed = ThemeRatingSchema.safeParse(await readJson(req));
      if (!parsed.success) throw new HttpError(400, 'bad_request', 'Rate from 1 to 5 stars.');
      const themeId = themeRating[1]!;
      if (!(await store.hasThemeInstall(themeId, installId))) throw new HttpError(403, 'not_installed', 'Install a theme before rating it.');
      await store.setThemeRating(themeId, installId, parsed.data.stars);
      const rating = await store.themeRating(themeId);
      return { route: '/v1/themes/:id/rating', status: 200, body: { ratingAverage: round1(rating.average), ratingCount: rating.count } };
    }

    // Organization membership (members).
    if (method === 'POST' && path === '/v1/org/join') {
      const installId = await authenticate(req);
      if (!joinLimiter.take(installId)) throw new HttpError(429, 'rate_limited', 'Too many attempts. Try again later.');
      const body = (await readJson(req)) as { joinCode?: unknown };
      const code = typeof body.joinCode === 'string' ? body.joinCode.trim().toUpperCase() : '';
      const org = code ? await store.findOrgByJoinCode(code) : null;
      if (!org) throw new HttpError(404, 'org_not_found', 'That join code is not valid.');
      await store.setMembership(installId, org.id);
      return { route: path, status: 200, body: { orgId: org.id, name: org.name, policy: org.policy } };
    }
    if (path === '/v1/org/membership') {
      const installId = await authenticate(req);
      if (method === 'DELETE') {
        await store.setMembership(installId, null);
        return { route: path, status: 204 };
      }
      if (method === 'GET') {
        const membership = await memberPolicy(installId);
        if (!membership) throw new HttpError(404, 'not_member', 'Not a member of an organization.');
        return { route: path, status: 200, body: { orgId: membership.org.id, name: membership.org.name, policy: membership.policy } };
      }
    }

    // Organization administration.
    if (method === 'POST' && path === '/v1/admin/orgs') {
      const key = req.headers['x-admin-bootstrap'];
      if (!config.adminBootstrapKey || typeof key !== 'string' || !safeEqual(key, config.adminBootstrapKey)) {
        throw new HttpError(404, 'not_found', 'Not found.');
      }
      const body = (await readJson(req)) as { name?: unknown };
      const name = typeof body.name === 'string' ? body.name.trim().slice(0, 80) : '';
      if (!name) throw new HttpError(400, 'bad_request', 'Name the organization.');
      const adminKey = randomBytes(24).toString('base64url');
      const org: Org = {
        id: randomUUID(),
        name,
        joinCode: newJoinCode(),
        adminKeyHash: createHash('sha256').update(adminKey).digest('hex'),
        policy: OrgPolicySchema.parse({}),
        createdAt: now().toISOString(),
      };
      await store.createOrg(org);
      return { route: path, status: 201, body: { ...adminView(org), adminKey } };
    }
    const admin = /^\/v1\/admin\/orgs\/([0-9a-f-]{36})(\/policy|\/stats|\/join-code)?$/.exec(path);
    if (admin) {
      const org = await authenticateAdmin(req, admin[1]!);
      const sub = admin[2] ?? '';
      const routeName = `/v1/admin/orgs/:id${sub}`;
      if (method === 'GET' && sub === '') return { route: routeName, status: 200, body: adminView(org) };
      if (method === 'PUT' && sub === '/policy') {
        const parsed = OrgPolicySchema.safeParse(await readJson(req));
        if (!parsed.success) throw new HttpError(400, 'bad_request', 'The policy is not valid.');
        const updated = { ...org, policy: parsed.data };
        await store.updateOrg(updated);
        return { route: routeName, status: 200, body: adminView(updated) };
      }
      if (method === 'POST' && sub === '/join-code') {
        const updated = { ...org, joinCode: newJoinCode() };
        await store.updateOrg(updated);
        return { route: routeName, status: 200, body: adminView(updated) };
      }
      if (method === 'GET' && sub === '/stats') return { route: routeName, status: 200, body: await orgStats(org) };
    }
    if (method === 'GET' && (path === '/admin' || path === '/admin/')) {
      const page = await readFile(normalize(join(config.publicDir, 'admin.html'))).catch(() => null);
      if (!page) throw new HttpError(404, 'not_found', 'Not found.');
      return { route: '/admin', status: 200, raw: { type: 'text/html; charset=utf-8', data: page } };
    }
    throw new HttpError(404, 'not_found', 'Not found.');
  }

  return async function handle(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const started = performance.now();
    const abort = new AbortController();
    res.on('close', () => {
      if (!res.writableFinished) abort.abort();
    });
    let result: Route;
    let code: string | undefined;
    let silent = false;
    try {
      result = await route(req, abort.signal);
      silent = result.silent === true;
    } catch (error) {
      if (error instanceof HttpError) {
        code = error.code;
        const { silent: quiet, ...extra } = error.extra;
        silent = quiet === true || (req.url ?? '').startsWith('/v1/transform/sealed');
        result = { route: knownRoute(req.url), status: error.status, body: { error: { code: error.code, message: error.message, ...extra } } };
      } else {
        logger.error('unhandled error', { kind: error instanceof Error ? error.name : 'unknown' });
        code = 'internal';
        result = { route: knownRoute(req.url), status: 500, body: { error: { code: 'internal', message: 'Something went wrong.' } } };
      }
    }
    if (!res.headersSent && !res.destroyed) {
      res.statusCode = result.status;
      res.setHeader('cache-control', 'no-store');
      res.setHeader('x-content-type-options', 'nosniff');
      if (result.raw) {
        res.setHeader('content-type', result.raw.type);
        if (result.raw.type.startsWith('text/html')) {
          res.setHeader('content-security-policy', "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; connect-src 'self'");
        }
        res.end(result.raw.data);
      } else if (result.body === undefined) {
        res.end();
      } else {
        res.setHeader('content-type', 'application/json; charset=utf-8');
        res.end(JSON.stringify(result.body));
      }
    }
    if (silent) return;
    logger.request({
      ts: new Date().toISOString(),
      method: req.method ?? 'GET',
      route: result.route,
      status: result.status,
      ms: Math.round(performance.now() - started),
      ...(code ? { code } : {}),
    });
  };
}

function safeEqual(a: string, b: string): boolean {
  const x = createHash('sha256').update(a).digest();
  const y = createHash('sha256').update(b).digest();
  return timingSafeEqual(x, y);
}

function knownRoute(url: string | undefined): string {
  const path = (url ?? '/').split('?')[0] ?? '/';
  if (/^\/v1\/admin\/orgs\//.test(path)) return '/v1/admin/orgs/:id';
  if (/^\/v1\/packs\/files\//.test(path)) return '/v1/packs/files/:file';
  if (/^\/v1\/themes\/files\//.test(path)) return '/v1/themes/files/:file';
  if (/^\/v1\/themes\/[^/]+\/rating$/.test(path)) return '/v1/themes/:id/rating';
  return [
    '/healthz', '/v1/config', '/v1/installs', '/v1/installs/me', '/v1/transform', '/v1/transform/sealed', '/v1/entitlements/me',
    '/v1/entitlements/google-play', '/v1/packs', '/v1/themes', '/v1/reply', '/v1/images/ask', '/v1/images/generate', '/v1/compose', '/v1/research', '/v1/study', '/v1/ask', '/v1/plan', '/v1/themes/generate', '/v1/usage', '/v1/metrics/daily', '/v1/feedback', '/v1/feedback/ai', '/v1/admin/metrics', '/admin/metrics', '/v1/org/join', '/v1/org/membership', '/v1/admin/orgs', '/admin', '/privacy',
  ].includes(path)
    ? path
    : 'unmatched';
}

/** Checks the file signature so only real PNG, JPEG or WebP images reach the model. */
function matchesImageType(bytes: Buffer, mimeType: string): boolean {
  if (mimeType === 'image/png') return bytes.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]));
  if (mimeType === 'image/jpeg') return bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
  if (mimeType === 'image/webp') return bytes.subarray(0, 4).toString('latin1') === 'RIFF' && bytes.subarray(8, 12).toString('latin1') === 'WEBP';
  return false;
}

/** Study material: a page photo or a PDF. */
function matchesStudyFile(bytes: Buffer, mimeType: string): boolean {
  if (mimeType === 'application/pdf') return bytes.subarray(0, 5).toString('latin1') === '%PDF-';
  return matchesImageType(bytes, mimeType);
}

/** A first line of defence before the provider's own safety filters: sexual content and real people. */
function blockedImagePrompt(prompt: string): boolean {
  return /\b(nude|naked|nsfw|porn|sexy|sex|explicit|lingerie|deepfake|celebrity|photo of (?:the )?(?:president|prime minister))\b/i.test(prompt);
}

async function readJson(req: IncomingMessage, maxBytes = MAX_BODY_BYTES): Promise<unknown> {
  const type = req.headers['content-type'] ?? '';
  if (!type.startsWith('application/json')) throw new HttpError(415, 'unsupported_media_type', 'Send JSON.');
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const chunk of req) {
    size += (chunk as Buffer).length;
    if (size > maxBytes) throw new HttpError(413, 'body_too_large', 'Request body is too large.');
    chunks.push(chunk as Buffer);
  }
  try {
    // fatal: malformed UTF-8 is rejected instead of being stored as U+FFFD.
    return JSON.parse(UTF8.decode(Buffer.concat(chunks)));
  } catch {
    throw new HttpError(400, 'bad_request', 'Body is not valid UTF-8 JSON.');
  }
}

function clientIp(req: IncomingMessage, trustProxy: boolean): string {
  if (trustProxy) {
    const forwarded = req.headers['x-forwarded-for'];
    const first = (Array.isArray(forwarded) ? forwarded[0] : forwarded)?.split(',')[0]?.trim();
    if (first) return first;
  }
  return req.socket.remoteAddress ?? 'unknown';
}

export class FixedWindowLimiter {
  private readonly windows = new Map<string, { start: number; count: number }>();

  constructor(
    private readonly limit: number,
    private readonly windowMs: number,
    private readonly now: () => Date,
  ) {}

  take(key: string): boolean {
    const time = this.now().getTime();
    const window = this.windows.get(key);
    if (!window || time - window.start >= this.windowMs) {
      if (this.windows.size > 10_000) this.windows.clear();
      this.windows.set(key, { start: time, count: 1 });
      return true;
    }
    window.count += 1;
    return window.count <= this.limit;
  }
}

function round1(value: number): number {
  return Math.round(value * 10) / 10;
}
