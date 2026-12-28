// A synthetic in-memory repository. No user repositories or credentials are involved.
const {execFileSync, execFile} = require('node:child_process')
const {once} = require('node:events')
const {createServer} = require('node:http')
const {promisify} = require('node:util')
const serial = process.argv[2]
const app = 'com.gaiaframework.code.android'
const adb = (...args) => execFileSync('adb',['-s',serial,...args],{encoding:'utf8',stdio:'pipe'})

async function main() {
  if (!/^emulator-\d+$/.test(serial) || adb('emu','avd','name').split(/\s/)[0] !== 'GaiaCodePhone') throw Error()
  const target = 'src/A+B/Feature #99999.kt'
  const files = Array.from({length:100000}, (_,i) => i===99999 ? target : 'src/Item'+i+'.kt')
  const task = {id:'demo',title:'Large project',repository:'Sample',branch:'topic',host:'Lab',
    targetId:'pc',model:'one',state:'review',version:1,updatedAt:'today'}
  const cursor = '+a/=&#?'
  let reads = 0, searched = false, rejected = false, opens = 0, invalid = false
  const server = createServer((req,res) => {
    function reply(data, status = 200) {
      res.writeHead(status,{'content-type':'application/json','cache-control':'no-store'})
      res.end(JSON.stringify(data))
    }
    const {pathname,searchParams:q} = new URL(req.url,'http://127.0.0.1')
    const fail = () => {invalid = true; reply({},400)}
    if (req.method !== 'GET' || req.headers.authorization !== 'Bearer synthetic') return fail()
    switch(pathname) {
      case '/api/v1/code/capabilities':
        return reply({enabled:true,version:1,interactive:true,canReview:true,
          targets:[{id:'pc',name:'Sample',host:'Lab',branch:'topic',interactive:true}]})
      case '/api/v1/code/sessions': return reply({sessions:[task]})
      case '/api/v1/code/sessions/demo': return reply(task)
      case '/api/v1/code/sessions/demo/tree': {
        reads++
        if (q.get('limit') !== '250' || (q.has('cursor') && q.get('cursor') !== cursor)) return fail()
        const query = q.get('q')?.toLowerCase()
        if (query === 'a+b/feature #99999') searched = true
        if (searched && q.has('cursor')) {
          rejected = true
          return reply({},409)
        }
        const matches = query ? files.filter(path=>path.toLowerCase().includes(query)) : files
        const start = q.has('cursor') ? 250 : 0
        return reply({files:matches.slice(start,start+250),next:matches.length > start+250 ? start ? 'next' : cursor : undefined})
      }
      case '/api/v1/code/sessions/demo/file':
        if (q.get('path') !== target) return fail()
        opens++
        return reply({path:target,content:'Synthetic source',revision:'digest'})
      default: return fail()
    }
  })
  server.listen(0,'127.0.0.1')
  await once(server,'listening')
  const port = String(server.address().port)
  const address = 'tcp:'+port
  let bound = false
  try {
    adb('reverse','--no-rebind',address,address)
    bound = true
    const {stdout} = await promisify(execFile)('adb',['-s',serial,'shell','am','instrument','-w','-e','class',
      app+'.editor.FileNavigationTest','-e','peerPort',port,app+'.test/androidx.test.runner.AndroidJUnitRunner'],{timeout:90000})
    console.log({paths:files.length,reads,searched,opens,rejected,invalid})
    if (!stdout.includes('OK (1 test)') || invalid || !searched || !rejected || opens !== 1) {
      console.log(stdout.slice(0,1000))
      throw Error()
    }
    console.log('Paged browser, search, open, return and stale-cursor recovery passed')
  } finally {
    if (bound) adb('reverse','--remove',address)
    server.close()
    server.closeAllConnections()
  }
}
main().catch(()=>{console.error('Isolated large file test failed');process.exitCode=1})
