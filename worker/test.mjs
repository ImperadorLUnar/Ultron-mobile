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
  const env = { APP_TOKEN: token, NVIDIA_API_KEY: 'test-n', OPENROUTER_API_KEY: 'test-o', GEMINI_API_KEY: 'test-g',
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
  const providers = [
    ['nvidia', 'https://integrate.api.nvidia.com/v1/chat/completions', 'test-n', 'nvidia/nemotron-3.5-lightning-30b-a3b'],
    ['openrouter', 'https://openrouter.ai/api/v1/chat/completions', 'test-o', 'openai/gpt-4o-mini'],
    ['gemini', 'https://generativelanguage.googleapis.com/v1beta/openai/chat/completions', 'test-g', 'gemini-3.5-flash-lite']
  ]
  for (const [provider, endpoint, key, model] of providers) {
    const result = await send({...base, provider, model:'untrusted-model', url:'https://example.org', extra:'private', context:[{role:'user',content:'Oi',secret:'private'}]})
    assert.deepEqual(await result.json(), {reply:'Bom dia!'})
    const [url, opts] = calls.at(-1)
    assert.equal(url, endpoint)
    assert.equal(opts.headers.Authorization, 'Bearer ' + key)
    assert.equal(JSON.parse(opts.body).model, model)
    assert.deepEqual(JSON.parse(opts.body).messages.slice(1), [
      {role:'user', content:'Oi'}, {role:'user', content:'Olá'}
    ])
    assert.ok(!opts.body.includes('private') && !opts.body.includes(token))
  }
})
test('Gemini só consulta o Google com chave configurada e aceita modelo definido no Worker', async t => {
  const {env, send, calls} = fixture(t)
  const input = {...base, provider: 'gemini'}
  const key = env.GEMINI_API_KEY
  delete env.GEMINI_API_KEY
  assert.equal((await send(input)).status, 503)
  assert.equal(calls.length, 0)

  env.GEMINI_API_KEY = key
  env.GEMINI_MODEL = 'gemini-3.8-flash'
  assert.equal((await send(input)).status, 200)
  assert.equal(JSON.parse(calls[0][1].body).model, 'gemini-3.8-flash')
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

test('voz fixa, segredo separado e áudio sem cache', async t => {
  const {env, db, calls} = fixture(t)
  const speak = (text, key = token) => worker.fetch(new Request('https://example.org/v1/speech', {
    method: 'POST', headers: {Authorization: 'Bearer ' + key, 'Content-Type': 'application/json'},
    body: JSON.stringify({ text, reference_id: 'override', context: ['private'] })
  }), env)
  assert.equal((await speak('Olá','bad')).status, 401)
  assert.equal((await speak('Olá')).status, 503)
  env.FISH_API_KEY = 'test-fish'
  for (const text of ['', null, 'a'.repeat(1201)]) assert.equal((await speak(text)).status, 400)
  assert.equal(calls.length, 0)
  globalThis.fetch.mock.mockImplementation((url, opts) => {
    calls.push([url, opts])
    return new Response('mp3', { headers: { 'Content-Type': 'audio/mpeg' } })
  })
  const audio = await speak('Olá')
  assert.equal(audio.headers.get('Cache-Control'), 'no-store')
  assert.equal(await audio.text(), 'mp3')
  const [[url, opts]] = calls
  assert.equal(url, 'https://api.fish.audio/v1/tts')
  assert.equal(opts.headers.Authorization, 'Bearer test-fish')
  assert.equal(opts.headers.model, 's3-pro-free')
  assert.deepEqual(JSON.parse(opts.body), {
    text: 'Olá', reference_id: '63e836cad21d4731967702e410769c6b', format: 'mp3'
  })
  globalThis.fetch.mock.mockImplementation(() => Response.json({private:true}))
  assert.equal((await speak('Oi')).status, 502)
  assert.equal(db.prepare('SELECT requests FROM quota').get().requests, 2)
})

test('router offers 8 fixed tools, validates the whole plan and rejects model consent', async t => {
  const {env} = fixture(t)
  const post = () => worker.fetch(new Request('https://example.org/v1/route', {
    method:'POST', headers:{Authorization:'Bearer '+token, 'Content-Type':'application/json'},
    body:JSON.stringify({provider:'gemini', message:'brilho e bateria'})
  }), env)
  let plan = [['set_brightness',{auto_mode:false,level_percent:25}],['get_device_status',{category:'battery'}]]
  globalThis.fetch.mock.mockImplementation((url, options) => {
    assert.equal(JSON.parse(options.body).tools.length, 8)
    return Response.json({choices:[{message:{tool_calls:plan.map(([name,args]) => ({
      type:'function',function:{name,arguments:JSON.stringify(args)}
    }))}}]})
  })
  assert.deepEqual((await (await post()).json()).calls, plan.map(([name,args]) => ({name,args})))
  const good = plan[0]
  for (const bad of [['shell',{}],['get_current_location',{system:true}],
    ['set_brightness',{auto_mode:false,level_percent:101}], ['set_volume',{stream:'music',delta:1,level_percent:20}],
    ['send_message',{target_app:'whatsapp',contact_name:'Maria',text:'Oi',confirmed:true}]]) {
    plan = [good,bad]
    assert.equal((await post()).status,422)
  }
  plan = Array(7).fill(good)
  assert.equal((await post()).status,422)
})

test('web answers require public sources', async t => {
  const {env} = fixture(t)
  const post = () => worker.fetch(new Request('https://example.org/v1/search', {
    method:'POST', headers:{Authorization:'Bearer '+token, 'Content-Type':'application/json'},
    body:JSON.stringify({provider:'gemini', message:'energia solar'})
  }), env)
  const candidate = {content:{parts:[{text:'Resumo'}]}}
  globalThis.fetch.mock.mockImplementation(() => Response.json({candidates:[candidate]}))
  assert.equal((await post()).status,502)
  candidate.groundingMetadata = {groundingChunks:[{web:{title:'Fonte',uri:'https://example.org/'}}]}
  assert.equal((await (await post()).json()).sources[0].title,'Fonte')
})

test('visão exige autenticação e separa a imagem de histórico e ferramentas', async t => {
  const {env,calls} = fixture(t)
  const image = Buffer.concat([Buffer.from([255,216,255]), Buffer.alloc(60000), Buffer.from([255,217])]).toString('base64')
  const view = (jpeg,key=token) => worker.fetch(new Request('https://example.org/v1/vision',{
    method:'POST', headers:{Authorization:'Bearer '+key,'Content-Type':'application/json'},
    body:JSON.stringify({image:jpeg,question:'O que vê?',context:['private'],tools:['open_app']})
  }),env)
  assert.equal((await view(image,'wrong')).status,401)
  assert.equal((await view('bad')).status,400)
  assert.equal((await view(image.repeat(20))).status,413)
  assert.equal(calls.length,0)
  const answer = {candidates:[{content:{parts:[{text:'Azul'}]}}]}
  globalThis.fetch.mock.mockImplementation(async (url,options) => {
    const body = JSON.parse(options.body)
    assert.equal(body.contents[0].parts[1].inlineData.data,image)
    assert.equal(body.tools,undefined)
    assert.ok(!options.body.includes('private'))
    return Response.json(answer)
  })
  assert.deepEqual(await (await view(image)).json(),{reply:'Azul'})
})
