// Disposable, empty GaiaCodePhone emulator only. Uses a synthetic local Code peer.
const {execFileSync, execFile} = require('node:child_process')
const {once} = require('node:events')
const {createServer} = require('node:http')
const {randomBytes, randomUUID} = require('node:crypto')
const {promisify} = require('node:util')
const {setTimeout: wait} = require('node:timers/promises')

const serial = process.argv[2]
const app = 'com.gaiaframework.code.android'
const assistant = 'com.gaiaframework.gaia.feature.code'
const adb = (...args) => execFileSync('adb', ['-s',serial,...args], {encoding:'utf8',stdio:'pipe'})
const shell = (...args) => adb('shell', ...args)
const asyncShell = async (...args) =>
  (await promisify(execFile)('adb',['-s',serial,'shell',...args],{timeout:45000})).stdout
const run = async (...args) => {
  const result = await promisify(execFile)('adb',['-s',serial,...args],{timeout:90000})
  if (!result.stdout.includes('OK (1 test)')) throw Error('Instrumentation failed')
}

async function main() {
  if (!/^emulator-\d+$/.test(serial) || adb('emu','avd','name').split(/\s/)[0] !== 'GaiaCodePhone') throw Error('Use a disposable GaiaCodePhone emulator')
  if (shell('wm','user-rotation').trim() !== 'free') throw Error('Start with free rotation')
  if (shell('wm','size').includes('Override') || shell('wm','density').includes('Override')) throw Error('Start without size overrides')
  const nonce = randomUUID()
  const token = 'gc_'+randomBytes(32).toString('base64url')
  let active = true, visible = true, posted = 0, details = 0, rejected = 0
  let task = {id:'handoff',title:'Handoff',repository:'Calendar',branch:'topic',host:'Lab',model:'one',state:'running',version:1,updatedAt:'now',message:'Live remote job'}
  async function peer(req) {
    if (req.method === 'POST') {
      let bytes = ''
      for await (const chunk of req) bytes += chunk
      if (++posted !== 1 || req.url !== '/api/v1/code/exchange' || JSON.parse(bytes).code !== nonce || req.headers.authorization) throw Error()
      return {token,expiresAt:new Date(Date.now()+300000).toISOString()}
    }
    if (!active || req.method !== 'GET' || req.headers.authorization !== 'Bearer '+token) throw Error()
    switch(req.url) {
      case '/api/v1/code/capabilities': return {enabled:true,version:1,interactive:true,canReview:true}
      case '/api/v1/code/sessions': return {sessions:visible?[task]:[]}
      case '/api/v1/code/sessions/handoff': {
        details++
        if (!visible) throw Error()
        return task
      }
    }
    throw Error()
  }
  const server = createServer((req,res) => peer(req).then(data=>{
    res.writeHead(200,{'content-type':'application/json','cache-control':'no-store'})
    res.end(JSON.stringify(data))
  }).catch(()=>{rejected++;res.writeHead(401);res.end()}))
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const port = String(server.address().port)
  const address = 'tcp:'+port
  let bound = false
  async function verify(label, expectedRotation) {
    for(let i=0;i<12;i++) {
      await wait(650)
      // Rotation and resizing can briefly leave UIAutomator without an active window.
      // Only retry the observation. Never repeat the handoff or a task operation.
      const xml = '/data/local/tmp/gaia-code-handoff-'+randomUUID()+'.xml'
      let screen
      try {
        const result = await asyncShell('uiautomator','dump',xml)
        if (!result.includes(xml)) {
          console.log('Waiting for the active window after a display change')
          continue
        }
        screen = await asyncShell('cat',xml)
      } finally {
        await asyncShell('rm','-f',xml)
      }
      if (screen.includes(label) && (expectedRotation === undefined || screen.includes('rotation="'+expectedRotation+'"'))) return
    }
    throw Error('Failed to display '+label)
  }
  function restart() {
    return asyncShell('am','start','-n',app+'/.MainActivity')
  }
  const open = () => run('shell','am','instrument','-w','-e','class',assistant+'.CodeHandoffTest',
    '-e','pilotPort',port,assistant+'.test/androidx.test.runner.AndroidJUnitRunner')
  try {
    adb('reverse','--no-rebind',address,address)
    bound = true
    shell('input','keyevent','KEYCODE_WAKEUP')
    shell('wm','dismiss-keyguard')
    await run('shell','am','instrument','-w','-e','class',app+'.connection.PairingTest#optIn',
      '-e','nonce',nonce,'-e','authPort',port,app+'.test/androidx.test.runner.AndroidJUnitRunner')
    shell('am','force-stop',app)
    await open()
    await verify('Live remote job')
    if (!details) throw Error('No authorized detail read')
    console.log('Cold, signature-protected Assistant to Code handoff passed')
    shell('wm','user-rotation','lock','1')
    await verify('Live remote job',1)
    shell('wm','user-rotation','lock','0')
    await verify('Live remote job',0)
    console.log('Rotation preserved the running task')
    shell('wm','size','1920x1200')
    shell('wm','density','260')
    await verify('Live remote job')
    shell('input','keyevent','KEYCODE_HOME')
    task = {...task, version:2, state:'review', message:'Remote checks finished'}
    await wait(1000)
    await restart()
    await verify('Remote checks finished')
    shell('wm','size','reset')
    shell('wm','density','reset')
    shell('am','force-stop',app)
    await wait(1000)
    await restart()
    await verify('Remote checks finished')
    console.log('Resize, background completion, phone and process recovery passed')
    visible = false
    const count = details
    await open()
    await verify('unavailable for the connected account')
    if (details !== count || rejected) throw Error('Private detail leaked')
    console.log('Wrong-account handoff made no detail request')
    active = false
    shell('input','keyevent','KEYCODE_HOME')
    await wait(1000)
    await restart()
    await verify('Connect again')
    if (!rejected || posted !== 1) throw Error('Unexpected request count')
    console.log('Revocation cleared access. One synthetic pairing, no mutating task requests')
  } finally {
    await asyncShell('wm','size','reset')
    await asyncShell('wm','density','reset')
    await asyncShell('wm','user-rotation','free')
    if (bound) adb('reverse','--remove',address)
    server.close()
    server.closeAllConnections()
  }
}

main().catch(e=>{
  const command = e.message?.match(/\bshell (wm|cat|rm|am|input|uiautomator)\b/)?.[1]
  console.error(e.message?.startsWith('Command failed')?'Device command failed: '+(command || 'adb')+' (exit '+e.code+')':e.message)
  process.exitCode=1
})
