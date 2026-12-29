// In-process, synthetic companion to the pairing test. No account or server.
import { randomBytes } from 'node:crypto';
import type { Adapter } from '../lib/contracts.ts';
import { grant } from '../lib/peer.ts';

const key = () => randomBytes(32).toString('base64url');

export function isolatedGrants(): Adapter {
  const credentials = new Set<string>();
  let pending: string | undefined;
  return {
    async call(path, body, bearer) {
      if (path === '/code/pairings' && !bearer) {
        pending = key();
        return { code: pending };
      }
      if (path === '/code/exchange' && pending && body?.code === pending) {
        pending = undefined;
        const token = 'gc_' + key();
        credentials.add(token);
        return grant(token);
      }
      if (!bearer || !credentials.has(bearer))
        throw Object.assign(new Error('Unauthorized'), { status: 401 });
      switch (path) {
        case '/code/logout':
          credentials.delete(bearer);
          return {};
        case '/code/capabilities':
          return { enabled: true, version: 1, interactive: true };
        case '/code/sessions':
          return { sessions: [] };
        case '/code/projects':
          return { version: 1, projects: [], items: [] };
        default:
          throw new Error('Unexpected route');
      }
    },
  };
}

export const { call } = isolatedGrants();
