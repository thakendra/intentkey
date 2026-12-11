// Manual smoke test of the assistant, planner and AI themes against the real Gemini API. Not part of `npm test`.
// Usage: tsx --env-file=.env scripts/live-copilot.ts <out-file> [label-filter]
import { writeFileSync } from 'node:fs';
import { GeminiModel } from '../src/gemini.js';
import { AskRequestSchema, PlanRequestSchema } from '../src/schema.js';
import { buildTheme } from '../src/themeDesign.js';

const g = new GeminiModel(process.env.GEMINI_API_KEY!, process.env.GEMINI_TEXT_MODEL || 'gemini-3.1-flash-lite', 'gemini-3.1-flash-image', 20_000);
const filter = process.argv[3] ?? '';
const out: string[] = [];
const time = async <T>(label: string, f: () => Promise<T>) => {
  if (!label.includes(filter)) return;
  const t = Date.now();
  try { const r = await f(); out.push(`${label} (${Date.now() - t} ms): ${JSON.stringify(r)}`); } catch (e) { out.push(`${label} FAILED: ${(e as Error).message}`); }
};
const today = '2026-10-24';
await time('ask plan', () => g.ask(AskRequestSchema.parse({
  messages: [{ role: 'user', text: "Let's plan a breakfast with Alice tomorrow. Are there any activities in my calendar?" }],
  today,
  schedule: [{ title: 'Gym', date: '2026-10-25', time: '07:30' }, { title: 'Team meeting', date: '2026-10-25', time: '11:00' }],
})));
await time('ask nepanglish', () => g.ask(AskRequestSchema.parse({ messages: [{ role: 'user', text: 'dai, ghar kiraya agreement ma ke ke kura hunu parcha?' }], today })));
await time('ask decide', () => g.ask(AskRequestSchema.parse({ messages: [{ role: 'user', text: 'Should I buy a scooter or use public bus in Kathmandu?' }], mode: 'decide', today })));
await time('plan nepanglish', () => g.plan(PlanRequestSchema.parse({ text: 'bholi bihana 7 baje gym, 11 baje client sanga meeting, beluka aama lai phone garne', today })));
await time('theme', async () => buildTheme(await g.designTheme({ description: 'black and gold premium keyboard' }), 'black and gold premium keyboard'));
writeFileSync(process.argv[2]!, out.join('\n'), 'utf8');
