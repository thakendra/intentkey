// Time to first token for Smart Reply with streaming (SSE). Manual tool.
import { buildReplyMessage, REPLY_SYSTEM_PROMPT } from '../src/assistPrompts.js';
import { ReplyRequestSchema } from '../src/schema.js';

const key = process.env.GEMINI_API_KEY!;
const model = process.argv[2] || 'gemini-3.1-flash-lite';
for (const m of ['Dai bholi ko meeting ma aaunu huncha?', 'Bhai payment kab tak hoga?', 'Order kahile aaucha?', 'Are you free tomorrow?']) {
  const t = Date.now();
  const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:streamGenerateContent?alt=sse`, {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'x-goog-api-key': key },
    body: JSON.stringify({
      systemInstruction: { parts: [{ text: REPLY_SYSTEM_PROMPT + '\nOutput format: exactly three lines, one reply per line, nothing else.' }] },
      contents: [{ role: 'user', parts: [{ text: buildReplyMessage(ReplyRequestSchema.parse({ message: m })) }] }],
      generationConfig: { temperature: 0.8, maxOutputTokens: 400, thinkingConfig: { thinkingLevel: 'minimal' } },
    }),
  });
  const reader = res.body!.getReader();
  let first = 0, text = '';
  const dec = new TextDecoder();
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    const chunk = dec.decode(value);
    for (const line of chunk.split('\n')) if (line.startsWith('data: ')) {
      const j = JSON.parse(line.slice(6));
      const part = j.candidates?.[0]?.content?.parts?.[0]?.text ?? '';
      if (part && !first) first = Date.now() - t;
      text += part;
    }
  }
  console.log(`${model}: first token ${(first / 1000).toFixed(2)} s, all ${((Date.now() - t) / 1000).toFixed(2)} s, lines ${text.trim().split('\n').length}`);
}
