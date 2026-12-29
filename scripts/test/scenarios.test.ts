import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { test } from 'node:test';
import { isolatedGrants } from '../fixtures/isolated-grants.ts';
import { fields, entries, text, type Fields } from '../lib/contracts.ts';
import { type Device } from '../lib/device.ts';
import { pairing } from '../scenarios/pairing.ts';
import { largeFiles } from '../scenarios/large-files.ts';
import { routineRecovery } from '../scenarios/routine-recovery.ts';
import { lab, labConfig } from '../scenarios/lab.ts';
import { handoff } from '../scenarios/handoff.ts';
import { projectHandoff } from '../scenarios/project-handoff.ts';

function mockDevice(instrument: Device['test']): Device {
  return {
    adb: (args) => {
      if (args[0] !== 'reverse') assert.deepEqual(args.slice(0, 3), ['shell', 'am', 'force-stop']);
      return '';
    },
    shell: async () => {
      throw Error('Unexpected device command');
    },
    test: instrument,
  };
}

async function send(port: string, path: string, token?: string, body?: Fields, status = 200) {
  const response = await fetch('http://127.0.0.1:' + port + '/api/v1/code/' + path, {
    method: body ? 'POST' : 'GET',
    headers: token ? { Authorization: 'Bearer ' + token } : {},
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(3000),
  });
  assert.equal(response.status, status, path);
  return fields(await response.json());
}

test('pairing runs the outage, revocation and expiry sequence over a real local relay', async () => {
  let bearer = '';
  const target = mockDevice(async (suite, { authPort: port, nonce }) => {
    const exchange = async () => {
      const result = await send(port, 'exchange', undefined, { code: nonce });
      bearer = text(result.token);
      return Date.parse(text(result.expiresAt)) - Date.now();
    };
    switch (suite.split('#')[1]) {
      case 'optIn':
        assert.ok((await exchange()) > 60000);
        break;
      case 'afterOutage':
        await send(port, 'capabilities', bearer, undefined, 503);
        break;
      case 'afterRevocation':
        await send(port, 'capabilities', bearer, undefined, 401);
        assert.ok((await exchange()) <= 9000);
        assert.ok((await exchange()) > 60000);
        await send(port, 'logout', bearer, {});
        return;
      case 'reopen':
        break;
      default:
        assert.fail('Unknown instrumentation stage');
    }
    await send(port, 'capabilities', bearer);
    assert.deepEqual((await send(port, 'projects', bearer)).items, []);
  });
  await pairing(target, isolatedGrants());
});

test('100,000-file fixture returns encoded cursors, scoped search and a stale-page conflict', async () => {
  await largeFiles(
    mockDevice(async (_, { peerPort: port }) => {
      const tree = 'sessions/demo/tree?limit=250';
      const page = await send(port, tree, 'synthetic');
      assert.ok(Array.isArray(page.files));
      assert.equal(page.files.length, 250);
      const next = tree + '&cursor=' + encodeURIComponent(text(page.next));
      const second = await send(port, next, 'synthetic');
      assert.ok(Array.isArray(second.files));
      assert.equal(second.files[0], 'src/Item250.kt');
      const search = await send(port, tree + '&q=' + encodeURIComponent('a+b/FEATURE #99999'), 'synthetic');
      const path = 'src/A+B/Feature #99999.kt';
      assert.deepEqual(search.files, [path]);
      await send(port, 'sessions/demo/file?path=' + encodeURIComponent(path), 'synthetic');
      await send(port, next, 'synthetic', undefined, 409);
    }),
  );
});

test('routine recovery relays only the new checks run and revokes the host grant', async () => {
  let posts = 0;
  let revoked = false;
  let local = '';
  const run = { id: 'new', state: 'review', review: { checks: [{ status: 'passed' }] } };
  const routine = { kind: 'checks', id: 'r1', revision: 'revision', targetId: 't1' };
  const target = mockDevice(async (suite, { authPort: port, nonce }) => {
    if (suite.endsWith('#startChecks')) {
      local = text((await send(port, 'exchange', undefined, { code: nonce })).token);
      assert.notEqual(local, 'host-grant');
      assert.deepEqual((await send(port, 'sessions', local)).sessions, []);
      await send(port, 'routines', local, { id: 'r1', revision: 'revision', requestId: randomUUID() });
    } else {
      await send(port, 'capabilities', local, undefined, 503);
      await send(port, 'capabilities', local);
      assert.deepEqual((await send(port, 'sessions', local)).sessions, [run]);
      await send(port, 'sessions/new', local);
    }
  });
  await routineRecovery(target, {
    paired: async () => 'host-grant',
    call: async (path, body, token) => {
      assert.equal(token, 'host-grant');
      if (revoked) throw Object.assign(new Error('Unauthorized'), { status: 401 });
      if (path === '/code/logout') {
        revoked = true;
        return {};
      }
      if (path === '/code/capabilities')
        return { routines: true, interactive: true, targets: [{ id: 't1', host: 'Managed Docker' }] };
      if (path === '/code/sessions') return { sessions: [run, { id: 'private' }] };
      if (path === '/code/routines') {
        if (!body) return { routines: [routine] };
        posts++;
      }
      return run;
    },
  });
  assert.ok(revoked);
  assert.equal(posts, 1);
});

test('read-only lab permits paged trees and keeps other sessions and mutations out', async () => {
  assert.throws(() => labConfig({ endpoint: 'https://example.com', token: 'fake', sessionId: 'task' }));
  const target = mockDevice(async (_, { port, nonce }) => {
    const token = text((await send(port, 'exchange', undefined, { code: nonce })).token);
    const sessions = await send(port, 'sessions', token);
    assert.deepEqual(sessions, { sessions: [{ id: 'task' }], next: 'page2' });
    const catalog = await send(port, 'projects', token);
    assert.deepEqual(catalog, { version: 2, projects: [], items: [{ sessionId: 'task' }] });
    await send(port, 'sessions/task/tree?limit=250&q=a%2Bb&cursor=one', token);
    await send(port, 'sessions/task/tree?limit=999', token, undefined, 403);
    await send(port, 'sessions/other', token, undefined, 403);
    await send(port, 'sessions/task/file', token, { path: 'docs/testing.md' }, 403);
  });
  const seen: string[] = [];
  await lab(target, 'read', 'task', async (path, body) => {
    seen.push(path);
    assert.equal(body, undefined);
    if (path === '/code/projects') {
      return {
        status: 200,
        data: {
          version: 2,
          projects: [{ name: 'other' }],
          items: [{ sessionId: 'task' }, { sessionId: 'other' }],
          linkedChecks: [{ requestId: 'private' }],
          checkBatch: [{ sessionId: 'other' }],
        },
      };
    }
    return {
      status: 200,
      data: { state: 'review', targetId: 'lab', sessions: [{ id: 'task' }, { id: 'private' }], next: 'page2' },
    };
  });
  assert.deepEqual(seen, [
    '/code/sessions/task',
    '/code/sessions',
    '/code/projects',
    '/code/sessions/task/tree?limit=250&q=a%2Bb&cursor=one',
  ]);
});

test('lifecycle relay binds the side question to the newly created lab task', async () => {
  const writes: string[] = [];
  const target = mockDevice(async (suite, { port, nonce }) => {
    const token = text((await send(port, 'exchange', undefined, { code: nonce })).token);
    if (suite.endsWith('#startJob')) {
      await send(port, 'sessions', token, { targetId: 'elsewhere' }, 403);
      await send(port, 'sessions', token, { targetId: 'lab', model: 'openai/gpt-6-luna' });
    } else {
      assert.ok(suite.endsWith('#reopenJob'));
      await send(port, 'sessions/original/side', token, { question: 'Wrong task' }, 403);
      await send(port, 'sessions/created/side', token, { question: 'Inspect' });
    }
    assert.deepEqual((await send(port, 'sessions', token)).sessions, [{ id: 'created' }]);
  });
  const adb = target.adb;
  target.adb = (args) => (args[1] === 'wm' ? '' : adb(args));
  target.shell = async () => '';
  await lab(target, 'lifecycle', 'original', async (path, body) => {
    if (body) writes.push(path);
    const data = { id: 'created', state: 'review', targetId: 'lab', sessions: [{ id: 'original' }, { id: 'created' }] };
    return { status: 200, data };
  });
  assert.deepEqual(writes, ['/code/sessions', '/code/sessions/created/side']);
});

test('handoff restores display settings on interrupted instrumentation', async () => {
  const restored: string[] = [];
  const target = mockDevice(async () => {
    throw new Error('Interrupted');
  });
  target.adb = (args) => (args.at(-1) === 'user-rotation' ? 'free' : '');
  target.shell = async (...args) => {
    restored.push(args.join(' '));
    return '';
  };
  await assert.rejects(handoff(target), /Interrupted/);
  assert.deepEqual(restored, ['wm size reset', 'wm density reset', 'wm user-rotation free']);
});

test('project handoff supplies the device grant over stdin only and unwinds all allocations', async () => {
  const projectId = 'qa-project';
  const sessionId = randomUUID();
  let projects: Fields[] = [];
  let items: Fields[] = [];
  let revoked = false;
  const calls: string[] = [];
  const target = mockDevice(async (_, { qaProjectPort }) => {
    assert.equal(qaProjectPort, '23456');
    assert.equal(projects[0].pinned, true);
    projects[0].pinned = false;
  });
  target.adb = (args, input) => {
    assert.ok(!args.join(' ').includes('test-grant'));
    if (input) assert.equal(fields(JSON.parse(input)).token, 'test-grant');
    calls.push(args[1]);
    return '23456';
  };
  await projectHandoff(target, sessionId, {
    paired: async () => 'test-grant',
    call: async (path, body, token) => {
      if (token) {
        if (revoked) throw Object.assign(new Error('Unauthorized'), { status: 401 });
        assert.equal(path, '/code/logout');
        revoked = true;
        return {};
      }
      if (path.endsWith(sessionId))
        return { state: 'review', version: 4, review: { files: ['doc'], revision: 'base' } };
      switch (body?.action) {
        case 'create':
          projects = [{ name: body.name, id: projectId }];
          break;
        case 'pinProject':
          projects[0].pinned = true;
          break;
        case 'assign':
          items = [{ projectId, sessionId }];
          break;
        case 'remove':
          projects = [];
          items = [];
          break;
      }
      return { version: 1, projects: entries(projects), items: entries(items) };
    },
  });
  assert.ok(revoked);
  assert.deepEqual(calls, ['--no-rebind', '-T', 'run-as', '--remove']);
});

test('exercise mode accepts only the lab file and approved commands for the current lease', async () => {
  const seen: string[] = [];
  const target = mockDevice(async (_, { port, nonce }) => {
    const token = text((await send(port, 'exchange', undefined, { code: nonce })).token);
    await send(port, 'sessions', token);
    await send(port, 'sessions/task/file', token, { path: 'private.txt' }, 403);
    await send(port, 'sessions/task/file', token, { path: 'docs/testing.md' });
    const terminal = (body: Fields, status = 200) => send(port, 'sessions/task/shell', token, body, status);
    await terminal({ op: 'open' });
    await terminal({ op: 'line', id: 'other', line: 'pwd' }, 403);
    await terminal({ op: 'line', id: 'lease', line: 'whoami' }, 403);
    await terminal({ op: 'line', id: 'lease', line: 'pwd' });
    await terminal({ op: 'close', id: 'lease' });
  });
  await lab(target, 'exercise', 'task', async (path, body) => {
    if (body) seen.push(text(body.path ?? body.op));
    if (path.endsWith('/shell'))
      return { status: 200, data: body?.op === 'close' ? { closed: true } : { id: 'lease' } };
    return { status: 200, data: { state: 'review', targetId: 'lab', sessions: [{ id: 'task' }] } };
  });
  assert.deepEqual(seen, ['docs/testing.md', 'open', 'line', 'close']);
});
