import assert from 'node:assert/strict';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { after, before, beforeEach, describe, it } from 'node:test';
import { createApp, type LogEntry, type Logger } from '../src/app.js';
import { loadConfig } from '../src/config.js';
import { ModelError, MockModel, type TransformModel } from '../src/model.js';
import type { PurchaseVerifier } from '../src/playBilling.js';
import type { ModelOutput, TransformRequest } from '../src/schema.js';
import { MemoryStore } from '../src/store.js';

const SECRET_TEXT = 'my bank pin is 4321 dont tell anyone';

class ScriptedModel implements TransformModel {
  next: ((request: TransformRequest) => ModelOutput | Promise<ModelOutput>) | null = null;
  calls: TransformRequest[] = [];
  private readonly fallback = new MockModel();
  async transform(request: TransformRequest): Promise<ModelOutput> {
    this.calls.push(request);
    return this.next ? this.next(request) : this.fallback.transform(request);
  }
}

describe('IntentKey API', () => {
  let server: Server;
  let base: string;
  let model: ScriptedModel;
  let logs: LogEntry[];
  let errors: string[];
  let store: MemoryStore;
  let clock: Date;
  let verifier: PurchaseVerifier & { active: boolean };

  before(async () => {
    const config = { ...loadConfig({ MODEL_PROVIDER: 'mock', FREE_DAILY_ACTIONS: '3', MAX_CHARS: '50', INSTALLS_PER_IP_PER_HOUR: '5' }) };
    model = new ScriptedModel();
    store = new MemoryStore();
    clock = new Date('2026-10-20T12:00:00Z');
    verifier = {
      active: true,
      async verifySubscription(productId) {
        return { active: this.active, productId, expiresAt: this.active ? '2026-11-20T00:00:00Z' : null };
      },
    };
    const logger: Logger = {
      request: (entry) => logs.push(entry),
      error: (message) => errors.push(message),
    };
    const handler = createApp({ config, store, model, verifier, logger, now: () => clock });
    server = createServer((req, res) => void handler(req, res));
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
    base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  });

  after(() => new Promise<void>((resolve) => server.close(() => resolve())));

  let testIndex = 0;
  beforeEach(() => {
    // Each test runs in its own install rate-limit window on the same UTC day.
    clock = new Date(Date.UTC(2026, 9, 20, 0, 30) + testIndex++ * 61 * 60 * 1000);
    logs = [];
    errors = [];
    model.next = null;
    model.calls = [];
  });

  async function install(): Promise<string> {
    const response = await fetch(`${base}/v1/installs`, { method: 'POST' });
    assert.equal(response.status, 201);
    const body = (await response.json()) as { token: string; installId: string };
    assert.ok(body.token.startsWith(body.installId));
    return body.token;
  }

  function transform(token: string | null, body: unknown) {
    return fetch(`${base}/v1/transform`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
      body: JSON.stringify(body),
    });
  }

  it('serves the processing disclosure and limits', async () => {
    const response = await fetch(`${base}/v1/config`);
    const body = (await response.json()) as Record<string, unknown>;
    assert.equal(body.maxChars, 50);
    assert.deepEqual(body.translationPairs, [['en', 'es'], ['es', 'en']]);
    assert.ok((body.processing as { retention: string }).retention.includes('does not store'));
    assert.equal(response.headers.get('cache-control'), 'no-store');
  });

  it('requires a valid install token', async () => {
    assert.equal((await transform(null, { action: 'fix', text: 'hi', sourceLanguage: 'en' })).status, 401);
    assert.equal((await transform('forged.token', { action: 'fix', text: 'hi', sourceLanguage: 'en' })).status, 401);
    const token = await install();
    const tampered = token.slice(0, -2) + (token.endsWith('AA') ? 'BB' : 'AA');
    assert.equal((await transform(tampered, { action: 'fix', text: 'hi', sourceLanguage: 'en' })).status, 401);
  });

  it('transforms text and reports the remaining allowance', async () => {
    const token = await install();
    const response = await transform(token, {
      action: 'fix',
      text: 'can u call me',
      sourceLanguage: 'en',
      protectedItems: [{ text: 'Maria', kind: 'name' }],
    });
    assert.equal(response.status, 200);
    const body = (await response.json()) as { text: string; quota: { remaining: number; limit: number; resetsAt: string } };
    assert.equal(body.text, 'Can you call me.');
    assert.deepEqual(body.quota, { remaining: 2, limit: 3, resetsAt: '2026-10-21T00:00:00.000Z' });
    assert.equal(model.calls[0]?.protectedItems[0]?.text, 'Maria');
  });

  it('never writes message content to logs, even on errors', async () => {
    const token = await install();
    await transform(token, { action: 'shorten', text: SECRET_TEXT, sourceLanguage: 'en' });
    model.next = () => {
      throw new ModelError('unavailable', 'boom');
    };
    await transform(token, { action: 'shorten', text: SECRET_TEXT, sourceLanguage: 'en' });
    const serialized = JSON.stringify(logs) + JSON.stringify(errors);
    assert.ok(!serialized.includes('4321'));
    assert.ok(!serialized.includes('bank'));
    assert.deepEqual(Object.keys(logs.at(-1)!).sort(), ['code', 'method', 'ms', 'route', 'status', 'ts']);
  });

  it('states the length limit instead of truncating', async () => {
    const token = await install();
    const response = await transform(token, { action: 'fix', text: 'x'.repeat(51), sourceLanguage: 'en' });
    assert.equal(response.status, 413);
    const body = (await response.json()) as { error: { code: string; maxChars: number } };
    assert.equal(body.error.code, 'text_too_long');
    assert.equal(body.error.maxChars, 50);
    assert.equal(model.calls.length, 0);
  });

  it('rejects unsupported languages and pairs before calling the model', async () => {
    const token = await install();
    const rewrite = await transform(token, { action: 'warmer', text: 'مرحبا', sourceLanguage: 'ar' });
    assert.equal(rewrite.status, 422);
    const pair = await transform(token, { action: 'translate', text: 'مرحبا', sourceLanguage: 'ar', targetLanguage: 'en' });
    assert.equal(pair.status, 422);
    const body = (await pair.json()) as { error: { code: string; supportedTargets: string[] } };
    assert.equal(body.error.code, 'unsupported_language');
    assert.deepEqual(body.error.supportedTargets, []);
    assert.equal(model.calls.length, 0);
  });

  it('refunds the allowance when detection finds an unsupported pair', async () => {
    const token = await install();
    model.next = () => ({ text: 'Hello', detected_source_language: 'ar', source_language_confidence: 'high', notes: [], cultural_notes: [], anchor_renderings: [], findings: [] });
    const response = await transform(token, { action: 'translate', text: 'مرحبا', sourceLanguage: 'auto', targetLanguage: 'en' });
    assert.equal(response.status, 422);
    model.next = null;
    const ok = await transform(token, { action: 'fix', text: 'hi', sourceLanguage: 'en' });
    const body = (await ok.json()) as { quota: { remaining: number } };
    assert.equal(body.quota.remaining, 2);
  });

  it('passes low-confidence detection through for the user to confirm', async () => {
    const token = await install();
    model.next = () => ({ text: 'Hola', detected_source_language: 'EN', source_language_confidence: 'low', notes: ['Short text'], cultural_notes: [], anchor_renderings: [], findings: [] });
    const response = await transform(token, { action: 'translate', text: 'ok', sourceLanguage: 'auto', targetLanguage: 'es' });
    const body = (await response.json()) as { sourceConfidence: string; detectedSourceLanguage: string };
    assert.equal(body.sourceConfidence, 'low');
    assert.equal(body.detectedSourceLanguage, 'en');
  });

  it('enforces the daily allowance and does not count failures', async () => {
    const token = await install();
    model.next = () => {
      throw new ModelError('timeout', 'slow');
    };
    assert.equal((await transform(token, { action: 'fix', text: 'a', sourceLanguage: 'en' })).status, 504);
    model.next = null;
    for (let i = 0; i < 3; i++) assert.equal((await transform(token, { action: 'fix', text: 'a', sourceLanguage: 'en' })).status, 200);
    const limited = await transform(token, { action: 'fix', text: 'a', sourceLanguage: 'en' });
    assert.equal(limited.status, 429);
    const body = (await limited.json()) as { error: { code: string; quota: { remaining: number } } };
    assert.equal(body.error.code, 'quota_exceeded');
    assert.equal(body.error.quota.remaining, 0);
  });

  it('maps model refusals to a clear error', async () => {
    const token = await install();
    model.next = () => {
      throw new ModelError('declined', 'refusal');
    };
    const response = await transform(token, { action: 'fix', text: 'a', sourceLanguage: 'en' });
    assert.equal(response.status, 422);
    assert.equal(((await response.json()) as { error: { code: string } }).error.code, 'content_declined');
  });

  it('upgrades the allowance after a verified subscription', async () => {
    const token = await install();
    const headers = { 'content-type': 'application/json', authorization: `Bearer ${token}` };
    const unknown = await fetch(`${base}/v1/entitlements/google-play`, {
      method: 'POST', headers, body: JSON.stringify({ productId: 'other', purchaseToken: 't' }),
    });
    assert.equal(unknown.status, 400);
    const linked = await fetch(`${base}/v1/entitlements/google-play`, {
      method: 'POST', headers, body: JSON.stringify({ productId: 'intentkey_plus', purchaseToken: 'purchase-1' }),
    });
    assert.equal(linked.status, 200);
    const me = (await (await fetch(`${base}/v1/entitlements/me`, { headers })).json()) as { plan: string };
    assert.equal(me.plan, 'plus');
    const response = await transform(token, { action: 'fix', text: 'a', sourceLanguage: 'en' });
    assert.equal(((await response.json()) as { quota: { limit: number } }).quota.limit, 500);

    // Restoring the same purchase on another install moves the entitlement.
    const second = await install();
    await fetch(`${base}/v1/entitlements/google-play`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: `Bearer ${second}` },
      body: JSON.stringify({ productId: 'intentkey_plus', purchaseToken: 'purchase-1' }),
    });
    const first = (await (await fetch(`${base}/v1/entitlements/me`, { headers })).json()) as { plan: string };
    assert.equal(first.plan, 'free');

    verifier.active = false;
    const inactive = await fetch(`${base}/v1/entitlements/google-play`, {
      method: 'POST', headers, body: JSON.stringify({ productId: 'intentkey_plus', purchaseToken: 'expired' }),
    });
    assert.equal(inactive.status, 402);
    verifier.active = true;
  });

  it('deletes install data and revokes the token', async () => {
    const token = await install();
    const deleted = await fetch(`${base}/v1/installs/me`, { method: 'DELETE', headers: { authorization: `Bearer ${token}` } });
    assert.equal(deleted.status, 204);
    assert.equal((await transform(token, { action: 'fix', text: 'a', sourceLanguage: 'en' })).status, 401);
  });

  it('rate limits install creation and rejects malformed bodies', async () => {
    const statuses: number[] = [];
    for (let i = 0; i < 6; i++) statuses.push((await fetch(`${base}/v1/installs`, { method: 'POST' })).status);
    assert.ok(statuses.includes(429));
    clock = new Date(clock.getTime() + 2 * 60 * 60 * 1000);
    const token = await install();
    const bad = await fetch(`${base}/v1/transform`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: `Bearer ${token}` },
      body: '{not json',
    });
    assert.equal(bad.status, 400);
    // "3–4" with the dash in Windows-1252 (0x96): not UTF-8, so rejected rather than stored as U+FFFD.
    const latin = await fetch(`${base}/v1/transform`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: `Bearer ${token}` },
      body: Buffer.from([...Buffer.from('{"action":"fix","text":"3'), 0x96, ...Buffer.from('4","sourceLanguage":"en"}')]),
    });
    assert.equal(latin.status, 400);
    const wrongType = await fetch(`${base}/v1/transform`, {
      method: 'POST', headers: { authorization: `Bearer ${token}` }, body: 'text',
    });
    assert.equal(wrongType.status, 415);
    assert.equal((await fetch(`${base}/nope`)).status, 404);
  });
});
