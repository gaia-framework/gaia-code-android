// Requires a disposable Code-only session with a one-file review, its own
// QA package, and an isolated lab helper exporting call() and paired().
// No bearer token or pairing code goes into argv, logs or host files.
const { execFileSync } = require('node:child_process')
const { randomUUID } = require('node:crypto')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { pathToFileURL } = require('node:url')
const { isDeepStrictEqual } = require('node:util')

const app = 'com.gaiaframework.code.android.qa.pilot89'
const device = process.env.QA_TARGET
const [helper, taskFile] = process.argv.slice(2)
const name = 'Handoff QA ' + randomUUID().slice(0, 8)

function requireQA(condition) {
  if (!condition) throw Error('Invalid QA state')
}

function adb(args, input) {
  try {
    return execFileSync('adb', ['-s', device, ...args], {
      encoding: 'utf8', stdio: 'pipe', timeout: 100000, input
    }).trim()
  } catch (error) {
    const failures = error.stdout?.match(/ProjectHandoffUiTest\.kt:\d+|[\w.]+(?:Error|Exception)\b/g)
    console.log('Instrumentation stage:', args[0], args[1], failures?.slice(0, 5))
    throw error
  }
}

async function main() {
  requireQA(device && taskFile && helper && process.env.QA_PROJECT_PORT === '24982')
  requireQA(adb(['shell', 'run-as', app, 'pwd']).endsWith('/' + app))
  const { call, paired } = await import(pathToFileURL(resolve(helper)).href)
  const sessionId = readFileSync(taskFile, 'utf8').trim()
  requireQA(/^[a-f0-9-]{36}$/i.test(sessionId))
  const snapshot = () => call('/code/sessions/' + sessionId)
  const catalog = () => call('/code/projects')
  const update = (state, change) => call('/code/projects', { version: state.version, ...change })
  const before = await catalog()
  const session = await snapshot()
  requireQA(session.state === 'review' && session.review?.files?.length === 1)
  requireQA(!before.items.some(item => item.sessionId === sessionId))
  requireQA(!before.projects.some(project => project.name === name))

  let address
  let token
  try {
    const port = adb(['reverse', '--no-rebind', 'tcp:0', 'tcp:24982'])
    requireQA(/^\d+$/.test(port))
    address = 'tcp:' + port
    const created = await update(before, { action: 'create', name })
    const projectId = created.projects.find(project => project.name === name).id
    const pinned = await update(created, { action: 'pinProject', projectId, pinned: true })
    await update(pinned, { action: 'assign', sessionId, projectId })
    console.log('Host created and pinned QA project and assigned the existing review.')

    token = await paired()
    const data = { sessionId, name, projectId, version: session.version, revision: session.review.revision, token }
    adb(['shell', '-T', "run-as " + app + " sh -c 'umask 077; mkdir -p cache && cat > cache/project-handoff'"], JSON.stringify(data))
    const result = adb([
      'shell', 'am', 'instrument', '-w', '-e', 'class', 'com.gaiaframework.code.android.projects.ProjectHandoffUiTest',
      '-e', 'qaProjectPort', port, app + '.test/androidx.test.runner.AndroidJUnitRunner'
    ])
    if (!result.includes('OK (1 test)')) {
      console.log('Instrumentation failure locations:', result.match(/ProjectHandoffUiTest\.kt:\d+/g)?.slice(0, 3))
      throw Error('Device test failed')
    }
    const after = await catalog()
    requireQA(after.projects.some(project => project.id === projectId && !project.pinned))
    requireQA(after.items.some(item => item.sessionId === sessionId && item.projectId === projectId))
    console.log('Android reopened the review and unpinned the project. Host confirmed both values.')
  } finally {
    try {
      if (token) {
        await call('/code/logout', {}, token)
        const denied = await call('/code/projects', undefined, token).then(() => false, e => [401, 403].includes(e.status))
        requireQA(denied)
        console.log('Device grant revoked and subsequent access denied.')
      }
    } finally {
      try {
        const current = await catalog()
        const project = current.projects.find(p => p.name === name)
        if (project) await update(current, { action: 'remove', projectId: project.id })
        const restored = await catalog()
        const final = await snapshot()
        requireQA(isDeepStrictEqual(restored.projects, before.projects) && isDeepStrictEqual(restored.items, before.items))
        requireQA(final.version === session.version && isDeepStrictEqual(final.review, session.review))
        console.log('Original project membership restored. Task version and full review unchanged.')
      } finally {
        try {
          if (token) adb(['shell', 'run-as', app, 'rm', '-f', 'cache/project-handoff'])
        } finally {
          if (address) adb(['reverse', '--remove', address])
        }
      }
    }
  }
}

main().catch(error => {
  console.error('Project handoff failed.', error.status || '')
  process.exitCode = 1
})
