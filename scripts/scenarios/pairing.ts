// Only the one-time nonce is used in instrumentation arguments.
import { randomUUID } from 'node:crypto';
import { app, emulator, type Device } from '../lib/device.ts';
import { loadAdapter, requireQA, runScenario, statusOf, text, type Adapter } from '../lib/contracts.ts';
import { ok, withPeer, type Request } from '../lib/peer.ts';

export async function pairing(target: Device, { call }: Adapter, reviewOnly = false) {
  const nonce = randomUUID();
  const grants: string[] = [];
  let active: string | undefined;
  let outage = false;
  let signedOut = false;

  async function relay({ path, body, method, authorization }: Request) {
    if (method === 'POST' && path === '/code/exchange' && body?.code === nonce && grants.length < 3) {
      const { code } = await call('/code/pairings', {});
      const grant = await call('/code/exchange', { code: text(code) });
      active = text(grant.token);
      grants.push(active);
      // Accelerate just the second device deadline, not host expiry.
      if (grants.length === 2) grant.expiresAt = new Date(Date.now() + 9000).toISOString();
      return ok(grant);
    }
    requireQA(active && authorization === 'Bearer ' + active);
    if (method === 'POST' && path === '/code/logout' && grants.length === 3) {
      const data = await call(path, {}, active);
      signedOut = true;
      return ok(data);
    }
    requireQA(method === 'GET' && ['/code/capabilities', '/code/sessions', '/code/projects'].includes(path));
    if (path === '/code/capabilities' && outage) {
      outage = false;
      return { status: 503, data: {} };
    }
    const data = await call(path, undefined, active);
    if (path === '/code/capabilities') return ok(data);
    return ok(
      path === '/code/sessions' ? { sessions: [] } : { version: data.version, projects: [], items: [] },
    );
  }

  try {
    await withPeer(
      target,
      4096,
      relay,
      async (authPort) => {
        for (const test of ['optIn', 'afterOutage', 'reopen', 'afterRevocation']) {
          target.adb(['shell', 'am', 'force-stop', app]);
          const options = { nonce, authPort, reviewOnly: String(reviewOnly) };
          await target.test(app + '.connection.PairingTest#' + test, options, app, 100000);
          if (test === 'optIn') outage = true;
          if (test === 'reopen') {
            requireQA(grants.length === 1 && active);
            await call('/code/logout', {}, active);
          }
          console.log(test, 'passed');
        }
        requireQA(grants.length === 3 && signedOut && !outage);
        console.log('Restart, outage, revocation, expiry, re-pair and logout passed.');
      },
      (error) => statusOf(error) ?? 403,
    );
  } finally {
    // Attempt all cleanups even if one grant has already expired or fails.
    const revocations = await Promise.allSettled(grants.map((token) => call('/code/logout', {}, token)));
    requireQA(
      revocations.every((result) => result.status === 'fulfilled' || statusOf(result.reason) === 401),
    );
  }
}

if (import.meta.main)
  runScenario('Pairing failed. Check the isolated emulator and QA adapter.', async () => {
    const [serial, helper, mode] = process.argv.slice(2);
    requireQA(mode === undefined || mode === '--review-only');
    await pairing(emulator(serial), await loadAdapter(helper), mode === '--review-only');
  });
