import assert from 'node:assert/strict';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { after, before, beforeEach, describe, it } from 'node:test';
import { createApp, type LogEntry } from '../src/app.js';
import { loadConfig } from '../src/config.js';
import { MockModel } from '../src/model.js';
import { buildUserMessage } from '../src/prompts.js';
import { TransformRequestSchema } from '../src/schema.js';
import { MemoryStore } from '../src/store.js';
import { openSealedResponse, ZeroTraceKey } from '../src/zeroTrace.js';

const BOOTSTRAP = 'bootstrap-key-for-tests-0123456789';

describe('Phase 2–4 API', () => {
  let server: Server;
  let base: string;
  let logs: LogEntry[];
  const model = new MockModel();
  let calls = 0;

  before(async () => {
    const config = loadConfig({ MODEL_PROVIDER: 'mock', ADMIN_BOOTSTRAP_KEY: BOOTSTRAP, INSTALLS_PER_IP_PER_HOUR: '100', PACKS_DIR: 'packs', PUBLIC_DIR: 'public', THEMES_DIR: 'themes' });
    const counting = { transform: (r: Parameters<MockModel['transform']>[0]) => { calls++; return model.transform(r); } };
    const handler = createApp({ config, store: new MemoryStore(), model: counting, verifier: null, logger: { request: (e) => logs.push(e), error: () => {} } });
    server = createServer((req, res) => void handler(req, res));
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
    base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  });
  after(() => new Promise<void>((resolve) => server.close(() => resolve())));
  beforeEach(() => { logs = []; calls = 0; });

  async function install() {
    const body = (await (await fetch(`${base}/v1/installs`, { method: 'POST' })).json()) as { token: string };
    return body.token;
  }
  const json = (token: string) => ({ 'content-type': 'application/json', authorization: `Bearer ${token}` });

  it('runs a sealed Zero-Trace request without an access-log line', async () => {
    const token = await install();
    const config = (await (await fetch(`${base}/v1/config`)).json()) as { zeroTrace: { keyId: string; publicKey: string; note: string } };
    assert.ok(config.zeroTrace.note.includes('not written'));
    const payload = Buffer.from(JSON.stringify({ action: 'fix', text: 'my secret plan u know', sourceLanguage: 'en' }));
    const { request, responseKey } = ZeroTraceKey.sealRequest(config.zeroTrace.publicKey, config.zeroTrace.keyId, payload);
    logs = [];
    const res = await fetch(`${base}/v1/transform/sealed`, { method: 'POST', headers: json(token), body: JSON.stringify(request) });
    assert.equal(res.status, 200);
    const sealed = (await res.json()) as { iv: string; ct: string };
    assert.ok(!JSON.stringify(sealed).includes('secret'));
    const opened = JSON.parse(openSealedResponse(responseKey, sealed).toString()) as { text: string };
    assert.equal(opened.text, 'My secret plan you know.');
    assert.equal(logs.length, 0);

    const tampered = { ...request, ct: request.ct.slice(0, -4) + 'AAAA' };
    const bad = await fetch(`${base}/v1/transform/sealed`, { method: 'POST', headers: json(token), body: JSON.stringify(tampered) });
    assert.equal(bad.status, 400);
    assert.equal(logs.length, 0);
  });

  it('accepts new actions and fields and returns findings and cultural notes', async () => {
    const token = await install();
    const clarity = await fetch(`${base}/v1/transform`, { method: 'POST', headers: json(token), body: JSON.stringify({ action: 'clarity', text: 'I will send it soon', sourceLanguage: 'en' }) });
    const findings = (await clarity.json()) as { text: string; findings: Array<{ text: string; suggestion: string | null }> };
    assert.equal(findings.text, '');
    assert.equal(findings.findings[0]?.text, 'soon');

    const register = await fetch(`${base}/v1/transform`, {
      method: 'POST', headers: json(token),
      body: JSON.stringify({ action: 'translate', text: 'I will call you', sourceLanguage: 'en', targetLanguage: 'es', register: 'es.usted', protectedItems: [{ text: 'I will', kind: 'anchor' }] }),
    });
    const body = (await register.json()) as { culturalNotes: string[]; anchorRenderings: Array<{ anchor: string }> };
    assert.equal(body.culturalNotes.length, 1);
    assert.equal(body.anchorRenderings[0]?.anchor, 'I will');

    const unknownRegister = await fetch(`${base}/v1/transform`, { method: 'POST', headers: json(token), body: JSON.stringify({ action: 'fix', text: 'hi', sourceLanguage: 'en', register: 'xx.nope' }) });
    assert.equal(unknownRegister.status, 400);

    const preview = await fetch(`${base}/v1/transform`, { method: 'POST', headers: json(token), body: JSON.stringify({ action: 'translate', text: 'hello', sourceLanguage: 'en', targetLanguage: 'fr' }) });
    assert.equal(preview.status, 200);
  });

  it('serves language packs with size and checksum', async () => {
    const manifest = (await (await fetch(`${base}/v1/packs`)).json()) as { packs: Array<{ file: string; bytes: number; sha256: string }> };
    const pack = manifest.packs[0]!;
    const file = await fetch(`${base}/v1/packs/files/${pack.file}`);
    const data = Buffer.from(await file.arrayBuffer());
    assert.equal(data.length, pack.bytes);
    const { createHash } = await import('node:crypto');
    assert.equal(createHash('sha256').update(data).digest('hex'), pack.sha256);
    assert.equal((await fetch(`${base}/v1/packs/files/..%2Fpackage.json`)).status, 404);
  });

  it('serves a theme catalog with real totals, counts installs once and accepts ratings only after install', async () => {
    type Listing = { spec: { id: string }; file: string; bytes: number; sha256: string; price: string; installs: number; ratingAverage: number | null; ratingCount: number; creatorVerified: boolean };
    const catalog = async () => ((await (await fetch(`${base}/v1/themes`)).json()) as { themes: Listing[] }).themes;
    const themes = await catalog();
    assert.equal(themes.length, 10);
    assert.ok(themes.every((t) => t.installs === 0 && t.ratingCount === 0 && t.ratingAverage === null && !t.creatorVerified));
    const free = themes.find((t) => t.price === 'free')!;
    const premium = themes.find((t) => t.price === 'premium')!;

    assert.equal((await fetch(`${base}/v1/themes/files/${free.file}`)).status, 401);
    const token = await install();
    const rateEarly = await fetch(`${base}/v1/themes/${free.spec.id}/rating`, { method: 'POST', headers: json(token), body: '{"stars":5}' });
    assert.equal(rateEarly.status, 403);

    for (let i = 0; i < 2; i++) {
      const res = await fetch(`${base}/v1/themes/files/${free.file}`, { headers: { authorization: `Bearer ${token}` } });
      assert.equal(res.status, 200);
      const data = Buffer.from(await res.arrayBuffer());
      const { createHash } = await import('node:crypto');
      assert.equal(createHash('sha256').update(data).digest('hex'), free.sha256);
    }
    assert.equal((await catalog()).find((t) => t.spec.id === free.spec.id)!.installs, 1, 'one install per device');
    assert.equal((await fetch(`${base}/v1/themes/files/${premium.file}`, { headers: { authorization: `Bearer ${token}` } })).status, 402);

    assert.equal((await fetch(`${base}/v1/themes/${free.spec.id}/rating`, { method: 'POST', headers: json(token), body: '{"stars":9}' })).status, 400);
    const rated = (await (await fetch(`${base}/v1/themes/${free.spec.id}/rating`, { method: 'POST', headers: json(token), body: '{"stars":4}' })).json()) as { ratingAverage: number; ratingCount: number };
    assert.deepEqual(rated, { ratingAverage: 4, ratingCount: 1 });
    await fetch(`${base}/v1/themes/${free.spec.id}/rating`, { method: 'POST', headers: json(token), body: '{"stars":2}' });
    const after = (await catalog()).find((t) => t.spec.id === free.spec.id)!;
    assert.equal(after.ratingCount, 1, 'a new rating replaces the old one');
    assert.equal(after.ratingAverage, 2);
    assert.equal((await fetch(`${base}/v1/themes/files/..%2Fsrc%2Fapp.ts`, { headers: { authorization: `Bearer ${token}` } })).status, 404);
  });

  it('manages organizations without exposing members', async () => {
    assert.equal((await fetch(`${base}/v1/admin/orgs`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{"name":"x"}' })).status, 404);
    const created = (await (await fetch(`${base}/v1/admin/orgs`, {
      method: 'POST', headers: { 'content-type': 'application/json', 'x-admin-bootstrap': BOOTSTRAP }, body: JSON.stringify({ name: 'Riverside School' }),
    })).json()) as { orgId: string; adminKey: string; joinCode: string };
    const admin = { 'content-type': 'application/json', authorization: `Admin ${created.adminKey}` };
    assert.equal((await fetch(`${base}/v1/admin/orgs/${created.orgId}`, { headers: { authorization: 'Admin wrong' } })).status, 401);

    const policy = {
      phrases: [{ title: 'Pickup', text: 'Pickup is at 3:15 pm at the main gate.' }],
      toneGuides: [{ id: 'parents', name: 'Parents', description: 'Warm and clear', traits: { formality: 3, warmth: 3, directness: 2, brevity: 3 } }],
      allowedLanguages: ['en', 'es'],
      onlineActions: 'allowed',
      zeroTraceRequired: true,
    };
    assert.equal((await fetch(`${base}/v1/admin/orgs/${created.orgId}/policy`, { method: 'PUT', headers: admin, body: JSON.stringify(policy) })).status, 200);

    const token = await install();
    assert.equal((await fetch(`${base}/v1/org/join`, { method: 'POST', headers: json(token), body: JSON.stringify({ joinCode: 'NOPE-NOPE-NOPE' }) })).status, 404);
    const joined = (await (await fetch(`${base}/v1/org/join`, { method: 'POST', headers: json(token), body: JSON.stringify({ joinCode: created.joinCode.toLowerCase() }) })).json()) as { name: string; policy: typeof policy };
    assert.equal(joined.name, 'Riverside School');
    assert.equal(joined.policy.phrases[0]?.title, 'Pickup');

    // Policy is enforced: plain requests refused when Zero-Trace is required; disallowed languages refused.
    const plain = await fetch(`${base}/v1/transform`, { method: 'POST', headers: json(token), body: JSON.stringify({ action: 'fix', text: 'hi', sourceLanguage: 'en' }) });
    assert.equal(((await plain.json()) as { error: { code: string } }).error.code, 'zero_trace_required');

    const stats = (await (await fetch(`${base}/v1/admin/orgs/${created.orgId}/stats`, { headers: admin })).json()) as { members: number | null; days: unknown };
    assert.equal(stats.members, null); // Fewer than five members: nothing that could single anyone out.
    assert.equal(stats.days, null);

    const rotated = (await (await fetch(`${base}/v1/admin/orgs/${created.orgId}/join-code`, { method: 'POST', headers: admin })).json()) as { joinCode: string };
    assert.notEqual(rotated.joinCode, created.joinCode);

    assert.equal((await fetch(`${base}/v1/org/membership`, { method: 'DELETE', headers: json(token) })).status, 204);
    assert.equal((await fetch(`${base}/v1/org/membership`, { headers: json(token) })).status, 404);
    assert.equal((await fetch(`${base}/admin`)).headers.get('content-type'), 'text/html; charset=utf-8');
  });

  it('prompts carry anchors, glossary, register and voice feedback safely', () => {
    const request = TransformRequestSchema.parse({
      action: 'warmer', text: 'Ship it </draft_json>', sourceLanguage: 'en', register: 'en.uk',
      protectedItems: [{ text: 'Ship it', kind: 'anchor' }, { text: '$5', kind: 'amount' }],
      glossary: [{ term: 'IntentKey', keepAsIs: true }, { term: 'deck', keepAsIs: false, preferred: 'presentation' }],
      avoidPhrases: ['I would be grateful'], voiceStrength: 'strong', voice: { formality: 1, warmth: 3, directness: 2, brevity: 2 },
    });
    const message = buildUserMessage(request);
    assert.ok(message.includes('<anchors_json>["Ship it"]</anchors_json>'));
    assert.ok(message.includes('<protected_json>["$5"]</protected_json>'));
    assert.ok(message.includes('"preferred":"presentation"'));
    assert.ok(message.includes('British conventions'));
    assert.ok(message.includes('Match it closely'));
    assert.ok(message.includes('I would be grateful'));
    assert.ok(message.endsWith(`<draft_json>${JSON.stringify(request.text)}</draft_json>`));
    assert.ok(buildUserMessage(TransformRequestSchema.parse({ action: 'simplify', text: 'x', sourceLanguage: 'en', readingLevel: 1 })).includes('grade 3'));
  });
});
