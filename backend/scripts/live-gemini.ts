// Manual smoke test against the real Gemini API (costs a fraction of a cent). Not part of `npm test`.
import { readFileSync, writeFileSync } from 'node:fs';
import { GeminiModel } from '../src/gemini.js';
import { ReplyRequestSchema, TransformRequestSchema, ImageAskRequestSchema } from '../src/schema.js';

const key = process.env.GEMINI_API_KEY!;
const g = new GeminiModel(key, process.env.GEMINI_TEXT_MODEL || 'gemini-3.5-flash-lite', 'gemini-3.1-flash-image', 20_000);
const out: string[] = [];
const time = async <T>(label: string, f: () => Promise<T>) => {
  const t = Date.now();
  try { const r = await f(); out.push(`${label} (${Date.now() - t} ms): ${JSON.stringify(r)}`); } catch (e) { out.push(`${label} FAILED: ${(e as Error).message}`); }
};
await time('reply nepanglish', () => g.reply(ReplyRequestSchema.parse({ message: 'Dai bholi ko meeting ma aaunu huncha? Client pani aaucha re.', tone: 'mirror' })));
await time('reply devanagari formal', () => g.reply(ReplyRequestSchema.parse({ message: 'नमस्ते, तपाईंको अर्डर कहिले सम्म आइपुग्छ?', tone: 'professional', relationship: 'customer' })));
await time('fix nepanglish', () => g.transform(TransformRequestSchema.parse({ action: 'fix', text: 'ma bholi meting ma aauna sakdina, sorry dai', sourceLanguage: 'ne' })));
await time('transliterate', () => g.transform(TransformRequestSchema.parse({ action: 'transliterate', text: 'Hi dai, ma bholi meeting ma aauna sakdina. Kasto cha tapai lai?', sourceLanguage: 'ne' })));
await time('translate en->ne', () => g.transform(TransformRequestSchema.parse({ action: 'translate', text: 'I will send the payment by Friday.', sourceLanguage: 'en', targetLanguage: 'ne', register: 'ne.tapai' })));
const png = readFileSync('D:/Keyword ai/launch/graphics/feature-graphic-1024x500.png').toString('base64');
await time('ask image', () => g.askImage(ImageAskRequestSchema.parse({ image: png, mimeType: 'image/png', question: 'What app is this advertising?', answerLanguage: 'ne' })));
writeFileSync(process.argv[2]!, out.join('\n'), 'utf8');
