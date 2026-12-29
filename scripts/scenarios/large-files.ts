// Synthetic repository. No user files or credentials.
import { app, emulator, type Device } from '../lib/device.ts';
import { requireQA, runScenario } from '../lib/contracts.ts';
import { ok, withPeer, type Request } from '../lib/peer.ts';

export async function largeFiles(device: Device) {
  const target = 'src/A+B/Feature #99999.kt';
  const files = Array.from({ length: 100000 }, (_, i) => (i === 99999 ? target : 'src/Item' + i + '.kt'));
  const task = {
    id: 'demo',
    title: 'Large project',
    repository: 'Sample',
    branch: 'topic',
    host: 'Lab',
    targetId: 'pc',
    model: 'one',
    state: 'review',
    version: 1,
    updatedAt: 'today',
  };
  const cursor = '+a/=&#?';
  let reads = 0,
    searched = false,
    rejected = false,
    opens = 0,
    invalid = false;

  function tree(q: URLSearchParams) {
    reads++;
    if (q.get('limit') !== '250' || (q.has('cursor') && q.get('cursor') !== cursor))
      throw new Error('Unexpected file request');
    const query = q.get('q')?.toLowerCase();
    if (query === 'a+b/feature #99999') searched = true;
    if (searched && q.has('cursor')) {
      rejected = true;
      return { status: 409, data: {} };
    }
    const matches = query ? files.filter((path) => path.toLowerCase().includes(query)) : files;
    const start = q.has('cursor') ? 250 : 0;
    const next = start ? 'next' : cursor;
    return ok({
      files: matches.slice(start, start + 250),
      next: matches.length > start + 250 ? next : undefined,
    });
  }

  function route({ path, method, authorization }: Request) {
    const { pathname, searchParams: q } = new URL(path, 'http://127.0.0.1');
    requireQA(method === 'GET' && authorization === 'Bearer synthetic');
    switch (pathname) {
      case '/code/capabilities':
        return ok({
          enabled: true,
          version: 1,
          interactive: true,
          canReview: true,
          targets: [{ id: 'pc', name: 'Sample', host: 'Lab', branch: 'topic', interactive: true }],
        });
      case '/code/projects':
        return ok({ version: 1, items: [], projects: [] });
      case '/code/sessions':
        return ok({ sessions: [task] });
      case '/code/sessions/demo':
        return ok(task);
      case '/code/sessions/demo/tree':
        return tree(q);
      case '/code/sessions/demo/file':
        if (q.get('path') !== target) throw new Error('Unexpected file request');
        opens++;
        return ok({ path: target, content: 'Synthetic source', revision: 'digest' });
      default:
        throw new Error('Unexpected file request');
    }
  }

  await withPeer(
    device,
    0,
    route,
    async (peerPort) => {
      await device.test(app + '.editor.FileNavigationTest', { peerPort });
      console.log({ paths: files.length, reads, searched, opens, rejected, invalid });
      requireQA(!invalid && searched && rejected && opens === 1);
      console.log('Paging, search, open, return and stale-cursor recovery passed.');
    },
    () => {
      invalid = true;
      return 400;
    },
  );
}

if (import.meta.main)
  runScenario('Isolated file test failed.', async () => {
    await largeFiles(emulator(process.argv[2]));
  });
