// Dedicated QA package only. Transfer the short-lived device grant over stdin.
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { isDeepStrictEqual } from 'node:util';
import { app, device, withReverse, type Device } from '../lib/device.ts';
import {
  fields,
  entries,
  requireQA,
  runScenario,
  text,
  statusOf,
  loadAdapter,
  type Fields,
  type PairedAdapter,
} from '../lib/contracts.ts';

const qaApp = app + '.qa.pilot89';

async function main() {
  const [helper, taskFile] = process.argv.slice(2);
  const serial = process.env.QA_TARGET;
  requireQA(serial && taskFile && helper && process.env.QA_PROJECT_PORT === '24982');
  const target = device(serial);
  const adb = target.adb;
  requireQA(adb(['shell', 'run-as', qaApp, 'pwd']).endsWith('/' + qaApp));
  const sessionId = readFileSync(taskFile, 'utf8').trim();
  requireQA(/^[a-f0-9-]{36}$/i.test(sessionId));
  await projectHandoff(target, sessionId, await loadAdapter(helper, true));
}

export async function projectHandoff(target: Device, sessionId: string, { call, paired }: PairedAdapter) {
  const name = 'Handoff QA ' + randomUUID().slice(0, 8);
  const adb = target.adb;
  const snapshot = () => call('/code/sessions/' + sessionId);
  const catalog = () => call('/code/projects');
  const update = (state: Fields, change: Fields) =>
    call('/code/projects', { version: state.version, ...change });
  const before = await catalog();
  const session = await snapshot();
  const review = fields(session.review);
  requireQA(session.state === 'review' && Array.isArray(review.files) && review.files.length === 1);
  requireQA(!entries(before.items).some((item) => item.sessionId === sessionId));
  requireQA(!entries(before.projects).some((project) => project.name === name));

  await withReverse(
    target,
    '24982',
    async (port) => {
      let token: string | undefined;
      try {
        const created = await update(before, { action: 'create', name });
        const projectId = text(entries(created.projects).find((project) => project.name === name)?.id);
        const pinned = await update(created, { action: 'pinProject', projectId, pinned: true });
        await update(pinned, { action: 'assign', sessionId, projectId });
        console.log('Host created and pinned QA project and assigned the existing review.');

        token = await paired();
        const data = {
          sessionId,
          name,
          projectId,
          version: session.version,
          revision: review.revision,
          token,
        };
        adb(
          [
            'shell',
            '-T',
            'run-as ' + qaApp + " sh -c 'umask 077; mkdir -p cache && cat > cache/project-handoff'",
          ],
          JSON.stringify(data),
        );
        await target.test(app + '.projects.ProjectHandoffUiTest', { qaProjectPort: port }, qaApp, 100000);
        const after = await catalog();
        requireQA(entries(after.projects).some((project) => project.id === projectId && !project.pinned));
        requireQA(
          entries(after.items).some((item) => item.sessionId === sessionId && item.projectId === projectId),
        );
        console.log('Android reopened the review and unpinned the project. Host confirmed both values.');
      } finally {
        try {
          if (token) {
            await call('/code/logout', {}, token);
            const denied = await call('/code/projects', undefined, token).then(
              () => false,
              (e) => [401, 403].includes(statusOf(e) ?? 0),
            );
            requireQA(denied);
            console.log('Device grant revoked and subsequent access denied.');
          }
        } finally {
          try {
            const current = await catalog();
            const project = entries(current.projects).find((p) => p.name === name);
            if (project) await update(current, { action: 'remove', projectId: project.id });
            const restored = await catalog();
            const final = await snapshot();
            requireQA(
              isDeepStrictEqual(restored.projects, before.projects) &&
                isDeepStrictEqual(restored.items, before.items),
            );
            requireQA(final.version === session.version && isDeepStrictEqual(final.review, session.review));
            console.log('Original project membership restored. Task version and full review unchanged.');
          } finally {
            if (token) adb(['shell', 'run-as', qaApp, 'rm', '-f', 'cache/project-handoff']);
          }
        }
      }
    },
    true,
  );
}

if (import.meta.main)
  runScenario('Project handoff failed. Check the dedicated QA package and adapter.', main);
