import { execFile, execFileSync } from 'node:child_process';
import { posix, win32 } from 'node:path';
import { promisify } from 'node:util';
import { requireQA } from './contracts.ts';

export const app = 'com.gaiaframework.code.android';
const execute = promisify(execFile);

/** Use the configured SDK even when another adb is available on PATH. */
export function adbExecutable(env: NodeJS.ProcessEnv, platform = process.platform): string {
  const root = env.ANDROID_HOME || env.ANDROID_SDK_ROOT;
  const path = platform === 'win32' ? win32 : posix;
  requireQA(root && path.isAbsolute(root));
  return path.join(root, 'platform-tools', platform === 'win32' ? 'adb.exe' : 'adb');
}

export interface Device {
  adb: (args: string[], input?: string) => string;
  shell: (...args: string[]) => Promise<string>;
  test: (
    suite: string,
    options: Record<string, string>,
    packageName?: string,
    timeout?: number,
  ) => Promise<void>;
}

export function device(serial: string): Device {
  requireQA(serial && /^\w[\w.:-]*$/.test(serial));
  const adb = adbExecutable(process.env);
  return {
    test: (suite, options, packageName, timeout) => instrument(adb, serial, suite, options, packageName, timeout),
    adb: (args, input) =>
      execFileSync(adb, ['-s', serial, ...args], {
        encoding: 'utf8',
        stdio: 'pipe',
        timeout: 100000,
        input,
      }).trim(),
    shell: async (...args) =>
      (await execute(adb, ['-s', serial, 'shell', ...args], { timeout: 45000 })).stdout,
  };
}

export function emulator(serial: string, family = false): Device {
  requireQA(/^emulator-\d+$/.test(serial));
  const target = device(serial);
  const name = target.adb(['emu', 'avd', 'name']).split(/\s/)[0];
  requireQA(family ? name.startsWith('GaiaCode') : name === 'GaiaCodePhone');
  return target;
}

async function instrument(
  adb: string,
  serial: string,
  suite: string,
  options: Record<string, string>,
  packageName = app,
  timeout = 90000,
) {
  const args = ['-s', serial, 'shell', 'am', 'instrument', '-w', '-e', 'class', suite];
  for (const [key, value] of Object.entries(options)) args.push('-e', key, value);
  args.push(packageName + '.test/androidx.test.runner.AndroidJUnitRunner');
  const { stdout } = await execute(adb, args, { timeout });
  if (!stdout.includes('OK (1 test)')) {
    console.error('Instrumentation failed', suite, stdout.match(/\b\w+Test\.kt:\d+/g)?.slice(0, 4) ?? []);
    throw new Error('Instrumentation failed');
  }
}

export async function withReverse(
  target: Device,
  hostPort: string,
  run: (port: string) => Promise<void>,
  dynamic = false,
) {
  const destination = 'tcp:' + hostPort;
  const reply = target.adb(['reverse', '--no-rebind', dynamic ? 'tcp:0' : destination, destination]);
  const port = dynamic ? reply : hostPort;
  requireQA(/^\d+$/.test(port) && Number(port) > 0 && Number(port) <= 65535);
  try {
    await run(port);
  } finally {
    // Only remove the binding this process successfully reserved.
    target.adb(['reverse', '--remove', 'tcp:' + port]);
  }
}
