// Disposable emulator only. Provide a host adapter exporting call(path, body, token).
// The adapter issues Assistant pairing codes for a local test account. Only the
// code grant goes to the device. Neither credential is passed through adb.
const {execFileSync, execFile} = require('node:child_process')
const {once} = require('node:events')
const {createServer} = require('node:http')
const {randomUUID} = require('node:crypto')
const {resolve} = require('node:path')
const {pathToFileURL} = require('node:url')
const {promisify} = require('node:util')
const [serial, helper] = process.argv.slice(2)
const app = 'com.gaiaframework.code.android'
const adb = (...args) => execFileSync('adb', ['-s', serial, ...args], {encoding:'utf8', stdio:'pipe'})

async function main() {
  if(!/^emulator-\d+$/.test(serial) || !helper || adb('emu','avd','name').split(/\s/)[0]!=='GaiaCodePhone') throw Error()
  const {call} = await import(pathToFileURL(resolve(helper)).href)
  const nonce = randomUUID()
  const grants = []
  let active, outage = false, signedOut = false
  async function relay(req) {
    const path = req.url.slice('/api/v1'.length)
    if (!req.url.startsWith('/api/v1/code/')) throw Error()
    let body = ''
    for await(const chunk of req) {
      body += chunk
      if(body.length>4096) throw Error()
    }
    if (req.method==='POST' && path==='/code/exchange' && JSON.parse(body).code===nonce && grants.length<3) {
      const {code} = await call('/code/pairings',{})
      const grant = await call('/code/exchange',{code})
      active = grant.token
      grants.push(active)
      // Fast-forward just the local credential deadline for the second pairing.
      if(grants.length===2) grant.expiresAt = new Date(Date.now()+9000).toISOString()
      return grant
    }
    if (!active || req.headers.authorization!=='Bearer '+active) throw Error()
    if (req.method==='POST' && path==='/code/logout' && grants.length===3) {
      const data = await call(path,{},active)
      signedOut = true
      return data
    }
    if (req.method!=='GET' || !['/code/capabilities','/code/sessions','/code/projects'].includes(path)) throw Error()
    if(path==='/code/capabilities' && outage) {
      outage=false
      throw Object.assign(new Error(),{status:503})
    }
    const data = await call(path,undefined,active)
    if(path==='/code/capabilities') return data
    return path==='/code/sessions'?{sessions:[]}:{version:data.version,projects:[],items:[]}
  }
  const server = createServer((req,res)=>relay(req).then(data=>{
    res.writeHead(200, {'content-type':'application/json','cache-control':'no-store'})
    res.end(JSON.stringify(data))
  }, e=>{res.writeHead(e.status || 403);res.end('{}')}))
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const port=String(server.address().port)
  const address='tcp:'+port
  let bound=false
  try {
    adb('reverse','--no-rebind',address,address)
    bound=true
    for (const test of ['optIn','afterOutage','reopen','afterRevocation']) {
      adb('shell','am','force-stop',app)
      const args=['-s',serial,'shell','am','instrument','-w','-e','class',app+'.connection.PairingTest#'+test,
        '-e','nonce',nonce,'-e','authPort',port,app+'.test/androidx.test.runner.AndroidJUnitRunner']
      const {stdout}=await promisify(execFile)('adb',args,{timeout:100000})
      if(!stdout.includes('OK (1 test)')) {
        console.log(test,'failed',stdout.match(/PairingTest.kt:\d+/g)?.slice(0,4))
        throw Error()
      }
      if(test==='optIn') outage=true
      if(test==='reopen'){
        if(grants.length!==1) throw Error()
        await call('/code/logout',{},active)
      }
      console.log(test,'passed')
    }
    if(grants.length!==3 || !signedOut) throw Error()
    console.log('Pairing, process restart, server revocation, accelerated expiry, re-pair and logout passed.')
  } finally {
    if(bound) adb('reverse','--remove',address)
    server.close()
    server.closeAllConnections()
    for(const token of grants) {
      try {await call('/code/logout',{},token)}
      catch(e) { if(e.status!==401) throw Error() }
    }
  }
}

main().catch(()=>{console.error('Pairing validation failed. Check the isolated emulator and QA server.');process.exitCode=1})
