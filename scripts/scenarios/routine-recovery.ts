// Expose only the new checks-only task. The host grant stays on the host.
import { randomUUID, randomBytes } from 'node:crypto';
import { setTimeout as wait } from 'node:timers/promises';
import { app, emulator, type Device } from '../lib/device.ts';
import {
  loadAdapter,
  requireQA,
  runScenario,
  fields,
  entries,
  statusOf,
  type Fields,
  type PairedAdapter,
} from '../lib/contracts.ts';
import { grant, ok, withPeer, type Request } from '../lib/peer.ts';

export async function routineRecovery(target: Device, { call, paired }: PairedAdapter) {
  const nonce = randomUUID();
  const local = 'gc_' + randomBytes(32).toString('base64url');
  const token = await paired();
  let accepted: Fields | undefined;
  let exchange = 0,
    posts = 0,
    details = 0,
    outage = false,
    retried = false,
    invalid = 0;
  try {
    const caps = await call('/code/capabilities', undefined, token);
    const list = await call('/code/routines', undefined, token);
    const targets = entries(caps.targets);
    const approved = entries(list.routines).find(
      (r) =>
        r.kind === 'checks' &&
        targets.some((t) => t.id === r.targetId && !t.local && t.host === 'Managed Docker'),
    );
    requireQA(approved && caps.routines && caps.interactive && approved.id && approved.revision);

    async function visibleSessions() {
      if (!accepted) return ok({ sessions: [] });
      const list = await call('/code/sessions', undefined, token);
      return ok({ sessions: entries(list.sessions).filter((t) => t.id === accepted?.id) });
    }

    async function route({ path, body, method, authorization }: Request) {
      if (path === '/code/exchange' && method === 'POST' && body?.code === nonce && ++exchange === 1) {
        return ok(grant(local, 600));
      }
      requireQA(authorization === 'Bearer ' + local);
      if (path === '/code/routines' && method === 'POST') {
        requireQA(
          ++posts === 1 &&
            approved &&
            body &&
            body.id === approved.id &&
            body.revision === approved.revision &&
            typeof body.requestId === 'string' &&
            /^[a-z0-9-]{36}$/.test(body.requestId) &&
            Object.keys(body).length === 3,
        );
        accepted = await call(
          path,
          { id: approved.id, revision: approved.revision, requestId: body.requestId },
          token,
        );
        requireQA(typeof accepted.id === 'string' && /^[\w-]+$/.test(accepted.id));
        return ok(accepted);
      }
      requireQA(method === 'GET');
      if (path === '/code/capabilities' && outage) {
        outage = false;
        retried = true;
        return { status: 503, data: {} };
      }
      if (path === '/code/capabilities') return ok(await call(path, undefined, token));
      if (path === '/code/routines') return ok({ routines: [{ ...approved, recentRuns: [] }] });
      if (path === '/code/projects') return ok({ version: 1, items: [], projects: [] });
      if (path === '/code/sessions') return visibleSessions();
      if (accepted && path === '/code/sessions/' + accepted.id) {
        details++;
        return ok(await call(path, undefined, token));
      }
      throw Error('Unexpected route');
    }

    await withPeer(
      target,
      1024,
      route,
      async (authPort) => {
        const instrument = (method: string) =>
          target.test(app + '.connection.PairingTest#' + method, { authPort, nonce, recovery: 'true' });
        await instrument('startChecks');
        requireQA(accepted);
        target.adb(['shell', 'am', 'force-stop', app]);
        let final = accepted;
        for (let i = 0; i < 90 && ['running', 'queued', 'stopping'].includes(String(final.state)); i++) {
          await wait(1000);
          final = await call('/code/sessions/' + accepted.id, undefined, token);
        }
        requireQA(
          final.state === 'review' && entries(fields(final.review).checks).some((c) => c.status === 'passed'),
        );
        console.log('Backend checks completed. Review available.');
        outage = true;
        const before = details;
        await instrument('recoverChecks');
        requireQA(retried && details > before && !invalid && exchange === 1 && posts === 1);
        console.log('Recovered the saved review after a restart and temporary HTTP 503. No duplicate run.');
      },
      () => {
        invalid++;
        return 403;
      },
    );
  } finally {
    await call('/code/logout', {}, token);
    const denied = await call('/code/capabilities', undefined, token).then(
      () => false,
      (e) => statusOf(e) === 401,
    );
    requireQA(denied);
    console.log('QA grant revoked. Reuse denied.');
  }
}

if (import.meta.main)
  runScenario('Recovery failed. Check the managed routine and use --run-checks.', async () => {
    const [serial, helper, consent] = process.argv.slice(2);
    requireQA(helper && consent === '--run-checks');
    await routineRecovery(emulator(serial), await loadAdapter(helper, true));
  });
