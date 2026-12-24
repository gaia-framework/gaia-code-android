// Synthetic in-process companion to pairing.cjs. No production account or server.
import {randomBytes} from 'node:crypto'

const credentials = new Set()
let pending
const key = () => randomBytes(32).toString('base64url')

export async function call(path, body, bearer) {
  if (path === '/code/pairings' && !bearer) {
    pending = key()
    return {code:pending}
  }
  if (path === '/code/exchange' && pending && body.code === pending) {
    pending = undefined
    const token = 'gc_' + key()
    credentials.add(token)
    return {token, expiresAt:new Date(Date.now()+300000).toISOString()}
  }
  if (!credentials.has(bearer)) throw Object.assign(new Error(), {status:401})
  if (path === '/code/logout') {
    credentials.delete(bearer)
    return {}
  }
  if (path === '/code/capabilities') return {enabled:true,version:1,interactive:true}
  if (path === '/code/sessions') return {sessions:[]}
  throw Error('Unexpected route')
}
