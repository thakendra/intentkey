import { createHmac } from 'node:crypto';
import { mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { z } from 'zod';
import { costOf, FEATURES, type Feature, type Price } from './routing.js';
import type { CallRecord } from './telemetry.js';

/**
 * Product metrics without content: what people use, whether it works and what it costs.
 *
 * - Daily reports come from the app only when the user opted in to "Help improve IntentKey". They
 *   hold counts (keyboard sessions, AI actions per feature, onboarding step), never text.
 * - AI call records are made by the server for every online action: feature, model, tokens, time,
 *   outcome. They feed the spending cap and the cost per active user.
 * - Install ids are stored only as keyed hashes, so the metrics file can't be tied to a token.
 */

const DAY = /^\d{4}-\d{2}-\d{2}$/;
export const ONBOARDING_STEPS = ['welcome', 'how', 'languages', 'voice', 'privacy', 'enable', 'test', 'done'] as const;
export const FEEDBACK_CATEGORIES = ['bug', 'idea', 'ai_quality', 'keyboard', 'other'] as const;

const count = z.number().int().min(0).max(1_000_000);
const Outcomes = z.object({ ok: count, failed: count }).strict();

export const DailyReportSchema = z
  .object({
    day: z.string().regex(DAY),
    appVersion: z.string().min(1).max(20),
    keyboardEnabled: z.boolean(),
    keyboardSelected: z.boolean(),
    onboardingStep: z.enum(ONBOARDING_STEPS),
    appOpens: count,
    /** Times the keyboard was shown in any app. */
    keyboardSessions: count,
    /** Keyboard sessions with at least one key typed: real keyboard use, not just a glance. */
    typingSessions: count,
    aiActions: z.partialRecord(z.enum(FEATURES), Outcomes).default({}),
    offerShown: count.default(0),
    offerTapped: count.default(0),
    /** Crash signatures: exception class and IntentKey stack frames only, never messages. */
    crashes: z.array(z.object({ signature: z.string().min(1).max(400), count: z.number().int().min(1).max(1000) }).strict()).max(20).default([]),
  })
  .strict();
export type DailyReport = z.infer<typeof DailyReportSchema>;

export const FeedbackSchema = z
  .object({
    rating: z.number().int().min(1).max(5),
    category: z.enum(FEEDBACK_CATEGORIES),
    message: z.string().max(2000).default(''),
    appVersion: z.string().max(20).nullish(),
    androidVersion: z.string().max(20).nullish(),
    device: z.string().max(60).nullish(),
  })
  .strict();
export type FeedbackInput = z.infer<typeof FeedbackSchema>;

export const AiFeedbackSchema = z.object({ feature: z.enum(FEATURES), helpful: z.boolean() }).strict();

interface FeatureDay {
  calls: number;
  ok: number;
  /** Up to [MAX_LATENCIES] request times (ms) for percentiles. */
  latencies: number[];
  inputTokens: number;
  outputTokens: number;
  cost: number;
  fallbacks: number;
  errors: Record<string, number>;
  up: number;
  down: number;
}

interface InstallRecord {
  first: string;
  reports: Record<string, DailyReport>;
  /** Server-side AI use per day: actions and estimated cost (USD). */
  ai: Record<string, { actions: number; cost: number }>;
  converted?: string;
}

interface State {
  installs: Record<string, InstallRecord>;
  features: Record<string, Partial<Record<Feature, FeatureDay>>>;
  crashes: Record<string, { count: number; lastDay: string; appVersion: string }>;
  feedback: Array<FeedbackInput & { at: string }>;
}

const MAX_LATENCIES = 500;
const KEEP_DAYS = 120;
const MAX_FEEDBACK = 500;

export class MetricsStore {
  private state: State = { installs: {}, features: {}, crashes: {}, feedback: [] };
  private saveTimer: NodeJS.Timeout | null = null;

  constructor(
    private readonly salt: string,
    private readonly prices: Record<string, Price>,
    private readonly file: string | null = null,
  ) {
    if (file) {
      try {
        this.state = { ...this.state, ...(JSON.parse(readFileSync(file, 'utf8')) as State) };
      } catch {
        // No metrics yet, or an unreadable file: start fresh rather than fail to boot.
      }
    }
  }

  private key(installId: string): string {
    return createHmac('sha256', this.salt).update(installId).digest('base64url').slice(0, 22);
  }

  private install(installId: string, day: string): InstallRecord {
    const key = this.key(installId);
    const record = (this.state.installs[key] ??= { first: day, reports: {}, ai: {} });
    if (day < record.first) record.first = day;
    return record;
  }

  recordInstall(installId: string, day: string) {
    this.install(installId, day);
    this.save();
  }

  /** The app sends today's running totals; a later report for the same day replaces the earlier one. */
  recordDailyReport(installId: string, report: DailyReport) {
    const record = this.install(installId, report.day);
    const previous = record.reports[report.day];
    record.reports[report.day] = report;
    for (const crash of report.crashes) {
      const before = previous?.crashes.find((c) => c.signature === crash.signature)?.count ?? 0;
      const entry = (this.state.crashes[crash.signature] ??= { count: 0, lastDay: report.day, appVersion: report.appVersion });
      entry.count += Math.max(0, crash.count - before);
      entry.lastDay = report.day > entry.lastDay ? report.day : entry.lastDay;
      entry.appVersion = report.appVersion;
    }
    this.prune(report.day);
    this.save();
  }

  /** Records one online action and returns its estimated cost. */
  recordAi(installId: string | null, day: string, feature: Feature, calls: CallRecord[], ok: boolean, latencyMs: number, errorKind?: string): number {
    const cost = calls.reduce((sum, call) => sum + costOf(call.model, call, this.prices), 0);
    const daily = (this.state.features[day] ??= {});
    const f = (daily[feature] ??= { calls: 0, ok: 0, latencies: [], inputTokens: 0, outputTokens: 0, cost: 0, fallbacks: 0, errors: {}, up: 0, down: 0 });
    f.calls += 1;
    if (ok) f.ok += 1;
    else if (errorKind) f.errors[errorKind] = (f.errors[errorKind] ?? 0) + 1;
    if (f.latencies.length < MAX_LATENCIES) f.latencies.push(Math.round(latencyMs));
    else f.latencies[Math.floor(Math.random() * MAX_LATENCIES)] = Math.round(latencyMs);
    f.inputTokens += calls.reduce((s, c) => s + c.inputTokens, 0);
    f.outputTokens += calls.reduce((s, c) => s + c.outputTokens, 0);
    f.cost += cost;
    if (calls.length > 1) f.fallbacks += 1;
    if (installId) {
      const record = this.install(installId, day);
      const ai = (record.ai[day] ??= { actions: 0, cost: 0 });
      if (ok) ai.actions += 1;
      ai.cost += cost;
    }
    this.save();
    return cost;
  }

  /** Estimated AI spend for the install today (USD), for the daily spending cap. */
  installCost(installId: string, day: string): number {
    return this.state.installs[this.key(installId)]?.ai[day]?.cost ?? 0;
  }

  recordAiFeedback(day: string, feature: Feature, helpful: boolean) {
    const daily = (this.state.features[day] ??= {});
    const f = (daily[feature] ??= { calls: 0, ok: 0, latencies: [], inputTokens: 0, outputTokens: 0, cost: 0, fallbacks: 0, errors: {}, up: 0, down: 0 });
    if (helpful) f.up += 1;
    else f.down += 1;
    this.save();
  }

  addFeedback(feedback: FeedbackInput, at: string) {
    this.state.feedback.unshift({ ...feedback, at });
    this.state.feedback.length = Math.min(this.state.feedback.length, MAX_FEEDBACK);
    this.save();
  }

  recordConversion(installId: string, day: string) {
    const record = this.install(installId, day);
    record.converted ??= day;
    this.save();
  }

  deleteInstall(installId: string) {
    delete this.state.installs[this.key(installId)];
    this.save();
  }

  /** Everything the operator dashboard shows, computed for [today]. */
  dashboard(today: string, targets: Targets = DEFAULT_TARGETS): Dashboard {
    const installs = Object.values(this.state.installs);
    const reported = installs.filter((i) => Object.keys(i.reports).length > 0);
    const latest = (i: InstallRecord) => {
      const days = Object.keys(i.reports).sort();
      return days.length ? i.reports[days[days.length - 1]!]! : null;
    };
    const stepReached = (i: InstallRecord, step: (typeof ONBOARDING_STEPS)[number]) =>
      Object.values(i.reports).some((r) => ONBOARDING_STEPS.indexOf(r.onboardingStep) >= ONBOARDING_STEPS.indexOf(step));
    const funnel = ONBOARDING_STEPS.map((step) => ({ step, installs: reported.filter((i) => stepReached(i, step)).length }));
    const enabled = reported.filter((i) => latest(i)?.keyboardEnabled).length;
    const selected = reported.filter((i) => latest(i)?.keyboardSelected).length;
    const typed = (i: InstallRecord, day: string) => (i.reports[day]?.typingSessions ?? 0) > 0;
    const anyAi = (i: InstallRecord) => Object.values(i.ai).some((a) => a.actions > 0) || Object.values(i.reports).some((r) => Object.values(r.aiActions).some((o) => (o?.ok ?? 0) > 0));

    const retention = [1, 7, 28].map((n) => {
      // Cohorts old enough to have reached day n; activity means typing with the keyboard that day.
      const cohort = reported.filter((i) => addDays(i.first, n) <= today);
      const kept = cohort.filter((i) => typed(i, addDays(i.first, n)));
      return { day: n, cohort: cohort.length, retained: kept.length, rate: ratio(kept.length, cohort.length) };
    });

    const last7 = Array.from({ length: 7 }, (_, k) => addDays(today, -k));
    const weeklyKeyboard = reported.filter((i) => last7.some((d) => typed(i, d)));
    const weeklyActive = installs.filter((i) => last7.some((d) => typed(i, d) || (i.reports[d]?.appOpens ?? 0) > 0 || (i.ai[d]?.actions ?? 0) > 0));
    const weekAi = installs.reduce((sum, i) => sum + last7.reduce((s, d) => s + (i.ai[d]?.actions ?? 0), 0), 0);
    const weekCost = installs.reduce((sum, i) => sum + last7.reduce((s, d) => s + (i.ai[d]?.cost ?? 0), 0), 0);

    const features = FEATURES.map((feature) => {
      const days = last7.map((d) => this.state.features[d]?.[feature]).filter((f): f is FeatureDay => Boolean(f));
      const calls = days.reduce((s, f) => s + f.calls, 0);
      const ok = days.reduce((s, f) => s + f.ok, 0);
      const latencies = days.flatMap((f) => f.latencies).sort((a, b) => a - b);
      const errors: Record<string, number> = {};
      for (const f of days) for (const [k, v] of Object.entries(f.errors)) errors[k] = (errors[k] ?? 0) + v;
      const up = days.reduce((s, f) => s + f.up, 0);
      const down = days.reduce((s, f) => s + f.down, 0);
      return {
        feature,
        calls,
        successRate: ratio(ok, calls),
        p50: percentile(latencies, 0.5),
        p90: percentile(latencies, 0.9),
        cost: round(days.reduce((s, f) => s + f.cost, 0), 4),
        costPerCall: calls ? round(days.reduce((s, f) => s + f.cost, 0) / calls, 5) : null,
        fallbacks: days.reduce((s, f) => s + f.fallbacks, 0),
        errors,
        helpful: ratio(up, up + down),
        ratings: up + down,
      };
    }).filter((f) => f.calls > 0 || f.ratings > 0);
    const totalCalls = features.reduce((s, f) => s + f.calls, 0);
    const okCalls = features.reduce((s, f) => s + Math.round((f.successRate ?? 0) * f.calls), 0);

    const offers = installs.reduce(
      (acc, i) => {
        const shown = Object.values(i.reports).reduce((s, r) => s + r.offerShown, 0);
        const tapped = Object.values(i.reports).reduce((s, r) => s + r.offerTapped, 0);
        return { shown: acc.shown + (shown > 0 ? 1 : 0), tapped: acc.tapped + (tapped > 0 ? 1 : 0), paid: acc.paid + (i.converted ? 1 : 0) };
      },
      { shown: 0, tapped: 0, paid: 0 },
    );

    const onboardingRate = ratio(funnel.find((f) => f.step === 'done')!.installs, reported.length);
    const d7 = retention.find((r) => r.day === 7)!.rate;
    const d28 = retention.find((r) => r.day === 28)!.rate;
    const successRate = ratio(okCalls, totalCalls);

    return {
      generatedFor: today,
      installs: installs.length,
      reportingInstalls: reported.length,
      funnel,
      activation: { enabled, selected, enabledRate: ratio(enabled, reported.length), selectedRate: ratio(selected, reported.length) },
      firstAiAction: { installs: installs.filter(anyAi).length, rate: ratio(installs.filter(anyAi).length, installs.length) },
      retention,
      weekly: {
        keyboardUsers: weeklyKeyboard.length,
        activeUsers: weeklyActive.length,
        aiActions: weekAi,
        aiActionsPerActiveUser: weeklyActive.length ? round(weekAi / weeklyActive.length, 2) : null,
        aiCost: round(weekCost, 5),
        aiCostPerActiveUser: weeklyActive.length ? round(weekCost / weeklyActive.length, 5) : null,
      },
      features,
      monetization: { ...offers, conversionRate: ratio(offers.paid, installs.length), offerConversion: ratio(offers.paid, offers.shown) },
      crashes: Object.entries(this.state.crashes)
        .map(([signature, c]) => ({ signature, ...c }))
        .sort((a, b) => b.count - a.count)
        .slice(0, 15),
      feedback: this.state.feedback.slice(0, 50),
      targets: [
        { name: 'Onboarding completion', target: targets.onboarding, actual: onboardingRate },
        { name: 'Day-7 retention', target: targets.d7, actual: d7 },
        { name: 'Day-28 retention', target: targets.d28, actual: d28 },
        { name: 'Core AI action success', target: targets.aiSuccess, actual: successRate },
      ],
    };
  }

  private prune(today: string) {
    const oldest = addDays(today, -KEEP_DAYS);
    for (const day of Object.keys(this.state.features)) if (day < oldest) delete this.state.features[day];
    for (const record of Object.values(this.state.installs)) {
      for (const day of Object.keys(record.reports)) if (day < oldest) delete record.reports[day];
      for (const day of Object.keys(record.ai)) if (day < oldest) delete record.ai[day];
    }
  }

  /** Writes the file at most every two seconds; a crash loses at most that much. */
  private save() {
    if (!this.file || this.saveTimer) return;
    this.saveTimer = setTimeout(() => {
      this.saveTimer = null;
      this.flush();
    }, 2000);
    this.saveTimer.unref?.();
  }

  flush() {
    if (!this.file) return;
    mkdirSync(dirname(this.file), { recursive: true });
    const partial = `${this.file}.part`;
    writeFileSync(partial, JSON.stringify(this.state));
    renameSync(partial, this.file);
  }
}

export interface Targets {
  onboarding: number;
  d7: number;
  d28: number;
  aiSuccess: number;
}

/** Internal goals to test against, not industry benchmarks; recalibrate after the first cohort. */
export const DEFAULT_TARGETS: Targets = { onboarding: 0.7, d7: 0.25, d28: 0.15, aiSuccess: 0.9 };

export interface Dashboard {
  generatedFor: string;
  installs: number;
  reportingInstalls: number;
  funnel: Array<{ step: string; installs: number }>;
  activation: { enabled: number; selected: number; enabledRate: number | null; selectedRate: number | null };
  firstAiAction: { installs: number; rate: number | null };
  retention: Array<{ day: number; cohort: number; retained: number; rate: number | null }>;
  weekly: { keyboardUsers: number; activeUsers: number; aiActions: number; aiActionsPerActiveUser: number | null; aiCost: number; aiCostPerActiveUser: number | null };
  features: Array<{
    feature: string; calls: number; successRate: number | null; p50: number | null; p90: number | null; cost: number;
    costPerCall: number | null; fallbacks: number; errors: Record<string, number>; helpful: number | null; ratings: number;
  }>;
  monetization: { shown: number; tapped: number; paid: number; conversionRate: number | null; offerConversion: number | null };
  crashes: Array<{ signature: string; count: number; lastDay: string; appVersion: string }>;
  feedback: Array<FeedbackInput & { at: string }>;
  targets: Array<{ name: string; target: number; actual: number | null }>;
}

export function addDays(day: string, n: number): string {
  return new Date(Date.parse(`${day}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10);
}

function ratio(part: number, whole: number): number | null {
  return whole > 0 ? round(part / whole, 4) : null;
}

function round(value: number, digits: number): number {
  const f = 10 ** digits;
  return Math.round(value * f) / f;
}

function percentile(sorted: number[], p: number): number | null {
  if (sorted.length === 0) return null;
  return sorted[Math.min(sorted.length - 1, Math.floor(p * sorted.length))]!;
}
