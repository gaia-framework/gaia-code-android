// Disposable emulator and dedicated lab task only. No bearer token on the device.
const {execFileSync,execFile}=require("node:child_process")
const {promisify}=require("node:util")
const {createServer}=require("node:http")
const {once}=require("node:events")
const {readFileSync}=require("node:fs")
const {randomUUID}=require("node:crypto")
const [serial,config,mode="read"]=process.argv.slice(2)
if(!/^emulator-[0-9]+$/.test(serial)||!["read","exercise","lifecycle","resize","local"].includes(mode))throw Error("Use a disposable emulator")
const adb=(...args)=>execFileSync("adb",["-s",serial,...args],{encoding:"utf8",stdio:"pipe"})
const auth=randomUUID()
const prefix="/api/v1/code/"
const local=mode==="local"
const write=mode==="exercise"
const resize=mode==="resize"
const lifecycle=mode==="lifecycle"
let starts=0, questions=0
const project="Android-"+randomUUID().slice(0,8)
const app="com.gaiaframework.code.android"
const ops=[]
let qa,session,lease,group
async function forward(path,body) {
  const result=await fetch(qa.endpoint+"/code/"+path,{
    method:body?"POST":"GET",
    body:body?JSON.stringify(body):undefined,
    headers:{Authorization:"Bearer "+qa.token,"Content-Type":"application/json"},
    redirect:"error",signal:AbortSignal.timeout(130000)
  })
  if(!result.ok) return [result.status,{}]
  return [result.status,await result.json()]
}
async function relay(req) {
  if(!req.url.startsWith(prefix))throw Error()
  const path=req.url.slice(prefix.length)
  const paged=/^sessions\?cursor=(?:[A-Za-z0-9_.\-*]|%[A-Fa-f0-9]{2})+$/.test(path)
  let text=""
  for await(const chunk of req){text+=chunk;if(text.length>500000) throw Error()}
  const body=text?JSON.parse(text):undefined
  if(path==="exchange" && body?.code===auth)return [200,{token:auth,expiresAt:new Date(Date.now()+600000).toISOString()}]
  if(req.headers.authorization!=="Bearer "+auth)throw Error()
  if(lifecycle && body) {
    if(path==="sessions" && body.targetId==="lab" && body.model==="openai/gpt-6-luna" && ++starts===1) {
      const reply=await forward(path,body)
      if(!reply[1].id)throw Error()
      qa.sessionId=reply[1].id
      session="sessions/"+qa.sessionId
      console.log("Task accepted",reply[0],reply[1].state)
      return reply
    }
    if(path===session+"/side" && starts===1 && ++questions===1){
      const result=await forward(path,body)
      console.log("Side chat",result[0])
      return result
    }
    throw Error()
  }
  if(body) {
    if(!write)throw Error()
    if(path==="projects") {
      if(body.sessionId && body.sessionId!==qa.sessionId)throw Error()
      if(body.action==="create" ? body.name!==project : body.projectId && body.projectId!==group)throw Error()
      if(!["create","pin","assign","pinProject","remove"].includes(body.action)) throw Error()
    } else if(path===session+"/shell") {
      if(body.op==="line" && !["pwd","cd src","echo ANDROID_SHELL_OK"].includes(body.line))throw Error()
    } else if(path===session+"/file") {
      if(body.path!=="docs/testing.md") throw Error()
    } else if(path===session+"/actions") {
      if(!["stage","unstage"].includes(body.action)||body.path!=="docs/testing.md")throw Error()
    } else throw Error()
  } else if(!["capabilities","sessions","projects",session,session+"/tree",session+"/side",session+"/freshness"].includes(path)
      && !paged && !path.startsWith(session+"/diff?scope=") && !path.startsWith(session+"/file?path="))throw Error()
  const [status,result]=await forward(path,body)
  const name=body?.op||body?.action||path.split("?")[0].split("/").pop()
  if(body || status>=400) console.log((name===qa.sessionId?"session":name),status)
  if((path==="sessions"||paged)&&result.sessions)result.sessions=result.sessions.filter(s=>s.id===qa.sessionId)
  if(path==="projects"&&result.items){
    group=result.projects.find(p=>p.name===project)?.id
    result.projects=result.projects.filter(p=>p.id===group)
    result.items=result.items.filter(i=>i.sessionId===qa.sessionId)
  }
  if(path===session+"/shell"&&status===200)lease=result.id
  if(status<300)ops.push(name)
  if(path===session+"/freshness")console.log("Local freshness",status,result.current===true?"verified":"unverified")
  return [status,result]
}
async function main(){
  qa=JSON.parse(readFileSync(config,"utf8").replace(/^\uFEFF/,""))
  if(qa.endpoint!=="http://127.0.0.1:24562/api/v1"||!/^[a-zA-Z0-9_-]+$/.test(qa.sessionId)||!qa.token)throw Error()
  if(!adb("emu","avd","name").startsWith("GaiaCode"))throw Error()
  session="sessions/"+qa.sessionId
  const [status,task]=await forward(session)
  if(status!==200 || task.state!=="review")throw Error()
  if(local) {
    const [code,access]=await forward("capabilities")
    if(code!==200||!access.targets.some(t=>t.id===task.targetId && t.host.startsWith("Local Agent · ")))throw Error()
  } else if(task.targetId!=="lab")throw Error()
  const server=createServer((req,res)=>relay(req).then(([status,body])=>{
    res.writeHead(status,{"Content-Type":"application/json"})
    res.end(JSON.stringify(body))
  },()=>{res.writeHead(403);res.end("{}")}))
  server.listen(0,"127.0.0.1")
  await once(server,"listening")
  const address="tcp:"+server.address().port
  try{
    adb("reverse","--no-rebind",address,address)
    for(const test of lifecycle?["startJob","reopenJob"]:local?["localCheckout"]:["retainedLab"]){
    const args=["-s",serial,"shell","am","instrument","-w","-e","class",app+".LabTest#"+test,"-e","port",String(server.address().port),
      "-e","nonce",auth,"-e","project",project,"-e","exercise",String(write),"-e","resize",String(resize),app+".test/androidx.test.runner.AndroidJUnitRunner"]
    const {stdout}=await promisify(execFile)("adb",args,{timeout:300000})
    if(!stdout.includes("OK (1 test)")||!ops.includes("sessions")||(write&&!ops.includes("close"))) {
      console.log(stdout.split("\n").filter(l=>l.includes("LabTest.kt:")).slice(0,3))
      throw Error()
    }
    if(test==="startJob"){
      if(starts!==1) throw Error()
      adb("shell","am","force-stop",app)
      adb("shell","wm","size","1920x1200")
      adb("shell","wm","density","260")
      console.log("Stopped app, reopening on tablet")
    }
    }
    if(lifecycle && (starts!==1 || questions!==1)) throw Error()
    console.log("Android",mode,"passed")
  } finally {
    if(lifecycle||resize||local) {
      adb("shell","wm","size","reset")
      adb("shell","wm","density","reset")
    }
    server.close()
    server.closeAllConnections()
    adb("reverse","--remove",address)
    if(lease)await forward(session+"/shell",{op:"close",id:lease})
    if(write&&group){
      const [status,all]=await forward("projects")
      if(status===200&&all.projects.some(p=>p.id===group&&p.name===project))await forward("projects",{action:"remove",version:all.version,projectId:group})
    }
  }
}
main().catch(()=>{console.error("Lab failed. Verify the selected emulator, task and build.");process.exitCode=1})
