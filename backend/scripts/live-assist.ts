// Manual smoke test of Write for me, web research and study help against the real Gemini API. Not part of `npm test`.
import { readFileSync, writeFileSync } from 'node:fs';
import { GeminiModel } from '../src/gemini.js';
import { ComposeRequestSchema, ResearchRequestSchema, StudyRequestSchema } from '../src/schema.js';

const key = process.env.GEMINI_API_KEY!;
const g = new GeminiModel(key, process.env.GEMINI_TEXT_MODEL || 'gemini-3.1-flash-lite', 'gemini-3.1-flash-image', 20_000, fetch, process.env.GEMINI_REASONING_MODEL || 'gemini-3.5-flash');
const out: string[] = [];
const time = async <T>(label: string, f: () => Promise<T>) => {
  const t = Date.now();
  try { const r = await f(); out.push(`${label} (${Date.now() - t} ms): ${JSON.stringify(r)}`); } catch (e) { out.push(`${label} FAILED: ${(e as Error).message}`); }
};
await time('compose leave en', () => g.compose(ComposeRequestSchema.parse({ kind: 'leave', instruction: 'leave letter to principal, I am sick tomorrow, 2 days' })));
await time('compose leave', () => g.compose(ComposeRequestSchema.parse({ kind: 'leave', instruction: 'bholi bimar chu, school ma 2 din chutti chahiyo', script: 'Deva', recipient: 'teacher', senderName: 'Sita' })));
for (let i = 0; i < 2; i++) await time('compose email', () => g.compose(ComposeRequestSchema.parse({ kind: 'follow_up', instruction: 'follow up with the client about the quotation I sent last week', tone: 'professional' })));
await time('research', () => g.research(ResearchRequestSchema.parse({ query: 'What is the capital of Nepal and its population?', language: 'en' })));
await time('study quiz', () => g.study(StudyRequestSchema.parse({ mode: 'quiz', text: 'Photosynthesis is the process by which green plants use sunlight, water and carbon dioxide to make glucose and release oxygen. It happens in the chloroplasts.', level: 'school' })));
const png = readFileSync('D:/Keyword ai/launch/graphics/feature-graphic-1024x500.png').toString('base64');
await time('study photo summary', () => g.study(StudyRequestSchema.parse({ mode: 'summary', file: png, mimeType: 'image/png', language: 'ne' })));
writeFileSync(process.argv[2]!, out.join('\n'), 'utf8');
