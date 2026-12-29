import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

export type Fields = Record<string, unknown>;

export function requireQA(condition: unknown): asserts condition {
  if (!condition) throw new Error('Unexpected QA state');
}

export function fields(value: unknown): Fields {
  requireQA(value !== null && typeof value === 'object' && !Array.isArray(value));
  return value as Fields;
}

export function entries(value: unknown): Fields[] {
  requireQA(Array.isArray(value));
  return value.map(fields);
}

export function text(value: unknown): string {
  requireQA(typeof value === 'string' && value.length > 0);
  return value;
}

export function statusOf(error: unknown): number | undefined {
  if (error && typeof error === 'object' && 'status' in error && typeof error.status === 'number') {
    return error.status;
  }
}

export interface Adapter {
  call: (path: string, body?: Fields, bearer?: string) => Promise<Fields>;
}

export interface PairedAdapter extends Adapter {
  paired: () => Promise<string>;
}

export async function loadAdapter(path: string, paired: true): Promise<PairedAdapter>;
export async function loadAdapter(path: string): Promise<Adapter>;
export async function loadAdapter(path: string, paired = false) {
  const module = fields(await import(pathToFileURL(resolve(text(path))).href));
  const { call, paired: grant } = module;
  requireQA(typeof call === 'function' && (!paired || typeof grant === 'function'));
  return {
    call: async (route: string, body?: Fields, bearer?: string) => {
      const result: unknown = await call(route, body, bearer);
      return route === '/code/logout' && result == null ? {} : fields(result);
    },
    paired: async () => {
      requireQA(typeof grant === 'function');
      return text(await grant());
    },
  };
}

// An adapter or adb error may include arguments, credential material or device output.
export function runScenario(message: string, run: () => Promise<void>) {
  run().catch(() => {
    console.error(message);
    process.exitCode = 1;
  });
}
