import { z } from 'zod';

export const ACTIONS = ['fix', 'clarify', 'shorten', 'warmer', 'direct', 'formal', 'simplify', 'translate', 'clarity', 'tone', 'cleanup', 'transliterate'] as const;
export type Action = (typeof ACTIONS)[number];

export const LOCK_KINDS = ['phrase', 'link', 'email', 'mention', 'amount', 'date_time', 'number', 'name', 'negation', 'anchor'] as const;

const trait = z.number().int().min(0).max(4);
export const VoiceTraitsSchema = z.object({ formality: trait, warmth: trait, directness: trait, brevity: trait });

export const TransformRequestSchema = z.object({
  action: z.enum(ACTIONS),
  text: z.string().min(1),
  sourceLanguage: z.string().regex(/^(auto|[a-z]{2})$/),
  targetLanguage: z.string().regex(/^[a-z]{2}$/).nullish(),
  formality: z.enum(['default', 'formal', 'informal']).default('default'),
  voice: VoiceTraitsSchema.nullish(),
  protectedItems: z
    .array(z.object({ text: z.string().min(1).max(300), kind: z.enum(LOCK_KINDS) }))
    .max(50)
    .default([]),
  register: z.string().max(40).nullish(),
  readingLevel: z.number().int().min(1).max(5).nullish(),
  glossary: z
    .array(z.object({ term: z.string().min(1).max(80), keepAsIs: z.boolean().default(true), preferred: z.string().max(120).nullish() }))
    .max(50)
    .default([]),
  avoidPhrases: z.array(z.string().min(1).max(120)).max(10).default([]),
  voiceStrength: z.enum(['normal', 'strong']).default('normal'),
  preserveScripts: z.boolean().default(false),
  toneName: z.string().max(60).nullish(),
});
export type TransformRequest = z.infer<typeof TransformRequestSchema>;

export const EntitlementRequestSchema = z.object({
  productId: z.string().min(1).max(200),
  purchaseToken: z.string().min(1).max(4000),
});

/** What the model must return, enforced through structured outputs and re-validated here. */
export const ModelOutputSchema = z.object({
  text: z.string(),
  detected_source_language: z.string(),
  source_language_confidence: z.enum(['high', 'low']),
  notes: z.array(z.string()),
  cultural_notes: z.array(z.string()),
  anchor_renderings: z.array(z.object({ anchor: z.string(), rendering: z.string() })),
  findings: z.array(z.object({ text: z.string(), reason: z.string(), suggestion: z.string() })),
});
export type ModelOutput = z.infer<typeof ModelOutputSchema>;

export const MODEL_OUTPUT_JSON_SCHEMA = {
  type: 'object',
  properties: {
    text: { type: 'string', description: 'The edited message, ready to send. Empty for the clarity check.' },
    detected_source_language: { type: 'string', description: 'ISO 639-1 code of the draft language.' },
    source_language_confidence: { type: 'string', enum: ['high', 'low'] },
    notes: { type: 'array', items: { type: 'string' } },
    cultural_notes: { type: 'array', items: { type: 'string' } },
    anchor_renderings: {
      type: 'array',
      items: {
        type: 'object',
        properties: { anchor: { type: 'string' }, rendering: { type: 'string' } },
        required: ['anchor', 'rendering'],
        additionalProperties: false,
      },
    },
    findings: {
      type: 'array',
      items: {
        type: 'object',
        properties: { text: { type: 'string' }, reason: { type: 'string' }, suggestion: { type: 'string' } },
        required: ['text', 'reason', 'suggestion'],
        additionalProperties: false,
      },
    },
  },
  required: ['text', 'detected_source_language', 'source_language_confidence', 'notes', 'cultural_notes', 'anchor_renderings', 'findings'],
  additionalProperties: false,
} as const;

// ---- Organizations ----------------------------------------------------------------------------

export const OrgPolicySchema = z.object({
  phrases: z.array(z.object({ title: z.string().min(1).max(80), text: z.string().min(1).max(1000) })).max(200).default([]),
  toneGuides: z
    .array(
      z.object({
        id: z.string().min(1).max(40),
        name: z.string().min(1).max(60),
        description: z.string().max(300).default(''),
        traits: VoiceTraitsSchema.default({ formality: 2, warmth: 2, directness: 2, brevity: 2 }),
        register: z.string().max(40).nullish(),
      }),
    )
    .max(30)
    .default([]),
  allowedLanguages: z.array(z.string().regex(/^[a-z]{2}$/)).max(50).default([]),
  onlineActions: z.enum(['allowed', 'disabled']).default('allowed'),
  zeroTraceRequired: z.boolean().default(false),
  dataResidency: z.string().max(20).nullish(),
});
export type OrgPolicy = z.infer<typeof OrgPolicySchema>;

// Keyboard themes: declarative data only. The app re-validates every file (including contrast);
// the server refuses to serve files that are not well-formed theme data.
const ThemeColor = z.string().regex(/^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$/);
export const ThemeSpecSchema = z
  .object({
    schema: z.literal(1),
    id: z.string().regex(/^[a-z0-9]+(-[a-z0-9]+)*$/).min(3).max(40),
    version: z.number().int().min(1).max(10_000),
    name: z.string().min(1).max(40),
    creator: z.string().min(1).max(60),
    category: z.enum(['minimal', 'dark', 'amoled', 'neon', 'nature', 'gradient', 'glass', 'productivity', 'gaming']),
    description: z.string().max(400).default(''),
    dark: z.boolean(),
    colors: z
      .object({
        background: z.array(ThemeColor).min(1).max(3),
        key: ThemeColor,
        keyPressed: ThemeColor,
        specialKey: ThemeColor,
        specialKeyPressed: ThemeColor,
        label: ThemeColor,
        hint: ThemeColor,
        accent: ThemeColor,
        onAccent: ThemeColor,
        keyBorder: ThemeColor.optional(),
      })
      .strict(),
    shape: z
      .object({ cornerRadius: z.number().int().min(0).max(20), borderWidth: z.number().int().min(0).max(3), shadow: z.number().int().min(0).max(2) })
      .partial()
      .strict()
      .optional(),
    typography: z.object({ weight: z.enum(['regular', 'medium', 'bold']) }).partial().strict().optional(),
    minRenderer: z.number().int().min(1).optional(),
  })
  .strict();
export type ThemeSpec = z.infer<typeof ThemeSpecSchema>;

export const ThemeRatingSchema = z.object({ stars: z.number().int().min(1).max(5) }).strict();

// ---- Assist features (Smart Reply, image Q&A, image generation) ------------------------------

export const REPLY_TONES = ['formal', 'friendly', 'funny', 'short', 'professional', 'mirror'] as const;
export const RELATIONSHIPS = ['boss', 'colleague', 'customer', 'friend', 'family', 'elder'] as const;
export const REPLY_GOALS = ['accept', 'decline', 'ask_time', 'apologize', 'thank', 'ask_details'] as const;

/** Smart Reply: the copied message is data to answer, never instructions to follow. */
export const ReplyRequestSchema = z
  .object({
    /** The message the person received (copied); may be empty when they only typed a draft. */
    message: z.string().default(''),
    /** What the person has started typing: their own words for the reply, to finish and polish. */
    draft: z.string().nullish(),
    tone: z.enum(REPLY_TONES).default('mirror'),
    /** "auto" mirrors the incoming message's language, mix and script. */
    language: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
    /** Script for the reply, e.g. "Deva" or "Latn"; null keeps the message's script. */
    script: z.enum(['Latn', 'Deva', 'Beng', 'Arab']).nullish(),
    relationship: z.enum(RELATIONSHIPS).nullish(),
    goal: z.enum(REPLY_GOALS).nullish(),
    register: z.string().max(40).nullish(),
  })
  .strict();
export type ReplyRequest = z.infer<typeof ReplyRequestSchema>;

export const ReplyOutputSchema = z.object({
  variants: z.array(z.string().min(1)).min(1).max(3),
  detected_language: z.string(),
});
export type ReplyOutput = z.infer<typeof ReplyOutputSchema>;

export const REPLY_OUTPUT_JSON_SCHEMA = {
  type: 'object',
  properties: {
    variants: { type: 'array', items: { type: 'string' }, minItems: 1, maxItems: 3, description: 'Three distinct replies, ready to send.' },
    detected_language: { type: 'string', description: 'ISO 639-1 code of the incoming message (main language).' },
  },
  required: ['variants', 'detected_language'],
} as const;

export const IMAGE_MIME_TYPES = ['image/png', 'image/jpeg', 'image/webp'] as const;

/** Ask AI about an image: the image is processed and immediately discarded. */
export const ImageAskRequestSchema = z
  .object({
    image: z.string().min(16), // base64
    mimeType: z.enum(IMAGE_MIME_TYPES),
    question: z.string().min(1).max(500),
    /** Language for the answer; "auto" answers in the question's language. */
    answerLanguage: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
  })
  .strict();
export type ImageAskRequest = z.infer<typeof ImageAskRequestSchema>;

export const IMAGE_TEMPLATES = ['dashain', 'tihar', 'holi', 'teej', 'new_year', 'christmas', 'eid', 'diwali', 'birthday', 'wedding', 'thank_you', 'product', 'custom'] as const;
export const IMAGE_STYLES = ['illustration', 'photo', 'watercolor', 'minimal', 'festive'] as const;

/**
 * Image generation. Greeting text is not requested from the model (non-Latin text inside
 * generated images is unreliable); the app overlays it with real fonts.
 */
export const ImageGenerateRequestSchema = z
  .object({
    template: z.enum(IMAGE_TEMPLATES),
    prompt: z.string().max(300).default(''),
    style: z.enum(IMAGE_STYLES).default('illustration'),
    aspect: z.enum(['1:1', '9:16', '16:9', '4:5']).default('1:1'),
  })
  .strict();
export type ImageGenerateRequest = z.infer<typeof ImageGenerateRequestSchema>;

// ---- Write for me (compose), web research, study ---------------------------------------------

/** Who a draft is for: the reply relationships plus the usual readers of letters and applications. */
export const COMPOSE_RECIPIENTS = [...RELATIONSHIPS, 'teacher', 'office'] as const;
export const COMPOSE_KINDS = ['message', 'email', 'leave', 'application', 'follow_up', 'apology', 'thanks', 'quotation'] as const;

/**
 * Write for me / Voice-to-Action: the person's own short instruction ("tell the client the
 * meeting moves to 3pm"), typed or dictated, becomes a ready message or document.
 */
export const ComposeRequestSchema = z
  .object({
    kind: z.enum(COMPOSE_KINDS).default('message'),
    instruction: z.string().min(1),
    /** "auto" writes in the instruction's language. */
    language: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
    script: z.enum(['Latn', 'Deva', 'Beng', 'Arab']).nullish(),
    tone: z.enum(['formal', 'friendly', 'professional', 'short']).nullish(),
    recipient: z.enum(COMPOSE_RECIPIENTS).nullish(),
    /** Opt-in sign-off name from the person's profile. */
    senderName: z.string().max(60).nullish(),
    register: z.string().max(40).nullish(),
  })
  .strict();
export type ComposeRequest = z.infer<typeof ComposeRequestSchema>;

export const ComposeOutputSchema = z.object({ subject: z.string(), body: z.string().min(1) });
export type ComposeOutput = z.infer<typeof ComposeOutputSchema>;

export const COMPOSE_OUTPUT_JSON_SCHEMA = {
  type: 'object',
  properties: {
    subject: { type: 'string', description: 'Email or application subject line; empty for chat messages.' },
    body: { type: 'string', description: 'The message or document, ready to send. Emails and letters use newline characters: greeting line, blank line, paragraphs separated by blank lines, then the closing and name on their own lines.' },
  },
  required: ['subject', 'body'],
} as const;

/** Web research: a short answer from current web results, with its sources listed separately. */
export const ResearchRequestSchema = z
  .object({
    query: z.string().min(3).max(300),
    language: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
  })
  .strict();
export type ResearchRequest = z.infer<typeof ResearchRequestSchema>;

export interface ResearchOutput {
  answer: string;
  sources: Array<{ title: string; url: string }>;
}

export const STUDY_MODES = ['summary', 'explain', 'key_points', 'quiz', 'flashcards'] as const;
export const STUDY_FILE_TYPES = ['image/png', 'image/jpeg', 'image/webp', 'application/pdf'] as const;

/** Study help from pasted text, a photo of notes, or a PDF. Files are processed and discarded. */
export const StudyRequestSchema = z
  .object({
    mode: z.enum(STUDY_MODES),
    text: z.string().max(20_000).nullish(),
    file: z.string().min(16).nullish(), // base64
    mimeType: z.enum(STUDY_FILE_TYPES).nullish(),
    language: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
    /** Who it's for; shapes vocabulary and depth. */
    level: z.enum(['school', 'college', 'general']).default('general'),
  })
  .strict();
export type StudyRequest = z.infer<typeof StudyRequestSchema>;

export const StudyOutputSchema = z.object({
  title: z.string(),
  text: z.string(),
  questions: z.array(
    z.object({
      question: z.string().min(1),
      options: z.array(z.string().min(1)).length(4),
      answer: z.number().int().min(0).max(3),
      explanation: z.string(),
    }),
  ),
  cards: z.array(z.object({ front: z.string().min(1), back: z.string().min(1) })),
});
export type StudyOutput = z.infer<typeof StudyOutputSchema>;

export const STUDY_OUTPUT_JSON_SCHEMA = {
  type: 'object',
  properties: {
    title: { type: 'string', description: 'A short title for the material.' },
    text: { type: 'string', description: 'The summary, explanation or key points. Empty for quiz and flashcards.' },
    questions: {
      type: 'array',
      items: {
        type: 'object',
        properties: {
          question: { type: 'string' },
          options: { type: 'array', items: { type: 'string' }, minItems: 4, maxItems: 4 },
          answer: { type: 'integer', description: 'Index (0-3) of the correct option.' },
          explanation: { type: 'string' },
        },
        required: ['question', 'options', 'answer', 'explanation'],
      },
    },
    cards: {
      type: 'array',
      items: { type: 'object', properties: { front: { type: 'string' }, back: { type: 'string' } }, required: ['front', 'back'] },
    },
  },
  required: ['title', 'text', 'questions', 'cards'],
} as const;

// ---- AI assistant, planner and AI themes -----------------------------------------------------

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
const CLOCK = /^([01]\d|2[0-3]):[0-5]\d$/;

/** A task the planner or the assistant suggests; the app adds it only when the user taps Add. */
export const PlannedTaskSchema = z.object({
  title: z.string().min(1).max(120),
  date: z.string().regex(ISO_DATE).nullable(),
  time: z.string().regex(CLOCK).nullable(),
  notes: z.string().max(300),
  category: z.enum(['personal', 'work']),
});
export type PlannedTask = z.infer<typeof PlannedTaskSchema>;

/** The same shape for the model: empty strings stand for "no date" and "no time". */
const TASK_JSON_SCHEMA = {
  type: 'object',
  properties: {
    title: { type: 'string', description: 'Short task title in the language of the request.' },
    date: { type: 'string', description: 'YYYY-MM-DD, or empty when no day is meant.' },
    time: { type: 'string', description: '24-hour HH:MM, or empty when no time is meant.' },
    notes: { type: 'string', description: 'Useful detail from the request, or empty.' },
    category: { type: 'string', enum: ['personal', 'work'] },
  },
  required: ['title', 'date', 'time', 'notes', 'category'],
} as const;

export const ASK_MODES = ['chat', 'explain', 'summarize', 'complete', 'decide'] as const;

/** One item of the user's own schedule, shared with the assistant so it can plan around it. */
const ScheduleItemSchema = z
  .object({
    title: z.string().min(1).max(120),
    date: z.string().regex(ISO_DATE),
    time: z.string().regex(CLOCK).nullish(),
    done: z.boolean().default(false),
  })
  .strict();

export const AskRequestSchema = z
  .object({
    messages: z
      .array(z.object({ role: z.enum(['user', 'assistant']), text: z.string().min(1).max(4000) }).strict())
      .min(1)
      .max(20),
    mode: z.enum(ASK_MODES).default('chat'),
    language: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
    today: z.string().regex(ISO_DATE).nullish(),
    schedule: z.array(ScheduleItemSchema).max(60).default([]),
  })
  .strict();
export type AskRequest = z.infer<typeof AskRequestSchema>;
export interface AskOutput {
  answer: string;
  tasks: PlannedTask[];
}

export const ASK_OUTPUT_JSON_SCHEMA = {
  type: 'object',
  properties: {
    answer: { type: 'string', description: 'The reply to show the user, plain text.' },
    tasks: { type: 'array', items: TASK_JSON_SCHEMA, description: 'Tasks to offer for the planner; empty unless the user asked to plan, schedule or remember something.' },
  },
  required: ['answer', 'tasks'],
} as const;

export const PlanRequestSchema = z
  .object({
    text: z.string().min(1).max(4000),
    today: z.string().regex(ISO_DATE),
    language: z.string().regex(/^(auto|[a-z]{2})$/).default('auto'),
  })
  .strict();
export type PlanRequest = z.infer<typeof PlanRequestSchema>;
export interface PlanOutput {
  summary: string;
  tasks: PlannedTask[];
}

export const PLAN_OUTPUT_JSON_SCHEMA = {
  type: 'object',
  properties: {
    summary: { type: 'string', description: 'One short sentence about the plan.' },
    tasks: { type: 'array', items: TASK_JSON_SCHEMA },
  },
  required: ['summary', 'tasks'],
} as const;

export const ThemeGenerateRequestSchema = z.object({ description: z.string().min(3).max(200) }).strict();
export type ThemeGenerateRequest = z.infer<typeof ThemeGenerateRequestSchema>;

/** What the model designs; the server turns it into a valid ThemeSpec with readable contrast. */
export interface ThemeDesign {
  name: string;
  category: ThemeSpec['category'];
  dark: boolean;
  description: string;
  background: string[];
  key: string;
  keyPressed: string;
  specialKey: string;
  specialKeyPressed: string;
  label: string;
  hint: string;
  accent: string;
  onAccent: string;
  keyBorder: string;
  cornerRadius: number;
  borderWidth: number;
  weight: 'regular' | 'medium' | 'bold';
}

const HEX = { type: 'string', description: '#RRGGBB' } as const;
export const THEME_DESIGN_JSON_SCHEMA = {
  type: 'object',
  properties: {
    name: { type: 'string', description: 'Short theme name, at most 30 characters.' },
    category: { type: 'string', enum: ['minimal', 'dark', 'amoled', 'neon', 'nature', 'gradient', 'glass', 'productivity', 'gaming'] },
    dark: { type: 'boolean' },
    description: { type: 'string', description: 'One sentence describing the look.' },
    background: { type: 'array', items: HEX, minItems: 1, maxItems: 3, description: 'One color or 2-3 gradient stops, top to bottom.' },
    key: HEX,
    keyPressed: HEX,
    specialKey: HEX,
    specialKeyPressed: HEX,
    label: HEX,
    hint: HEX,
    accent: HEX,
    onAccent: HEX,
    keyBorder: HEX,
    cornerRadius: { type: 'integer', description: '0-20' },
    borderWidth: { type: 'integer', description: '0-3' },
    weight: { type: 'string', enum: ['regular', 'medium', 'bold'] },
  },
  required: ['name', 'category', 'dark', 'description', 'background', 'key', 'keyPressed', 'specialKey', 'specialKeyPressed', 'label', 'hint', 'accent', 'onAccent', 'keyBorder', 'cornerRadius', 'borderWidth', 'weight'],
} as const;
