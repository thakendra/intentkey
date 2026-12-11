import { AsyncLocalStorage } from 'node:async_hooks';

/** One model call: which model answered, how many tokens it used and how long it took. Never content. */
export interface CallRecord {
  model: string;
  inputTokens: number;
  outputTokens: number;
  images: number;
  latencyMs: number;
  ok: boolean;
}

const calls = new AsyncLocalStorage<CallRecord[]>();

/** Runs [work] and returns its result (or error) with every model call it made. */
export async function withCallLogSettled<T>(work: () => Promise<T>): Promise<{ result?: T; error?: unknown; calls: CallRecord[] }> {
  const log: CallRecord[] = [];
  try {
    return { result: await calls.run(log, work), calls: log };
  } catch (error) {
    return { error, calls: log };
  }
}

/** Called by model adapters; a no-op outside a logged request. */
export function recordCall(record: CallRecord) {
  calls.getStore()?.push(record);
}
