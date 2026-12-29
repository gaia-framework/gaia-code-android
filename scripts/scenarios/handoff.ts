// Requires a fresh GaiaCodePhone emulator with matching debug signatures.
import { randomBytes, randomUUID } from 'node:crypto';
import { setTimeout as wait } from 'node:timers/promises';
import { app, emulator, type Device } from '../lib/device.ts';
import { requireQA, runScenario } from '../lib/contracts.ts';
import { grant, ok, withPeer, type Request } from '../lib/peer.ts';

const assistant = 'com.gaiaframework.gaia.feature.code';

export async function handoff(target: Device) {
  const shell = (...args: string[]) => target.adb(['shell', ...args]);
  const asyncShell = target.shell;
  if (shell('wm', 'user-rotation').trim() !== 'free') throw Error('Start with free rotation');
  if (shell('wm', 'size').includes('Override') || shell('wm', 'density').includes('Override'))
    throw Error('Start without size overrides');
  const nonce = randomUUID();
  const token = 'gc_' + randomBytes(32).toString('base64url');
  let active = true,
    visible = true,
    posted = 0,
    details = 0,
    rejected = 0;
  let task = {
    id: 'handoff',
    title: 'Handoff',
    repository: 'Calendar',
    branch: 'topic',
    host: 'Lab',
    model: 'one',
    state: 'running',
    version: 1,
    updatedAt: 'now',
    message: 'Live remote job',
  };

  function peer({ method, path, authorization, body }: Request) {
    if (method === 'POST') {
      if (++posted !== 1 || path !== '/code/exchange' || body?.code !== nonce || authorization) throw Error();
      return grant(token);
    }
    if (!active || method !== 'GET' || authorization !== 'Bearer ' + token) throw Error();
    switch (path) {
      case '/code/capabilities':
        return { enabled: true, version: 1, interactive: true, canReview: true };
      case '/code/projects':
        return { version: 1, items: [], projects: [] };
      case '/code/sessions':
        return { sessions: visible ? [task] : [] };
      case '/code/sessions/handoff': {
        details++;
        if (!visible) throw Error();
        return task;
      }
    }
    throw Error();
  }
  async function verify(label: string, expectedRotation?: number) {
    for (let i = 0; i < 12; i++) {
      await wait(650);
      // Rotation and resizing can briefly leave UIAutomator without an active window.
      // Only retry the observation. Never repeat the handoff or a task operation.
      const xml = '/data/local/tmp/gaia-code-handoff-' + randomUUID() + '.xml';
      let screen;
      try {
        const result = await asyncShell('uiautomator', 'dump', xml);
        if (!result.includes(xml)) {
          console.log('Waiting for the active window after a display change');
          continue;
        }
        screen = await asyncShell('cat', xml);
      } finally {
        await asyncShell('rm', '-f', xml);
      }
      if (
        screen.includes(label) &&
        (expectedRotation === undefined || screen.includes('rotation="' + expectedRotation + '"'))
      )
        return;
    }
    throw Error('Failed to display ' + label);
  }
  function restart() {
    return asyncShell('am', 'start', '-n', app + '/.MainActivity');
  }

  await withPeer(
    target,
    4096,
    (request) => ok(peer(request)),
    async (port) => {
      const open = () => target.test(assistant + '.CodeHandoffTest', { pilotPort: port }, assistant);
      try {
        shell('input', 'keyevent', 'KEYCODE_WAKEUP');
        shell('wm', 'dismiss-keyguard');
        await target.test(app + '.connection.PairingTest#optIn', { nonce, authPort: port });
        shell('am', 'force-stop', app);
        await open();
        await verify('Live remote job');
        if (!details) throw Error('No authorized detail read');
        console.log('Cold, signature-protected Assistant to Code handoff passed');
        shell('wm', 'user-rotation', 'lock', '1');
        await verify('Live remote job', 1);
        shell('wm', 'user-rotation', 'lock', '0');
        await verify('Live remote job', 0);
        console.log('Rotation preserved the running task');
        shell('wm', 'size', '1920x1200');
        shell('wm', 'density', '260');
        await verify('Live remote job');
        shell('input', 'keyevent', 'KEYCODE_HOME');
        task = { ...task, version: 2, state: 'review', message: 'Remote checks finished' };
        await wait(1000);
        await restart();
        await verify('Remote checks finished');
        shell('wm', 'size', 'reset');
        shell('wm', 'density', 'reset');
        shell('am', 'force-stop', app);
        await wait(1000);
        await restart();
        await verify('Remote checks finished');
        console.log('Resize, background completion, phone and process recovery passed');
        visible = false;
        const count = details;
        await open();
        await verify('unavailable for the connected account');
        if (details !== count || rejected) throw Error('Private detail leaked');
        console.log('Wrong-account handoff made no detail request');
        active = false;
        shell('input', 'keyevent', 'KEYCODE_HOME');
        await wait(1000);
        await restart();
        await verify('Connect again');
        if (!rejected || posted !== 1) throw Error('Unexpected request count');
        console.log('Revocation cleared access. One synthetic pairing, no mutating task requests');
      } finally {
        const reset = await Promise.allSettled([
          asyncShell('wm', 'size', 'reset'),
          asyncShell('wm', 'density', 'reset'),
          asyncShell('wm', 'user-rotation', 'free'),
        ]);
        requireQA(reset.every((item) => item.status === 'fulfilled'));
      }
    },
    () => {
      rejected++;
      return 401;
    },
  );
}

if (import.meta.main)
  runScenario('Handoff failed. Check the disposable phone and signed builds.', async () => {
    await handoff(emulator(process.argv[2]));
  });
