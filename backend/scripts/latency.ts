// Measures Smart Reply latency against the real Gemini API with different settings. Manual tool.
import { buildReplyMessage, REPLY_SYSTEM_PROMPT } from '../src/assistPrompts.js';
import { REPLY_OUTPUT_JSON_SCHEMA, ReplyRequestSchema } from '../src/schema.js';

const key = process.env.GEMINI_API_KEY!;
const model = process.argv[2] || 'gemini-3.5-flash-lite';
const messages = ['Dai bholi ko meeting ma aaunu huncha?', 'Bhai payment kab tak hoga?', 'Order kahile aaucha?'];
async function run(label: string, extra: Record<string, unknown>) {
  const times: number[] = [];
  let thoughts = 0;
  for (const m of messages) {
    const t = Date.now();
    const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-goog-api-key': key },
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: REPLY_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildReplyMessage(ReplyRequestSchema.parse({ message: m })) }] }],
        generationConfig: { responseMimeType: 'application/json', responseJsonSchema: REPLY_OUTPUT_JSON_SCHEMA, temperature: 0.8, maxOutputTokens: 1024, ...extra },
      }),
    });
    const j = (await res.json()) as { usageMetadata?: { thoughtsTokenCount?: number }; error?: { message: string } };
    if (j.error) { console.log(label, 'ERROR', j.error.message.slice(0, 120)); return; }
    times.push(Date.now() - t);
    thoughts += j.usageMetadata?.thoughtsTokenCount ?? 0;
  }
  console.log(`${model} ${label}: ${times.map((x) => (x / 1000).toFixed(1)).join(' / ')} s, thought tokens ${thoughts}`);
}
await run('default', {});
await run('thinking minimal', { thinkingConfig: { thinkingLevel: 'minimal' } });
await run('thinking budget 0', { thinkingConfig: { thinkingBudget: 0 } });
