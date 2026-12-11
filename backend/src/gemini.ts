import {
  ASK_SYSTEM_PROMPT,
  buildAskContents,
  buildPlanText,
  buildThemeText,
  PLAN_SYSTEM_PROMPT,
  THEME_SYSTEM_PROMPT,
  buildComposeMessage,
  buildImageAskText,
  buildImagePrompt,
  buildReplyMessage,
  buildResearchText,
  buildStudyText,
  COMPOSE_SYSTEM_PROMPT,
  IMAGE_ASK_SYSTEM_PROMPT,
  plainText,
  REPLY_SYSTEM_PROMPT,
  RESEARCH_SYSTEM_PROMPT,
  STUDY_SYSTEM_PROMPT,
} from './assistPrompts.js';
import { ModelError, normalizeTasks, type AssistModel, type GeneratedImage, type TransformModel } from './model.js';
import { buildUserMessage, SYSTEM_PROMPT } from './prompts.js';
import { chain } from './routing.js';
import { recordCall } from './telemetry.js';
import {
  ASK_OUTPUT_JSON_SCHEMA,
  PLAN_OUTPUT_JSON_SCHEMA,
  THEME_DESIGN_JSON_SCHEMA,
  type AskOutput,
  type AskRequest,
  type PlanOutput,
  type PlanRequest,
  type ThemeDesign,
  type ThemeGenerateRequest,
  COMPOSE_OUTPUT_JSON_SCHEMA,
  ComposeOutputSchema,
  MODEL_OUTPUT_JSON_SCHEMA,
  ModelOutputSchema,
  REPLY_OUTPUT_JSON_SCHEMA,
  ReplyOutputSchema,
  STUDY_OUTPUT_JSON_SCHEMA,
  StudyOutputSchema,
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

const API = 'https://generativelanguage.googleapis.com/v1beta';
const BLOCKED_FINISH = new Set(['SAFETY', 'PROHIBITED_CONTENT', 'BLOCKLIST', 'SPII', 'IMAGE_SAFETY', 'IMAGE_PROHIBITED_CONTENT', 'RECITATION']);
/** Fast-tier edits and replies don't need reasoning; minimal thinking measured fastest. */
const FAST = { thinkingConfig: { thinkingLevel: 'minimal' } };

type Part = { text?: string; inlineData?: { mimeType: string; data: string } };
type GenerateResponse = {
  candidates?: Array<{
    content?: { parts?: Part[] };
    finishReason?: string;
    groundingMetadata?: { groundingChunks?: Array<{ web?: { uri?: string; title?: string } }> };
  }>;
  promptFeedback?: { blockReason?: string };
  usageMetadata?: { promptTokenCount?: number; candidatesTokenCount?: number; thoughtsTokenCount?: number };
};

/**
 * Gemini API over REST (generateContent). The key stays on the server; requests never include
 * anything but the text, image or file the user chose to send.
 */
export class GeminiModel implements TransformModel, AssistModel {
  constructor(
    private readonly apiKey: string,
    private readonly textModel: string,
    private readonly imageModel: string,
    private readonly timeoutMs: number,
    private readonly fetchImpl: typeof fetch = fetch,
    /** Reasoning tier for study help; defaults to the fast model. */
    private readonly reasoningModel: string = textModel,
    /** Tried once when the fast model is overloaded or unreachable. */
    private readonly fallbackModel: string | null = null,
  ) {}

  /** The fast tier: edits, replies, chat, plans and image questions. */
  private get fast(): string[] {
    return chain(this.textModel, this.fallbackModel);
  }

  async transform(request: TransformRequest, signal?: AbortSignal): Promise<ModelOutput> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildUserMessage(request) }] }],
        generationConfig: { responseMimeType: 'application/json', responseJsonSchema: MODEL_OUTPUT_JSON_SCHEMA, temperature: 0.3, maxOutputTokens: 4096, ...FAST },
      },
      this.timeoutMs,
      signal,
    );
    const output = ModelOutputSchema.safeParse(parseJson(textOf(response)));
    if (!output.success) throw new ModelError('invalid_output', 'model output did not match the schema');
    return { ...output.data, text: output.data.text.trim() };
  }

  async reply(request: ReplyRequest, signal?: AbortSignal): Promise<ReplyOutput> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: REPLY_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildReplyMessage(request) }] }],
        generationConfig: { responseMimeType: 'application/json', responseJsonSchema: REPLY_OUTPUT_JSON_SCHEMA, temperature: 0.6, maxOutputTokens: 1024, ...FAST },
      },
      this.timeoutMs,
      signal,
    );
    const output = ReplyOutputSchema.safeParse(parseJson(textOf(response)));
    if (!output.success) throw new ModelError('invalid_output', 'replies did not match the schema');
    const variants = output.data.variants.map((v) => v.trim().replace(/^["“]|["”]$/g, '')).filter(Boolean);
    if (variants.length === 0) throw new ModelError('invalid_output', 'no replies');
    return { variants, detected_language: output.data.detected_language.toLowerCase() };
  }

  async compose(request: ComposeRequest, signal?: AbortSignal): Promise<ComposeOutput> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: COMPOSE_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildComposeMessage(request) }] }],
        generationConfig: { responseMimeType: 'application/json', responseJsonSchema: COMPOSE_OUTPUT_JSON_SCHEMA, temperature: 0.5, maxOutputTokens: 2048, ...FAST },
      },
      this.timeoutMs,
      signal,
    );
    const output = ComposeOutputSchema.safeParse(parseJson(textOf(response)));
    if (!output.success) throw new ModelError('invalid_output', 'draft did not match the schema');
    return { subject: plainText(output.data.subject), body: plainText(output.data.body) };
  }

  async research(request: ResearchRequest, signal?: AbortSignal): Promise<ResearchOutput> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: RESEARCH_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildResearchText(request) }] }],
        tools: [{ google_search: {} }],
        generationConfig: { temperature: 0.2, maxOutputTokens: 1024 },
      },
      this.timeoutMs * 2,
      signal,
    );
    const answer = plainText(textOf(response));
    if (!answer) throw new ModelError('invalid_output', 'empty answer');
    const seen = new Set<string>();
    const sources = (response.candidates?.[0]?.groundingMetadata?.groundingChunks ?? [])
      .map((chunk) => chunk.web)
      .filter((web): web is { uri: string; title?: string } => typeof web?.uri === 'string' && /^https:\/\//.test(web.uri))
      .filter((web) => !seen.has(web.title ?? web.uri) && seen.add(web.title ?? web.uri) !== undefined)
      .slice(0, 5)
      .map((web) => ({ title: (web.title ?? new URL(web.uri).hostname).slice(0, 120), url: web.uri }));
    return { answer, sources };
  }

  async study(request: StudyRequest, signal?: AbortSignal): Promise<StudyOutput> {
    const parts: Part[] = [];
    if (request.file && request.mimeType) parts.push({ inlineData: { mimeType: request.mimeType, data: request.file } });
    parts.push({ text: buildStudyText(request) });
    const body = {
      systemInstruction: { parts: [{ text: STUDY_SYSTEM_PROMPT }] },
      contents: [{ role: 'user', parts }],
      generationConfig: { responseMimeType: 'application/json', responseJsonSchema: STUDY_OUTPUT_JSON_SCHEMA, temperature: 0.4, maxOutputTokens: 8192 },
    };
    // The reasoning model is often overloaded on the free tier; the fast model still gives a good study set.
    const response = await this.generate(chain(this.reasoningModel, this.textModel), body, Math.max(this.timeoutMs * 3, 60_000), signal);
    const output = StudyOutputSchema.safeParse(parseJson(textOf(response)));
    if (!output.success) throw new ModelError('invalid_output', 'study set did not match the schema');
    return { ...output.data, title: output.data.title.trim(), text: plainText(output.data.text) };
  }

  async ask(request: AskRequest, signal?: AbortSignal): Promise<AskOutput> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: ASK_SYSTEM_PROMPT }] },
        contents: buildAskContents(request),
        generationConfig: {
          responseMimeType: 'application/json',
          responseJsonSchema: ASK_OUTPUT_JSON_SCHEMA,
          temperature: request.mode === 'complete' ? 0.6 : 0.5,
          maxOutputTokens: 4096,
          // Completing a sentence from the keyboard must be quick; conversation can think a little.
          ...(request.mode === 'complete' ? FAST : {}),
        },
      },
      this.timeoutMs * 2,
      signal,
    );
    const output = parseJson(textOf(response)) as { answer?: unknown; tasks?: unknown };
    const answer = typeof output.answer === 'string' ? plainText(output.answer) : '';
    if (!answer) throw new ModelError('invalid_output', 'empty answer');
    return { answer, tasks: normalizeTasks(output.tasks) };
  }

  async plan(request: PlanRequest, signal?: AbortSignal): Promise<PlanOutput> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: PLAN_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildPlanText(request) }] }],
        generationConfig: { responseMimeType: 'application/json', responseJsonSchema: PLAN_OUTPUT_JSON_SCHEMA, temperature: 0.2, maxOutputTokens: 2048, ...FAST },
      },
      // Planning reads dates and times carefully; the free tier can take well over the edit timeout.
      this.timeoutMs * 2,
      signal,
    );
    const output = parseJson(textOf(response)) as { summary?: unknown; tasks?: unknown };
    return { summary: typeof output.summary === 'string' ? plainText(output.summary) : '', tasks: normalizeTasks(output.tasks) };
  }

  async designTheme(request: ThemeGenerateRequest, signal?: AbortSignal): Promise<ThemeDesign> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: THEME_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ text: buildThemeText(request) }] }],
        generationConfig: { responseMimeType: 'application/json', responseJsonSchema: THEME_DESIGN_JSON_SCHEMA, temperature: 0.7, maxOutputTokens: 1024, ...FAST },
      },
      this.timeoutMs * 2,
      signal,
    );
    const design = parseJson(textOf(response)) as ThemeDesign;
    if (!design || typeof design !== 'object' || typeof design.key !== 'string') throw new ModelError('invalid_output', 'theme did not match the schema');
    return design;
  }

  async askImage(request: ImageAskRequest, signal?: AbortSignal): Promise<string> {
    const response = await this.generate(
      this.fast,
      {
        systemInstruction: { parts: [{ text: IMAGE_ASK_SYSTEM_PROMPT }] },
        contents: [{ role: 'user', parts: [{ inlineData: { mimeType: request.mimeType, data: request.image } }, { text: buildImageAskText(request) }] }],
        generationConfig: { temperature: 0.4, maxOutputTokens: 1024 },
      },
      this.timeoutMs * 2,
      signal,
    );
    const answer = plainText(textOf(response));
    if (!answer) throw new ModelError('invalid_output', 'empty answer');
    return answer;
  }

  async generateImage(request: ImageGenerateRequest, signal?: AbortSignal): Promise<GeneratedImage> {
    const response = await this.generate(
      [this.imageModel],
      {
        contents: [{ role: 'user', parts: [{ text: buildImagePrompt(request) }] }],
        generationConfig: { responseModalities: ['IMAGE'], imageConfig: { aspectRatio: request.aspect } },
      },
      Math.max(this.timeoutMs * 3, 60_000),
      signal,
    );
    const image = response.candidates?.[0]?.content?.parts?.find((part) => part.inlineData)?.inlineData;
    if (!image) throw new ModelError('declined', 'no image returned');
    return { mimeType: image.mimeType, data: image.data };
  }

  /**
   * Tries each model in turn while the previous one is overloaded or unreachable; any other error
   * (declined, invalid output, billing) is final. Every attempt is recorded for cost and latency.
   */
  private async generate(models: string[], body: unknown, timeoutMs: number, signal?: AbortSignal): Promise<GenerateResponse> {
    const deadline = Date.now() + timeoutMs;
    for (let i = 0; ; i++) {
      const last = i === models.length - 1;
      // With a model to fall back to, the first one gets 60% of the time, so a stalled call
      // (common on busy free tiers) still leaves room for the next model within the same budget.
      const budget = last ? deadline - Date.now() : Math.round(timeoutMs * 0.6);
      try {
        return await this.attempt(models[i]!, body, Math.max(budget, 1000), signal);
      } catch (error) {
        const retryable = error instanceof ModelError && (error.kind === 'unavailable' || error.kind === 'timeout');
        if (last || !retryable || signal?.aborted || deadline - Date.now() < timeoutMs * 0.25) throw error;
      }
    }
  }

  private async attempt(model: string, body: unknown, timeoutMs: number, signal?: AbortSignal): Promise<GenerateResponse> {
    const started = Date.now();
    try {
      const json = await this.request(model, body, timeoutMs, signal);
      const usage = json.usageMetadata ?? {};
      recordCall({
        model,
        inputTokens: usage.promptTokenCount ?? 0,
        outputTokens: (usage.candidatesTokenCount ?? 0) + (usage.thoughtsTokenCount ?? 0),
        images: (json.candidates?.[0]?.content?.parts ?? []).filter((part) => part.inlineData).length,
        latencyMs: Date.now() - started,
        ok: true,
      });
      return json;
    } catch (error) {
      recordCall({ model, inputTokens: 0, outputTokens: 0, images: 0, latencyMs: Date.now() - started, ok: false });
      throw error;
    }
  }

  private async request(model: string, body: unknown, timeoutMs: number, signal?: AbortSignal): Promise<GenerateResponse> {
    const timeout = AbortSignal.timeout(timeoutMs);
    let res: Response;
    try {
      res = await this.fetchImpl(`${API}/models/${encodeURIComponent(model)}:generateContent`, {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-goog-api-key': this.apiKey },
        body: JSON.stringify(body),
        signal: signal ? AbortSignal.any([signal, timeout]) : timeout,
      });
    } catch (error) {
      if (signal?.aborted) throw new ModelError('cancelled', 'request cancelled');
      if (timeout.aborted) throw new ModelError('timeout', 'model timed out');
      throw new ModelError('unavailable', `network error: ${(error as Error).message}`);
    }
    if (!res.ok) {
      const detail = await res.text().catch(() => '');
      // The free tier allows zero image requests: "limit: 0" means billing must be enabled.
      if (res.status === 429 && /limit: 0\b/.test(detail)) throw new ModelError('not_enabled', 'model needs billing on this API key');
      // A feature the key's plan doesn't include (Google Search grounding on the free tier) is refused with a
      // bare 429 that has no quota or retry details; real rate limits always carry them.
      if (res.status === 429 && !/QuotaFailure|RetryInfo|retryDelay/.test(detail)) throw new ModelError('not_enabled', 'feature needs billing on this API key');
      if (res.status === 429) throw new ModelError('unavailable', 'model rate limited');
      if (res.status === 400 && /safety|blocked/i.test(detail)) throw new ModelError('declined', 'request blocked');
      throw new ModelError('unavailable', `model error ${res.status}`);
    }
    const json = (await res.json()) as GenerateResponse;
    if (json.promptFeedback?.blockReason) throw new ModelError('declined', 'request blocked');
    const finish = json.candidates?.[0]?.finishReason;
    if (finish && BLOCKED_FINISH.has(finish)) throw new ModelError('declined', `blocked: ${finish}`);
    if (finish === 'MAX_TOKENS') throw new ModelError('invalid_output', 'model output was cut off');
    return json;
  }
}

function textOf(response: GenerateResponse): string {
  return (response.candidates?.[0]?.content?.parts ?? []).map((part) => part.text ?? '').join('');
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    throw new ModelError('invalid_output', 'model returned invalid JSON');
  }
}
