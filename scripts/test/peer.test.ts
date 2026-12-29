import assert from 'node:assert/strict';
import { test } from 'node:test';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { adbExecutable, device, emulator, withReverse, type Device } from '../lib/device.ts';
import { ok, withPeer } from '../lib/peer.ts';
import { isolatedGrants } from '../fixtures/isolated-grants.ts';
import { fields, loadAdapter, statusOf, text } from '../lib/contracts.ts';

const noShell = async () => {
  throw new Error('Unexpected device interaction');
};

test('every CLI fails closed before contacting a device without setup arguments', () => {
  for (const name of ['pairing', 'handoff', 'lab', 'large-files', 'project-handoff', 'routine-recovery']) {
    const file = fileURLToPath(new URL('../scenarios/' + name + '.ts', import.meta.url));
    const result = spawnSync(process.execPath, [file], { encoding: 'utf8', timeout: 10000 });
    assert.equal(result.status, 1, name);
    assert.match(result.stderr, /failed/i);
    assert.doesNotMatch(result.stderr, /ReferenceError|SyntaxError|ERR_MODULE_NOT_FOUND/);
  }
});

test('loads the isolated adapter as ESM and refuses it for privileged workflows', async () => {
  const path = fileURLToPath(new URL('../fixtures/isolated-grants.ts', import.meta.url));
  const adapter = await loadAdapter(path);
  assert.ok(text((await adapter.call('/code/pairings', {})).code));
  await assert.rejects(loadAdapter(path, true), /Unexpected QA state/);
});

test('uses an absolute SDK platform-tools path on Windows, macOS and Linux', () => {
  const home = 'C:\\Android SDK';
  assert.equal(adbExecutable({ ANDROID_HOME: home }, 'win32'), home + '\\platform-tools\\adb.exe');
  for (const platform of ['darwin', 'linux'] as const) {
    const sdk = { ANDROID_HOME: '/opt/Android SDK', ANDROID_SDK_ROOT: '/other' };
    assert.equal(adbExecutable(sdk, platform), '/opt/Android SDK/platform-tools/adb');
    assert.equal(adbExecutable({ ANDROID_SDK_ROOT: '/other' }, platform), '/other/platform-tools/adb');
    assert.throws(() => adbExecutable({ PATH: '/bin' }, platform));
    assert.throws(() => adbExecutable({ ANDROID_HOME: '../untrusted' }, platform));
  }
});

test('refuses a physical phone or malformed device selector before invoking adb', () => {
  for (const serial of ['R9T123456', '192.168.0.123:5555', 'emulator-5554 -s other', '']) {
    assert.throws(() => emulator(serial));
  }
  assert.throws(() => device('-d'));
});

test('a failed reverse reservation never removes an existing binding', async () => {
  const calls: string[][] = [];
  const target: Device = {
    test: noShell,
    shell: noShell,
    adb: (args) => {
      calls.push(args);
      throw Error('Busy');
    },
  };
  await assert.rejects(
    withReverse(target, '8080', async () => assert.fail('Unexpected bind')),
    /Busy/,
  );
  assert.deepEqual(calls, [['reverse', '--no-rebind', 'tcp:8080', 'tcp:8080']]);
});

test('the relay bounds body size, rejects non-Code routes and cleans up following a failed test', async () => {
  const commands: string[][] = [];
  let reads = 0;
  const target: Device = {
    test: noShell,
    shell: noShell,
    adb: (args) => {
      commands.push(args);
      return '';
    },
  };
  await assert.rejects(
    withPeer(
      target,
      6,
      () => {
        reads++;
        return ok({ ok: true });
      },
      async (port) => {
        const origin = 'http://127.0.0.1:' + port + '/api/v1/';
        assert.equal((await fetch(origin + 'admin')).status, 403);
        assert.equal((await fetch(origin + 'code/test', { method: 'PUT' })).status, 403);
        assert.equal((await fetch(origin + 'code/test', { method: 'POST', body: '{"k":1}' })).status, 403);
        assert.equal((await fetch(origin + 'code/test', { method: 'POST', body: '[]' })).status, 403);
        const allowed = await fetch(origin + 'code/test');
        assert.equal(allowed.status, 200);
        assert.equal(allowed.headers.get('cache-control'), 'no-store');
        assert.equal(reads, 1);
        throw new Error('Test interrupted');
      },
    ),
    /Test interrupted/,
  );
  assert.deepEqual(commands[1], ['reverse', '--remove', commands[0][2]]);
});

test('synthetic pairing accepts one exchange, scopes the token and rejects reuse after logout', async () => {
  const { call } = isolatedGrants();
  const { code } = await call('/code/pairings', {});
  const grant = fields(await call('/code/exchange', { code }));
  const token = text(grant.token);
  const denied = (error: unknown) => statusOf(error) === 401;
  await assert.rejects(call('/code/exchange', { code }), denied);
  await assert.rejects(isolatedGrants().call('/code/projects', undefined, token), denied);
  assert.deepEqual((await call('/code/projects', undefined, token)).items, []);
  await call('/code/logout', {}, token);
  await assert.rejects(call('/code/capabilities', undefined, token), denied);
});
