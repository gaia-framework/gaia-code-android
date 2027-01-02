// Local peer for Android Keystore, process restart, and offline sign-out. No account or credentials required.
import { createPublicKey, randomBytes, randomUUID, verify, type KeyObject } from 'node:crypto';
import { app, device, type Device } from '../lib/device.ts';
import { requireQA, runScenario, text } from '../lib/contracts.ts';
import { grant, ok, withPeer, type Request } from '../lib/peer.ts';

const fresh = () => 'gc_' + randomBytes(32).toString('base64url');

export async function trustedDevice(target: Device) {
  const id = randomBytes(32).toString('hex');
  const temporary = fresh();
  const nonce = randomUUID();
  let key: KeyObject | undefined;
  let active: string | undefined;
  let challenge: string | undefined;
  let pending = true;
  let offline = false;
  let removals = 0;
  let resumed = 0;
  let exchanges = 0;

  function relay({ path, body, method, authorization }: Request) {
    if (path === '/code/devices/policy') {
      requireQA(!authorization && method === 'GET');
      return ok({ enabled: true, idleDays: 90, allowUntilRemoved: true });
    }
    if (path === '/code/exchange') {
      requireQA(!authorization && body?.code === nonce && ++exchanges === 1);
      return ok(grant(temporary, 3600));
    }
    if (path === '/code/devices/enroll') {
      requireQA(authorization === 'Bearer ' + temporary && body?.platform === 'android' && body.label && !key);
      const raw = Buffer.from(text(body.publicKey), 'base64url');
      requireQA(raw.length === 65 && raw[0] === 4);
      key = createPublicKey({
        format: 'jwk',
        key: { kty: 'EC', crv: 'P-256', x: raw.subarray(1, 33).toString('base64url'), y: raw.subarray(33).toString('base64url') },
      });
      return ok({ id, verificationCode: '012345', expiresAt: new Date(Date.now() + 300000).toISOString() });
    }
    if (path === '/code/devices/challenge') {
      requireQA(!authorization && key && body?.id === id);
      if (pending) {
        pending = false;
        return { status: 409, data: {} };
      }
      challenge = 'GAIA-Code-v1.' + id + '.' + randomUUID();
      return ok({ challenge });
    }
    if (path === '/code/devices/resume' || path === '/code/devices/forget') {
      const forget = path.endsWith('/forget');
      const expected = forget ? 'GAIA-Code-forget-v1.' + id + '.offline' : challenge;
      requireQA(!authorization && key && expected && body?.id === id && body.challenge === expected);
      requireQA(verify('sha256', Buffer.from(expected), { key, dsaEncoding: 'ieee-p1363' }, Buffer.from(text(body.signature), 'base64url')));
      if (forget) {
        if (offline) return { status: 503, data: {} };
        removals++;
        key = undefined;
        active = undefined;
        return ok({});
      }
      challenge = undefined;
      resumed++;
      active = fresh();
      return ok(grant(active, 3600));
    }
    if (path === '/code/logout' && authorization === 'Bearer ' + temporary) return ok({});
    requireQA(active && authorization === 'Bearer ' + active && method === 'GET');
    if (path === '/code/capabilities')
      return ok({
        version: 1, enabled: true, interactive: true, canReview: true,
        targets: [{ id: 'one', name: 'Lab', branch: 'topic', host: 'lab', interactive: true }],
      });
    const task = {
      id: 'demo', title: 'Task', repository: 'Example', branch: 'topic', host: 'lab',
      model: 'sample', state: 'review', version: 4, updatedAt: 'now', targetId: 'one',
      review: { revision: 'r', diff: 'ok' },
    };
    if (path === '/code/sessions/demo') return ok(task);
    requireQA(path === '/code/sessions');
    return ok({ sessions: [task] });
  }

  await withPeer(target, 4096, relay, async (trustPort) => {
    for (const stage of ['approve', 'restore', 'forgetOffline', 'retryRemoval']) {
      offline = stage === 'forgetOffline';
      target.adb(['shell', 'am', 'force-stop', app]);
      await target.test(app + '.connection.TrustedDeviceTest#' + stage, { nonce, trustPort, followUp: 'true' }, app, 120000);
      console.log(stage, 'passed');
    }
    requireQA(removals === 1 && exchanges === 1 && resumed === 3);
  });
}

if (import.meta.main)
  runScenario('Trusted-device test failed. Use a dedicated emulator and the debug test APK.', async () => {
    const serial = process.argv[2];
    requireQA(/^emulator-\d+$/.test(serial));
    const target = device(serial);
    const name = target.adb(['emu', 'avd', 'name']).split(/\s/)[0];
    requireQA(/^GaiaCode\w*$|^GAIA_Code_Trust_(26|37)$/.test(name));
    await trustedDevice(target);
  });
