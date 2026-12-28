// Local managed QA only. Never write the host grant, personal data, or an existing task to the emulator.
const {execFile,execFileSync} = require('node:child_process')
const {randomUUID,randomBytes} = require('node:crypto')
const {once} = require('node:events')
const {createServer} = require('node:http')
const {resolve} = require('node:path')
const {pathToFileURL} = require('node:url')
const {setTimeout: wait} = require('node:timers/promises')
const {promisify} = require('node:util')

async function main() {
  const [serial,adapter,consent] = process.argv.slice(2)
  if(!/^emulator-\d+$/.test(serial) || !adapter || consent!=='--run-checks') throw Error('Use --run-checks on a disposable emulator with a QA adapter')
  const adb = (...args)=>execFileSync('adb',['-s',serial,...args],{encoding:'utf8',stdio:'pipe'})
  if(adb('emu','avd','name').split(/\s/)[0]!=='GaiaCodePhone') throw Error('Require GaiaCodePhone')
  const app='com.gaiaframework.code.android'
  const {paired,call}=await import(pathToFileURL(resolve(adapter)).href)
  const nonce=randomUUID()
  const local='gc_'+randomBytes(32).toString('base64url')
  let token,accepted,approved,exchange=0,posts=0,details=0,outage=false,retried=false,invalid=0
  async function route(req) {
    const path=req.url.replace(/^\/api\/v1/,'')
    let data=''
    for await (const chunk of req) { data+=chunk; if(data.length>1024)throw Error() }
    const body=data?JSON.parse(data):undefined
    if (path==='/code/exchange' && req.method==='POST' && body?.code===nonce && ++exchange===1) {
      return {token:local,expiresAt:new Date(Date.now()+600000).toISOString()}
    }
    if (req.headers.authorization!=='Bearer '+local) throw Error()
    if (path==='/code/routines' && req.method==='POST') {
      if (++posts!==1 || !approved || body.id!==approved.id || body.revision!==approved.revision ||
        !/^[a-z0-9-]{36}$/.test(body.requestId) || Object.keys(body).length!==3) throw Error()
      accepted=await call(path,{id:approved.id,revision:approved.revision,requestId:body.requestId},token)
      console.log('New checks-only task accepted, initial state',accepted.state)
      return accepted
    }
    if(req.method!=='GET' || body) throw Error()
    if(path==='/code/capabilities')return call(path,undefined,token)
    if(path==='/code/routines')return {routines:[{...approved,recentRuns:[]}]}
    if(path==='/code/projects')return {version:1,items:[],projects:[]}
    if(path==='/code/sessions') {
      if(!accepted)return {sessions:[]}
      const list=await call(path,undefined,token)
      return {sessions:list.sessions.filter(t=>t.id===accepted.id)}
    }
    if(accepted && path==='/code/sessions/'+accepted.id) {
      details++
      return call(path,undefined,token)
    }
    throw Error()
  }
  const peer=createServer(async(req,res)=>{
    res.setHeader('content-type','application/json')
    res.setHeader('cache-control','no-store')
    if(outage && req.url==='/api/v1/code/capabilities' && req.headers.authorization==='Bearer '+local){
      outage=false
      retried=true
      res.writeHead(503);res.end('{}');return
    }
    try {
      const result=await route(req)
      res.writeHead(200);res.end(JSON.stringify(result))
    } catch { invalid++;res.writeHead(403);res.end('{}') }
  })
  peer.listen(0,'127.0.0.1')
  await once(peer,'listening')
  const port=String(peer.address().port)
  const socket='tcp:'+port
  let bound=false
  async function instrument(method) {
    const {stdout}=await promisify(execFile)('adb',['-s',serial,'shell','am','instrument','-w','-e','class',
      app+'.connection.PairingTest#'+method,'-e','authPort',port,'-e','nonce',nonce,'-e','recovery','true',
      app+'.test/androidx.test.runner.AndroidJUnitRunner'],{timeout:90000})
    if(!stdout.includes('OK (1 test)')){
      console.error('Failure',method,stdout.match(/PairingTest\.kt:\d+/g)??[])
      throw Error()
    }
  }
  try {
    token=await paired()
    const caps=await call('/code/capabilities',undefined,token)
    const list=await call('/code/routines',undefined,token)
    approved=list.routines.find(r=>r.kind==='checks' && caps.targets.some(t=>t.id===r.targetId && !t.local && t.host==='Managed Docker'))
    if(!approved || !caps.routines || !caps.interactive)throw Error('Requires a managed checks-only QA routine')
    adb('reverse','--no-rebind',socket,socket);bound=true
    await instrument('startChecks')
    if(!accepted)throw Error()
    adb('shell','am','force-stop',app)
    let final=accepted
    for(let i=0;i<90 && ['running','queued','stopping'].includes(final.state);i++){
      await wait(1000)
      final=await call('/code/sessions/'+accepted.id,undefined,token)
    }
    if(final.state!=='review'||!final.review?.checks.some(c=>c.status==='passed')) throw Error()
    console.log('Backend completed checks. Saved review is available.')
    outage=true
    const before=details
    await instrument('recoverChecks')
    if(!retried || details<=before || invalid || exchange!==1 || posts!==1)throw Error()
    console.log('Process restart, temporary HTTP 503, explicit retry, saved review and activity recreation passed. One request. No repeat.')
  } finally {
    try {
      if(bound)adb('reverse','--remove',socket)
    } finally {
      peer.close()
      peer.closeAllConnections()
      if(token) {
        await call('/code/logout',{},token)
        const denied=await call('/code/capabilities',undefined,token).then(()=>false,e=>e.status===401)
        if(!denied)throw Error('Revocation unconfirmed')
        console.log('QA grant revoked. Reuse HTTP 401.')
      }
    }
  }
}
main().catch(e=>{ console.error('Recovery test failed',e.stack?.match(/routine-recovery\.cjs:\d+/g)); process.exitCode=1 })
