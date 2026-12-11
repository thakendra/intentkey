import Anthropic from '@anthropic-ai/sdk';
import { crc32, deflateSync } from 'node:zlib';
import { buildUserMessage, SYSTEM_PROMPT } from './prompts.js';
import { recordCall } from './telemetry.js';
import {
  MODEL_OUTPUT_JSON_SCHEMA,
  ModelOutputSchema,
  PlannedTaskSchema,
  type AskOutput,
  type AskRequest,
  type PlannedTask,
  type PlanOutput,
  type PlanRequest,
  type ThemeDesign,
  type ThemeGenerateRequest,
  type ComposeOutput,
  type ComposeRequest,
  type ImageAskRequest,
  type ImageGenerateRequest,
  type ModelOutput,
  type ReplyOutput,
  type ReplyRequest,
  type ResearchOutput,
  type ResearchRequest,
  type StudyOutput,
  type StudyRequest,
  type TransformRequest,
} from './schema.js';

/** not_enabled: the provider key isn't allowed to use this model (for example images need billing). */
export type ModelErrorKind = 'declined' | 'unavailable' | 'timeout' | 'invalid_output' | 'cancelled' | 'not_enabled';

export class ModelError extends Error {
  constructor(
    readonly kind: ModelErrorKind,
    message: string,
  ) {
    super(message);
  }
}

export interface TransformModel {
  transform(request: TransformRequest, signal?: AbortSignal): Promise<ModelOutput>;
}

export interface GeneratedImage {
  mimeType: string;
  /** Base64. */
  data: string;
}

/** Smart Reply, image questions and image generation. Provider-agnostic, like TransformModel. */
export interface AssistModel {
  reply(request: ReplyRequest, signal?: AbortSignal): Promise<ReplyOutput>;
  askImage(request: ImageAskRequest, signal?: AbortSignal): Promise<string>;
  generateImage(request: ImageGenerateRequest, signal?: AbortSignal): Promise<GeneratedImage>;
  compose(request: ComposeRequest, signal?: AbortSignal): Promise<ComposeOutput>;
  research(request: ResearchRequest, signal?: AbortSignal): Promise<ResearchOutput>;
  study(request: StudyRequest, signal?: AbortSignal): Promise<StudyOutput>;
  ask(request: AskRequest, signal?: AbortSignal): Promise<AskOutput>;
  plan(request: PlanRequest, signal?: AbortSignal): Promise<PlanOutput>;
  designTheme(request: ThemeGenerateRequest, signal?: AbortSignal): Promise<ThemeDesign>;
}

/**
 * Tasks as the model wrote them (empty strings for "none") → valid planner tasks. Anything with a
 * malformed date or time keeps the task but drops that field; tasks without a title are dropped.
 */
export function normalizeTasks(raw: unknown): PlannedTask[] {
  if (!Array.isArray(raw)) return [];
  return raw
    .map((item) => {
      const t = (item ?? {}) as Record<string, unknown>;
      const str = (v: unknown) => (typeof v === 'string' ? v.trim() : '');
      const date = /^\d{4}-\d{2}-\d{2}$/.test(str(t.date)) ? str(t.date) : null;
      const time = /^([01]\d|2[0-3]):[0-5]\d$/.test(str(t.time)) ? str(t.time) : null;
      return PlannedTaskSchema.safeParse({
        title: str(t.title).slice(0, 120),
        date,
        time,
        notes: str(t.notes).slice(0, 300),
        category: t.category === 'work' ? 'work' : 'personal',
      });
    })
    .filter((r) => r.success)
    .map((r) => r.data!)
    .slice(0, 10);
}

/** Deterministic assist features for development and tests; never leaves the process. */
export class MockAssistModel implements AssistModel {
  async reply(request: ReplyRequest): Promise<ReplyOutput> {
    const romanNepali = /\b(cha|chha|huncha|hunchha|ho|dai|didi|bholi|aaja|kasto|garnu|ma)\b/i.test(`${request.message} ${request.draft ?? ''}`);
    const draft = request.draft?.trim();
    const variants = draft
      ? [`${draft[0]!.toUpperCase()}${draft.slice(1)}.`, `Hi! ${draft}, thanks.`, `${draft} 🙂`]
      : romanNepali
      ? ['Hajur, huncha!', 'Ma bholi confirm garchu.', 'Thik cha, dhanyabad!']
      : ['Sounds good, thanks!', 'Let me check and get back to you.', 'Sure, I can do that.'];
    return { variants: request.tone === 'short' ? variants.map((v) => v.split(/[,.!]/)[0]!.trim()) : variants, detected_language: romanNepali ? 'ne' : 'en' };
  }

  async askImage(request: ImageAskRequest): Promise<string> {
    return `Mock answer: the development server does not look at images. You asked: ${request.question}`;
  }

  async generateImage(request: ImageGenerateRequest): Promise<GeneratedImage> {
    // A plain sunset gradient in the requested shape, so the app's greeting overlay can be tested.
    const [w, h] = ({ '1:1': [640, 640], '4:5': [640, 800], '9:16': [540, 960], '16:9': [960, 540] } as const)[request.aspect];
    return { mimeType: 'image/png', data: gradientPng(w, h).toString('base64') };
  }

  async compose(request: ComposeRequest): Promise<ComposeOutput> {
    const formal = request.kind !== 'message' && request.kind !== 'apology' && request.kind !== 'thanks';
    const subject = request.kind === 'leave' ? 'Leave request for [date]' : formal ? 'Regarding: ' + request.instruction.slice(0, 40) : '';
    const body = formal ? `Dear [name],\n\n${sentence(request.instruction)}\n\nKind regards,\n${request.senderName ?? '[your name]'}` : sentence(request.instruction);
    return { subject, body };
  }

  async research(request: ResearchRequest): Promise<ResearchOutput> {
    return {
      answer: `Mock answer: the development server does not search the web. You asked: ${request.query}`,
      sources: [{ title: 'example.com', url: 'https://example.com/' }],
    };
  }

  async study(request: StudyRequest): Promise<StudyOutput> {
    const material = request.text?.trim() || 'the attached file';
    const base = { title: 'Mock study set', text: '', questions: [] as StudyOutput['questions'], cards: [] as StudyOutput['cards'] };
    switch (request.mode) {
      case 'quiz':
        return {
          ...base,
          questions: [
            { question: 'Which material was studied?', options: [material.slice(0, 40), 'None', 'A poem', 'A map'], answer: 0, explanation: 'It is the material you sent.' },
            { question: 'Is this a mock?', options: ['No', 'Yes', 'Maybe', 'Unknown'], answer: 1, explanation: 'The development server writes sample questions.' },
          ],
        };
      case 'flashcards':
        return { ...base, cards: [{ front: 'What did you send?', back: material.slice(0, 80) }, { front: 'Who made these cards?', back: 'The development server.' }] };
      default:
        return { ...base, text: `Mock ${request.mode.replace('_', ' ')} of: ${material.slice(0, 200)}` };
    }
  }

  async ask(request: AskRequest): Promise<AskOutput> {
    const last = request.messages[request.messages.length - 1]!.text;
    const wantsPlan = /\b(plan|schedule|remind|add|bholi|tomorrow)\b/i.test(last);
    const today = request.today ?? new Date().toISOString().slice(0, 10);
    const tasks = wantsPlan ? mockTasks(last, today) : [];
    const prefix = request.mode === 'chat' ? 'Mock assistant' : `Mock ${request.mode}`;
    const scheduleNote = request.schedule.length ? ` You have ${request.schedule.length} task(s) in your planner.` : '';
    return { answer: `${prefix}: the development server does not think. You said: ${last.slice(0, 200)}.${scheduleNote}`, tasks };
  }

  async plan(request: PlanRequest): Promise<PlanOutput> {
    const tasks = mockTasks(request.text, request.today);
    return { summary: tasks.length ? `${tasks.length} task(s) found.` : 'Nothing to do found.', tasks };
  }

  async designTheme(request: ThemeGenerateRequest): Promise<ThemeDesign> {
    const dark = /\b(black|dark|night|amoled|gold|neon)\b/i.test(request.description);
    const gold = /\bgold/i.test(request.description);
    return {
      name: gold ? 'Black Gold' : dark ? 'Midnight' : 'Soft Light',
      category: dark ? 'dark' : 'minimal',
      dark,
      description: request.description,
      background: dark ? ['#0B0B0D'] : ['#ECEEF2'],
      key: dark ? '#1C1C20' : '#FFFFFF',
      keyPressed: dark ? '#2A2A30' : '#E6E6EA',
      specialKey: dark ? '#141417' : '#D6D9DF',
      specialKeyPressed: dark ? '#24242A' : '#C7CBD2',
      label: gold ? '#E8C766' : dark ? '#F2F2F2' : '#1A1A1A',
      hint: gold ? '#B89B4E' : dark ? '#A0A0A8' : '#5E6470',
      accent: gold ? '#D4AF37' : '#4F46E5',
      onAccent: gold ? '#111111' : '#FFFFFF',
      keyBorder: gold ? '#3A3220' : dark ? '#1C1C20' : '#FFFFFF',
      cornerRadius: 10,
      borderWidth: gold ? 1 : 0,
      weight: 'medium',
    };
  }
}

const MOCK_DAY_MS = 24 * 60 * 60 * 1000;

function mockDate(today: string, offsetDays: number): string {
  return new Date(Date.parse(`${today}T00:00:00Z`) + offsetDays * MOCK_DAY_MS).toISOString().slice(0, 10);
}

/** The development server's planner: finds "today/tomorrow" and "at 3"/"3 pm" style hints only. */
function mockTasks(text: string, today: string): PlannedTask[] {
  return text
    .split(/[\n.;,]+|\band\b|\bra\b/i)
    .map((part) => part.trim())
    .filter((part) => part.length > 2)
    .slice(0, 5)
    .map((part) => {
      const day = /\b(tomorrow|bholi)\b/i.test(part) ? 1 : /\b(today|aaja|aja)\b/i.test(part) ? 0 : null;
      const clock = part.match(/\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje)?\b/i);
      let time: string | null = null;
      if (clock && (clock[2] || clock[3])) {
        let hour = Number(clock[1]);
        if (/pm/i.test(clock[3] ?? '') && hour < 12) hour += 12;
        if (hour < 24) time = `${String(hour).padStart(2, '0')}:${clock[2] ?? '00'}`;
      }
      const title = part.replace(/\b(tomorrow|bholi|today|aaja|aja)\b/gi, '').replace(/\b(at\s+)?\d{1,2}(:\d{2})?\s*(am|pm|baje)?\b/gi, '').replace(/\s{2,}/g, ' ').trim();
      return {
        title: sentence(title || part).replace(/[.!?]$/, ''),
        date: day === null ? null : mockDate(today, day),
        time,
        notes: '',
        category: /\b(meeting|office|client|report|work)\b/i.test(part) ? 'work' : 'personal',
      } satisfies PlannedTask;
    });
}

function sentence(text: string): string {
  const trimmed = text.trim();
  const capped = trimmed.charAt(0).toUpperCase() + trimmed.slice(1);
  return /[.!?।]$/.test(capped) ? capped : capped + '.';
}

/**
 * Calls Claude for one transform. Short, latency-sensitive edits run at low effort. Server-side
 * fallbacks are on, so a request a safety classifier declines is retried on Anthropic's recommended
 * fallback model instead of failing outright.
 */
export class ClaudeModel implements TransformModel {
  constructor(
    private readonly client: Anthropic,
    private readonly model: string,
    private readonly timeoutMs: number,
  ) {}

  async transform(request: TransformRequest, signal?: AbortSignal): Promise<ModelOutput> {
    let response: Anthropic.Beta.BetaMessage;
    const started = Date.now();
    try {
      response = await this.client.beta.messages.create(
        {
          model: this.model,
          max_tokens: 4096,
          betas: ['server-side-fallback-2026-07-01'],
          fallbacks: 'default',
          output_config: {
            effort: 'low',
            format: { type: 'json_schema', schema: MODEL_OUTPUT_JSON_SCHEMA },
          },
          system: SYSTEM_PROMPT,
          messages: [{ role: 'user', content: buildUserMessage(request) }],
        },
        { timeout: this.timeoutMs, maxRetries: 1, signal },
      );
    } catch (error) {
      recordCall({ model: this.model, inputTokens: 0, outputTokens: 0, images: 0, latencyMs: Date.now() - started, ok: false });
      if (error instanceof Anthropic.APIUserAbortError) throw new ModelError('cancelled', 'request cancelled');
      if (error instanceof Anthropic.APIConnectionTimeoutError) throw new ModelError('timeout', 'model timed out');
      if (error instanceof Anthropic.RateLimitError) throw new ModelError('unavailable', 'model rate limited');
      if (error instanceof Anthropic.APIError) throw new ModelError('unavailable', `model error ${error.status ?? ''}`);
      throw error;
    }
    // With server-side fallbacks the answer may come from another model; price what actually ran.
    recordCall({
      model: response.model ?? this.model,
      inputTokens: response.usage?.input_tokens ?? 0,
      outputTokens: response.usage?.output_tokens ?? 0,
      images: 0,
      latencyMs: Date.now() - started,
      ok: true,
    });

    if (response.stop_reason === 'refusal') throw new ModelError('declined', 'model declined the request');
    if (response.stop_reason === 'max_tokens') throw new ModelError('invalid_output', 'model output was cut off');

    const text = response.content.find((block): block is Anthropic.Beta.BetaTextBlock => block.type === 'text');
    if (!text) throw new ModelError('invalid_output', 'model returned no text');
    let parsed: unknown;
    try {
      parsed = JSON.parse(text.text);
    } catch {
      throw new ModelError('invalid_output', 'model returned invalid JSON');
    }
    const output = ModelOutputSchema.safeParse(parsed);
    if (!output.success) throw new ModelError('invalid_output', 'model output did not match the schema');
    return { ...output.data, text: output.data.text.trim() };
  }
}

/**
 * Deterministic stand-in for local development, emulator testing and CI. It never leaves the
 * process and never runs in production (enforced in config).
 */
export class MockModel implements TransformModel {
  async transform(request: TransformRequest): Promise<ModelOutput> {
    const source = request.sourceLanguage === 'auto' ? 'en' : request.sourceLanguage;
    const text = request.text.trim();
    const anchors = request.protectedItems.filter((item) => item.kind === 'anchor').map((item) => item.text);
    let result: string;
    let findings: ModelOutput['findings'] = [];
    switch (request.action) {
      case 'fix':
      case 'cleanup':
        result = sentenceCase(
          text
            .replace(/\b(um|uh|erm)\b\s*/gi, '')
            .replace(/\bu\b/g, 'you')
            .replace(/\bi\b/g, 'I')
            .replace(/\bdont\b/g, "don't")
            .replace(/\bI name\b/g, 'My name'),
        );
        if (!/[.!?]$/.test(result)) result += '.';
        break;
      case 'shorten':
        result = text.replace(/\b(just|really|actually|basically|I think|maybe)\b\s*/gi, '').replace(/\s{2,}/g, ' ').trim();
        break;
      case 'warmer':
        result = `Hi! ${sentenceCase(text)} Thanks so much!`;
        break;
      case 'direct':
        result = sentenceCase(text.replace(/\b(I think|maybe|perhaps|just|sort of|kind of)\b\s*/gi, '').trim());
        break;
      case 'formal':
      case 'tone':
        result = sentenceCase(text.replace(/\bhey\b/gi, 'Hello').replace(/\bthx\b/gi, 'thank you').replace(/\bu\b/g, 'you'));
        break;
      case 'simplify':
        result = sentenceCase(text.split(/,\s*/).join('. '));
        break;
      case 'clarify':
        result = sentenceCase(text);
        break;
      case 'clarity':
        result = '';
        findings = /\bsoon\b/i.test(text) ? [{ text: 'soon', reason: 'Readers may expect different timing.', suggestion: 'by tomorrow' }] : [];
        break;
      case 'translate':
        result = `[${request.targetLanguage}] ${text}`;
        break;
      case 'transliterate':
        result = text.replace(/\bkasto\b/gi, 'कस्तो').replace(/\bcha\b/gi, 'छ').replace(/\bma\b/gi, 'म');
        break;
    }
    return {
      text: result,
      detected_source_language: source,
      source_language_confidence: 'high',
      notes: request.action === 'translate' ? ['Mock translation: the development server does not translate.'] : [],
      cultural_notes: request.register ? [`Mock: applied register ${request.register}.`] : [],
      anchor_renderings: request.action === 'translate' ? anchors.map((anchor) => ({ anchor, rendering: anchor })) : [],
      findings,
    };
  }
}
function sentenceCase(text: string): string {
  return text.length === 0 ? text : text[0]!.toUpperCase() + text.slice(1);
}

/** A top-to-bottom orange-to-indigo gradient as a PNG, built with zlib only (development mock). */
function gradientPng(width: number, height: number): Buffer {
  const top = [255, 170, 90];
  const bottom = [70, 50, 150];
  const raw = Buffer.alloc((width * 3 + 1) * height);
  for (let y = 0; y < height; y++) {
    const t = y / (height - 1);
    const row = y * (width * 3 + 1);
    raw[row] = 0;
    for (let x = 0; x < width; x++) {
      for (let c = 0; c < 3; c++) raw[row + 1 + x * 3 + c] = Math.round(top[c]! + (bottom[c]! - top[c]!) * t);
    }
  }
  const chunk = (type: string, data: Buffer) => {
    const length = Buffer.alloc(4);
    length.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type, 'latin1'), data]);
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(crc32(body) >>> 0);
    return Buffer.concat([length, body, crc]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header[8] = 8; // bit depth
  header[9] = 2; // RGB
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', header),
    chunk('IDAT', deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}
