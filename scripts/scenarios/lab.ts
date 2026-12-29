// Host token stays behind the loopback relay. Only exercise mode can edit
// the dedicated test file. Lifecycle starts a new task on the lab target.
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { app, emulator, type Device } from '../lib/device.ts';
import { entries, fields, requireQA, runScenario, text, type Fields } from '../lib/contracts.ts';
import { grant, ok, withPeer, type Request } from '../lib/peer.ts';

const endpoint = 'http://127.0.0.1:24562/api/v1';
const testFile = 'docs/testing.md';
const modes = ['read', 'exercise', 'lifecycle', 'resize', 'local'] as const;
type Mode = (typeof modes)[number];
type Forward = (path: string, body?: Fields) => Promise<{ status: number; data: Fields }>;

export function labConfig(config: unknown) {
  const { endpoint: server, sessionId, token } = fields(config);
  requireQA(server === endpoint && typeof sessionId === 'string' && /^[\w-]+$/.test(sessionId));
  return { sessionId, token: text(token) };
}

function remote(token: string): Forward {
  return async (path, body) => {
    const result = await fetch(endpoint + path, {
      method: body ? 'POST' : 'GET',
      body: body ? JSON.stringify(body) : undefined,
      headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
      redirect: 'error',
      signal: AbortSignal.timeout(130000),
    });
    return { status: result.status, data: result.ok ? fields(await result.json()) : {} };
  };
}

function validateProject(body: Fields, project: string, sessionId: string, group?: string) {
  if (body.action === 'create') {
    requireQA(body.name === project);
    return;
  }
  if (body.action === 'assign' || body.action === 'pin') {
    requireQA(body.sessionId === sessionId);
    if (body.projectId != null) requireQA(group && body.projectId === group);
    return;
  }
  requireQA((body.action === 'pinProject' || body.action === 'remove') && group && body.projectId === group);
}

function validateEdit(
  path: string,
  body: Fields,
  sessionId: string,
  project: string,
  group?: string,
  lease?: string,
) {
  const session = '/code/sessions/' + sessionId;
  switch (path) {
    case '/code/projects':
      validateProject(body, project, sessionId, group);
      break;
    case session + '/shell':
      if (body.op === 'open') requireQA(!lease);
      else {
        requireQA(lease && body.id === lease);
        if (body.op === 'line')
          requireQA(['pwd', 'cd src', 'echo ANDROID_SHELL_OK'].includes(text(body.line)));
        else requireQA(body.op === 'close' || body.op === 'read');
      }
      break;
    case session + '/file':
      requireQA(body.path === testFile);
      break;
    case session + '/actions':
      requireQA((body.action === 'stage' || body.action === 'unstage') && body.path === testFile);
      break;
    default:
      throw new Error('Unexpected edit');
  }
}

function validateRead(path: string, session: string) {
  if (
    [
      '/code/capabilities',
      '/code/sessions',
      '/code/projects',
      session,
      session + '/tree',
      session + '/side',
      session + '/freshness',
    ].includes(path)
  )
    return;
  if (path.startsWith(session + '/diff?scope=') || path.startsWith(session + '/file?path=')) return;
  // The current client pages the tree. Older servers expose just /tree.
  const url = new URL(path, 'http://127.0.0.1');
  requireQA(
    url.pathname === session + '/tree' &&
      path.startsWith(session + '/tree?') &&
      url.searchParams.get('limit') === '250',
  );
  for (const key of url.searchParams.keys()) requireQA(['limit', 'q', 'cursor'].includes(key));
}

function labTests(mode: Mode) {
  if (mode === 'lifecycle') return ['startJob', 'reopenJob'];
  if (mode === 'local') return ['localCheckout'];
  return ['retainedLab'];
}

export async function lab(target: Device, mode: Mode, sessionId: string, forward: Forward) {
  const auth = randomUUID();
  const project = 'Android-' + randomUUID().slice(0, 8);
  const write = mode === 'exercise';
  const lifecycle = mode === 'lifecycle';
  const resize = mode === 'resize';
  const local = mode === 'local';
  let session = '/code/sessions/' + sessionId;
  let starts = 0,
    questions = 0;
  let group: string | undefined, lease: string | undefined;
  let listed = false,
    closed = false;

  const task = await forward(session);
  requireQA(task.status === 200 && task.data.state === 'review');
  if (local) {
    const access = await forward('/code/capabilities');
    requireQA(
      access.status === 200 &&
        entries(access.data.targets).some(
          (t) => t.id === task.data.targetId && text(t.host).startsWith('Local Agent · '),
        ),
    );
  } else requireQA(task.data.targetId === 'lab');

  async function lifecycleRequest(path: string, body: Fields) {
    if (path === '/code/sessions') {
      requireQA(body.targetId === 'lab' && body.model === 'openai/gpt-6-luna' && ++starts === 1);
      const reply = await forward(path, body);
      sessionId = text(reply.data.id);
      requireQA(/^[\w-]+$/.test(sessionId));
      session = '/code/sessions/' + sessionId;
      return reply;
    }
    requireQA(path === session + '/side' && starts === 1 && ++questions === 1);
    return forward(path, body);
  }

  function scopedProjects(data: Fields) {
    const projects = entries(data.projects).filter((p) => p.name === project);
    group = projects.length ? text(projects[0].id) : undefined;
    const items = entries(data.items).filter((i) => i.sessionId === sessionId);
    return { version: data.version, projects, items };
  }

  async function relay({ path, method, body, authorization }: Request) {
    if (method === 'POST' && path === '/code/exchange' && body?.code === auth) return ok(grant(auth, 600));
    requireQA(authorization === 'Bearer ' + auth && (method === 'GET' || body));
    if (lifecycle && body) return lifecycleRequest(path, body);
    const paged = /^\/code\/sessions\?cursor=(?:[A-Za-z0-9_.\-*]|%[A-Fa-f0-9]{2})+$/.test(path);
    if (body) {
      requireQA(write);
      validateEdit(path, body, sessionId, project, group, lease);
    } else if (!paged) validateRead(path, session);

    const { status, data } = await forward(path, body);
    if (status >= 300) return { status, data: {} };
    if (path === '/code/sessions' || paged) {
      listed = true;
      const sessions = entries(data.sessions).filter((s) => s.id === sessionId);
      return { status, data: { sessions, next: data.next } };
    }
    if (path === '/code/projects') return { status, data: scopedProjects(data) };
    if (path === session + '/shell') {
      if (body?.op === 'close') {
        lease = undefined;
        closed = true;
      } else lease = text(data.id);
    }
    return { status, data };
  }

  try {
    await withPeer(target, 500000, relay, async (port) => {
      for (const test of labTests(mode)) {
        await target.test(
          app + '.LabTest#' + test,
          { port, nonce: auth, project, exercise: String(write), resize: String(resize) },
          app,
          300000,
        );
        requireQA(listed && (!write || closed));
        if (test === 'startJob') {
          requireQA(starts === 1);
          target.adb(['shell', 'am', 'force-stop', app]);
          target.adb(['shell', 'wm', 'size', '1920x1200']);
          target.adb(['shell', 'wm', 'density', '260']);
        }
      }
      requireQA(!lifecycle || (starts === 1 && questions === 1));
    });
    console.log('Android', mode, 'passed');
  } finally {
    const cleanup: Promise<unknown>[] = [];
    if (lifecycle || resize || local) {
      cleanup.push(target.shell('wm', 'size', 'reset'), target.shell('wm', 'density', 'reset'));
    }
    if (lease)
      cleanup.push(
        forward(session + '/shell', { op: 'close', id: lease }).then((reply) =>
          requireQA(reply.status === 200),
        ),
      );
    if (write && group)
      cleanup.push(
        (async () => {
          const result = await forward('/code/projects');
          requireQA(result.status === 200);
          if (entries(result.data.projects).some((p) => p.id === group && p.name === project)) {
            const removed = await forward('/code/projects', {
              action: 'remove',
              version: result.data.version,
              projectId: group,
            });
            requireQA(removed.status === 200);
          }
        })(),
      );
    const results = await Promise.allSettled(cleanup);
    requireQA(results.every((item) => item.status === 'fulfilled'));
  }
}

if (import.meta.main)
  runScenario('Lab failed. Verify the selected emulator, task and build.', async () => {
    const [serial, config, mode = 'read'] = process.argv.slice(2);
    const requested = modes.find((name) => name === mode);
    requireQA(config && requested);
    const target = emulator(serial, true);
    const { sessionId, token } = labConfig(JSON.parse(readFileSync(config, 'utf8').replace(/^\uFEFF/, '')));
    await lab(target, requested, sessionId, remote(token));
  });
