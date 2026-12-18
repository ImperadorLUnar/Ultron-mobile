import { test } from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { readFileSync } from 'node:fs'
import worker from './index.mjs'

const token = crypto.randomUUID()
const base = { provider: 'nvidia', message: 'Olá' }
function fixture(t) {
  const db = new DatabaseSync(':memory:')
  db.exec(readFileSync(new URL('schema.sql', import.meta.url), 'utf8'))
  t.after(() => db.close())
  const env = { APP_TOKEN: token, NVIDIA_API_KEY: 'test-n', OPENROUTER_API_KEY: 'test-o',
    DB: { prepare: sql => ({ bind: minute => ({ first: () => db.prepare(sql).get(minute) }) }) } }
  const send = (data = base, auth = token) => {
    const body = JSON.stringify(data)
    return worker.fetch(new Request('https://example.org/v1/chat', {
      method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + auth,
        'Content-Length': String(Buffer.byteLength(body)) }, body
    }), env)
  }
  const calls = []
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    calls.push([url, options])
    return Response.json({ choices: [{ message: { content: ' Bom dia! ', tool_calls: [{}] } }] })
  })
  return { env, db, send, calls }
}

test('autenticação e validação precedem o acesso externo', async t => {
  const {send, calls} = fixture(t)
  assert.equal((await send(base, 'bad')).status, 401)
  for (const input of [{provider:'constructor'}, {message:' '}, {message:'x'.repeat(3001)},
    {context:[{role:'system', content:'injetar'}]}]) {
    assert.equal((await send({...base,...input})).status, 400)
  }
  assert.equal(calls.length, 0)
})
test('destinos fixos, contexto filtrado e resposta somente de texto', async t => {
  const {send, calls} = fixture(t)
  for (const provider of ['nvidia', 'openrouter']) {
    const result = await send({...base, provider, extra:'private', context:[{role:'user',content:'Oi',secret:'private'}]})
    assert.deepEqual(await result.json(), {reply:'Bom dia!'})
    const [url, opts] = calls.at(-1)
    assert.equal(new URL(url).host, provider === 'nvidia' ? 'integrate.api.nvidia.com' : 'openrouter.ai')
    assert.equal(opts.headers.Authorization, provider === 'nvidia' ? 'Bearer test-n' : 'Bearer test-o')
    assert.ok(!opts.body.includes('private') && !opts.body.includes(token))
  }
})
test('SQL real limita chamadas, reinicia por minuto e não armazena texto', async t => {
  const {db, send, calls} = fixture(t)
  t.mock.method(Date, 'now', () => 60000)
  for (let i=0; i<12; i++) assert.equal((await send()).status, 200)
  assert.equal((await send()).status, 429)
  assert.equal(calls.length, 12)
  db.exec('UPDATE quota SET minute=0')
  assert.equal((await send()).status, 200)
  assert.deepEqual({...db.prepare('SELECT * FROM quota').get()}, {id:1, minute:1, requests:1})
})
test('falhas do D1, configuração ou provedor não vazam detalhes', async t => {
  const {env, send} = fixture(t)
  globalThis.fetch.mock.mockImplementation(() => { throw Error(token) })
  const result = await send()
  assert.equal(result.status, 502)
  assert.ok(!(await result.text()).includes(token))
  delete env.NVIDIA_API_KEY
  assert.equal((await send()).status, 503)
  delete env.DB
  assert.equal((await send({...base, provider:'openrouter'})).status, 503)
})
