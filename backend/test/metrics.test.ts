import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync } from 'node:fs';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, before, describe, it } from 'node:test';
import { createApp } from '../src/app.js';
import { loadConfig } from '../src/config.js';
import { GeminiModel } from '../src/gemini.js';
import { addDays, MetricsStore, type DailyReport } from '../src/metrics.js';
import { MockAssistModel, MockModel } from '../src/model.js';
import { costOf, DEFAULT_PRICES } from '../src/routing.js';
import { ReplyRequestSchema } from '../src/schema.js';
import { MemoryStore } from '../src/store.js';
import { recordCall, withCallLogSettled } from '../src/telemetry.js';

const KEY = 'metrics-key-0123456789-abcdef';

function report(day: string, extra: Partial<DailyReport> = {}): DailyReport {
  return {
    day, appVersion: '1.2.0', keyboardEnabled: true, keyboardSelected: true, onboardingStep: 'done',
    appOpens: 1, keyboardSessions: 3, typingSessions: 2, aiActions: {}, offerShown: 0, offerTapped: 0, crashes: [], ...extra,
  };
}

describe('Metrics store', () => {
  it('computes onboarding, activation and day-N retention from keyboard typing, not app opens', () => {
    const m = new MetricsStore('salt', DEFAULT_PRICES);
    const d0 = '2026-09-01';
    m.recordInstall('a', d0);
    m.recordInstall('b', d0);
    m.recordInstall('c', d0);
    m.recordDailyReport('a', report(d0));
    m.recordDailyReport('a', report(addDays(d0, 1)));
    m.recordDailyReport('a', report(addDays(d0, 7)));
    // b only opened the app after day 0: not retained.
    m.recordDailyReport('b', report(d0, { onboardingStep: 'enable', keyboardSelected: false }));
    m.recordDailyReport('b', report(addDays(d0, 1), { onboardingStep: 'enable', keyboardSelected: false, typingSessions: 0, keyboardSessions: 0, appOpens: 4 }));
    const d = m.dashboard(addDays(d0, 30));
    assert.equal(d.installs, 3);
    assert.equal(d.reportingInstalls, 2);
    assert.deepEqual(d.retention.map((r) => [r.day, r.cohort, r.retained]), [[1, 2, 1], [7, 2, 1], [28, 2, 0]]);
    assert.equal(d.funnel.find((f) => f.step === 'done')!.installs, 1);
    assert.equal(d.activation.selected, 1);
    assert.equal(d.targets.find((t) => t.name === 'Onboarding completion')!.actual, 0.5);
  });

  it('prices AI calls, tracks spend per install and keeps only hashed ids on disk', () => {
    const file = join(mkdtempSync(join(tmpdir(), 'ik-metrics-')), 'metrics.json');
    const m = new MetricsStore('salt', DEFAULT_PRICES, file);
    const day = '2026-10-25';
    const call = { model: 'gemini-3.5-flash', inputTokens: 1_000_000, outputTokens: 0, images: 0, latencyMs: 900, ok: true };
    assert.equal(m.recordAi('install-123', day, 'ask', [call], true, 950), 0.3);
    m.recordAi('install-123', day, 'ask', [{ ...call, ok: false, inputTokens: 0 }, call], true, 2100);
    m.recordAiFeedback(day, 'ask', true);
    assert.equal(m.installCost('install-123', day), 0.6);
    const ask = m.dashboard(day).features.find((f) => f.feature === 'ask')!;
    assert.deepEqual([ask.calls, ask.successRate, ask.fallbacks, ask.helpful, ask.p90], [2, 1, 1, 1, 2100]);

    m.flush();
    const raw = readFileSync(file, 'utf8');
    assert.ok(!raw.includes('install-123'), 'install ids are hashed');
    assert.equal(new MetricsStore('salt', DEFAULT_PRICES, file).installCost('install-123', day), 0.6, 'metrics survive a restart');
  });

  it('counts crashes once even when the same day is reported again', () => {
    const m = new MetricsStore('salt', DEFAULT_PRICES);
    const crash = { signature: 'IllegalStateException @ ai.intentkey.ime.X.y:10', count: 2 };
    m.recordDailyReport('a', report('2026-10-25', { crashes: [crash] }));
    m.recordDailyReport('a', report('2026-10-25', { crashes: [{ ...crash, count: 3 }] }));
    assert.equal(m.dashboard('2026-10-25').crashes[0]!.count, 3);
  });

  it('estimates cost from tokens and images', () => {
    assert.equal(costOf('gemini-3.1-flash-image', { inputTokens: 0, outputTokens: 0, images: 2 }, DEFAULT_PRICES), 0.078);
    assert.equal(costOf('unknown-model', { inputTokens: 2_000_000, outputTokens: 1_000_000, images: 0 }, DEFAULT_PRICES), 0.6);
  });
});

describe('Metrics, usage and feedback routes', () => {
  let server: Server;
  let base: string;
  const day = new Date().toISOString().slice(0, 10);

  before(async () => {
    const config = loadConfig({
      MODEL_PROVIDER: 'mock', INSTALLS_PER_IP_PER_HOUR: '100', METRICS_ADMIN_KEY: KEY, PRO_OFFER_PERCENT: '100',
      PRO_OFFER_VARIANTS: 'A:intentkey_plus,B:intentkey_plus_b', FREE_DAILY_COST_CAP_USD: '0.5',
    });
    // An assistant whose replies cost $0.30 each (1M input tokens on the flash model).
    const assist = new (class extends MockAssistModel {
      override async reply(request: Parameters<MockAssistModel['reply']>[0]) {
        recordCall({ model: 'gemini-3.5-flash', inputTokens: 1_000_000, outputTokens: 0, images: 0, latencyMs: 10, ok: true });
        return super.reply(request);
      }
    })();
    const handler = createApp({ config, store: new MemoryStore(), model: new MockModel(), assist, verifier: null, logger: { request: () => {}, error: () => {} } });
    server = createServer((req, res) => void handler(req, res));
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
    base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  });
  after(() => new Promise<void>((resolve) => server.close(() => resolve())));

  const install = async () => ((await (await fetch(`${base}/v1/installs`, { method: 'POST' })).json()) as { token: string }).token;
  const send = (token: string, method: string, path: string, body?: unknown, headers: Record<string, string> = {}) =>
    fetch(`${base}${path}`, { method, headers: { 'content-type': 'application/json', authorization: `Bearer ${token}`, ...headers }, body: body === undefined ? undefined : JSON.stringify(body) });

  it('shows usage, limits and a stable Pro offer', async () => {
    const token = await install();
    const usage = (await (await send(token, 'GET', '/v1/usage')).json()) as { plan: string; text: { remaining: number; limit: number }; offer: { variant: string; productId: string } };
    assert.equal(usage.plan, 'free');
    assert.equal(usage.text.remaining, usage.text.limit);
    assert.ok(['A', 'B'].includes(usage.offer.variant));
    const again = (await (await send(token, 'GET', '/v1/usage')).json()) as { offer: { variant: string } };
    assert.equal(again.offer.variant, usage.offer.variant, 'the same install always sees the same variant');
  });

  it('stops an install at its daily spending cap and says so', async () => {
    const token = await install();
    assert.equal((await send(token, 'POST', '/v1/reply', { message: 'hi' })).status, 200);
    assert.equal((await send(token, 'POST', '/v1/reply', { message: 'hi' })).status, 200);
    const capped = await send(token, 'POST', '/v1/reply', { message: 'hi' });
    assert.equal(capped.status, 429);
    assert.equal(((await capped.json()) as { error: { code: string } }).error.code, 'spend_limit');
    assert.equal(((await (await send(token, 'GET', '/v1/usage')).json()) as { spendLimitReached: boolean }).spendLimitReached, true);
  });

  it('accepts content-free daily reports, feedback and ratings, and shows them only with the key', async () => {
    const token = await install();
    assert.equal((await send(token, 'POST', '/v1/metrics/daily', report(day, { aiActions: { reply: { ok: 2, failed: 0 } } }))).status, 204);
    assert.equal((await send(token, 'POST', '/v1/metrics/daily', { ...report(day), typedText: 'hello' })).status, 400, 'unknown fields, such as text, are refused');
    assert.equal((await send(token, 'POST', '/v1/feedback', { rating: 4, category: 'idea', message: 'Dark mode for the planner please' })).status, 201);
    assert.equal((await send(token, 'POST', '/v1/feedback/ai', { feature: 'reply', helpful: false })).status, 204);

    assert.equal((await fetch(`${base}/v1/admin/metrics`)).status, 401);
    const dash = (await (await fetch(`${base}/v1/admin/metrics`, { headers: { 'x-metrics-key': KEY } })).json()) as {
      reportingInstalls: number; feedback: Array<{ message: string }>; features: Array<{ feature: string; ratings: number }>; routing: { provider: string };
    };
    assert.ok(dash.reportingInstalls >= 1);
    assert.equal(dash.feedback[0]!.message, 'Dark mode for the planner please');
    assert.equal(dash.features.find((f) => f.feature === 'reply')!.ratings, 1);
    assert.equal(dash.routing.provider, 'mock');
  });
});

describe('Model routing', () => {
  it('falls back once when the fast model is overloaded and records both attempts with their tokens', async () => {
    const seen: string[] = [];
    const fetchImpl = (async (url: string | URL) => {
      seen.push(String(url));
      if (String(url).includes('primary')) return new Response('overloaded', { status: 503 });
      const body = { candidates: [{ content: { parts: [{ text: '{"variants":["Ok!"],"detected_language":"en"}' }] }, finishReason: 'STOP' }], usageMetadata: { promptTokenCount: 120, candidatesTokenCount: 30, thoughtsTokenCount: 5 } };
      return new Response(JSON.stringify(body), { status: 200 });
    }) as typeof fetch;
    const g = new GeminiModel('k', 'primary', 'img', 5000, fetchImpl, 'deep', 'backup');
    const { result, calls } = await withCallLogSettled(() => g.reply(ReplyRequestSchema.parse({ message: 'hi' })));
    assert.deepEqual(result!.variants, ['Ok!']);
    assert.equal(seen.length, 2);
    assert.deepEqual(calls.map((c) => [c.model, c.ok, c.inputTokens, c.outputTokens]), [['primary', false, 0, 0], ['backup', true, 120, 35]]);
  });

  it('moves to the backup model when the first one stalls, within the same time budget', async () => {
    const fetchImpl = (async (url: string | URL, init?: RequestInit) => {
      if (String(url).includes('primary')) {
        return new Promise<Response>((_, reject) => init?.signal?.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError'))));
      }
      const body = { candidates: [{ content: { parts: [{ text: '{"variants":["On my way!"],"detected_language":"en"}' }] }, finishReason: 'STOP' }] };
      return new Response(JSON.stringify(body), { status: 200 });
    }) as typeof fetch;
    const g = new GeminiModel('k', 'primary', 'img', 1500, fetchImpl, 'deep', 'backup');
    const started = Date.now();
    const { result, calls } = await withCallLogSettled(() => g.reply(ReplyRequestSchema.parse({ draft: 'omw' })));
    assert.deepEqual(result!.variants, ['On my way!']);
    assert.deepEqual(calls.map((c) => [c.model, c.ok]), [['primary', false], ['backup', true]]);
    assert.ok(Date.now() - started < 2500, 'the whole request stays near its budget');
  });

  it('does not fall back on errors another model would repeat', async () => {
    let count = 0;
    const fetchImpl = (async () => {
      count++;
      return new Response(JSON.stringify({ candidates: [{ finishReason: 'SAFETY' }] }), { status: 200 });
    }) as typeof fetch;
    const g = new GeminiModel('k', 'primary', 'img', 5000, fetchImpl, 'deep', 'backup');
    await assert.rejects(g.reply(ReplyRequestSchema.parse({ message: 'hi' })), { kind: 'declined' });
    assert.equal(count, 1);
  });
});
