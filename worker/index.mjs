// Each adapter owns its destination. No URLs, model IDs or tool calls from the client.
const providers = new Map([
  ['nvidia', {
    url: 'https://integrate.api.nvidia.com/v1/chat/completions',
    key: 'NVIDIA_API_KEY', model: 'NVIDIA_MODEL',
    fallback: 'nvidia/nemotron-3.5-lightning-30b-a3b'
  }],
  ['openrouter', {
    url: 'https://openrouter.ai/api/v1/chat/completions',
    key: 'OPENROUTER_API_KEY', model: 'OPENROUTER_MODEL',
    fallback: 'openai/gpt-4o-mini'
  }],
  ['gemini', {
    url: 'https://generativelanguage.googleapis.com/v1beta/openai/chat/completions',
    key: 'GEMINI_API_KEY', model: 'GEMINI_MODEL',
    fallback: 'gemini-3.5-flash-lite'
  }]
])

const headers = { 'Cache-Control': 'no-store' }
const fail = status => Response.json({ error: status }, { status, headers })
const digest = s => crypto.subtle.digest('SHA-256', new TextEncoder().encode(s))

async function authorized(request, token) {
  const supplied = request.headers.get('Authorization')
  if (!token || token.length < 32 || !supplied || supplied.length > 520) return false
  const [a, b] = await Promise.all([digest('Bearer ' + token), digest(supplied)])
  const expected = new Uint8Array(a), actual = new Uint8Array(b)
  let diff = 0
  for (let i = 0; i < expected.length; i++) diff |= expected[i] ^ actual[i]
  return diff === 0
}

async function consumeQuota(db) {
  const minute = Math.floor(Date.now() / 60000)
  // Atomic UPSERT, bounded to one row for a single-user installation.
  return db.prepare(`INSERT INTO quota(id, minute, requests) VALUES (1, ?, 1)
    ON CONFLICT(id) DO UPDATE SET minute = excluded.minute,
    requests = CASE WHEN quota.minute = excluded.minute THEN quota.requests + 1 ELSE 1 END
    WHERE quota.minute != excluded.minute OR quota.requests < 12 RETURNING requests`)
    .bind(minute).first()
}

function messagesFor(data) {
  const valid = (s, max) => typeof s === 'string' && s.trim() && s.length <= max
  const { message, personality = '', context = [] } = data
  if (!valid(message, 3000) || typeof personality !== 'string' || personality.length > 500 ||
      !Array.isArray(context) || context.length > 6 ||
      context.some(item => !['user','assistant'].includes(item?.role) || !valid(item.content, 1500))) return
  return [
    { role: 'system', content: 'Você é Ultron Mobile. Responda em português brasileiro. Você só conversa. Nunca alegue ter executado ações no telefone. Estilo solicitado pelo usuário: ' + personality },
    ...context.map(({role, content}) => ({role, content})),
    { role: 'user', content: message }
  ]
}

async function speech(env, text) {
  if (typeof text !== 'string' || !text.trim() || text.length > 1200) return fail(400)
  if (!env.FISH_API_KEY) return fail(503)
  try {
    if (!await consumeQuota(env.DB)) return fail(429)
  } catch { return fail(503) }
  const abort = new AbortController()
  const timeout = setTimeout(() => abort.abort(), 25000)
  try {
    const audio = await fetch('https://api.fish.audio/v1/tts', {
      method: 'POST', redirect: 'manual', signal: abort.signal,
      headers: {
        Authorization: 'Bearer ' + env.FISH_API_KEY,
        'Content-Type': 'application/json', model: 's3-pro-free'
      },
      body: JSON.stringify({
        text: text.trim(), reference_id: '63e836cad21d4731967702e410769c6b', format: 'mp3'
      })
    })
    if (audio.status === 429) return fail(429)
    if ([401, 403].includes(audio.status)) return fail(424)
    if (!audio.ok || !audio.body ||
        !/^(audio\/(mpeg|mp3)|application\/octet-stream)(;|$)/i.test(audio.headers.get('Content-Type'))) return fail(502)
    return new Response(audio.body, { headers: { ...headers, 'Content-Type': 'audio/mpeg' } })
  } catch { return fail(502) }
  finally { clearTimeout(timeout) }
}

export default {
  async fetch(request, env) {
    const route = new URL(request.url).pathname
    if (!['/v1/chat', '/v1/speech'].includes(route)) return fail(404)
    if (request.method !== 'POST') return fail(405)
    if (!await authorized(request, env.APP_TOKEN)) return fail(401)
    if (request.headers.get('Content-Type')?.split(';')[0] !== 'application/json') return fail(415)
    const length = Number(request.headers.get('Content-Length'))
    if (length > 65536) return fail(413)
    if (!request.body) return fail(400)
    let data
    try {
      const reader = request.body.getReader()
      const decoder = new TextDecoder('utf-8', { fatal: true })
      let size = 0, json = ''
      while (true) {
        const { done, value } = await reader.read()
        if (done) break
        size += value.byteLength
        if (size > 65536) {
          await reader.cancel()
          return fail(413)
        }
        json += decoder.decode(value, { stream: true })
      }
      data = JSON.parse(json + decoder.decode())
    } catch { return fail(400) }
    if (route === '/v1/speech') return speech(env, data?.text)
    const provider = providers.get(data?.provider)
    const messages = provider && messagesFor(data)
    if (!messages) return fail(400)
    if (!env[provider.key]) return fail(503)
    try {
      if (!await consumeQuota(env.DB)) return fail(429)
    } catch { return fail(503) }
    const abort = new AbortController()
    const timeout = setTimeout(() => abort.abort(), 50000)
    try {
      const response = await fetch(provider.url, {
        method: 'POST', redirect: 'manual', signal: abort.signal,
        headers: { Authorization: 'Bearer ' + env[provider.key], 'Content-Type': 'application/json' },
        body: JSON.stringify({ model: env[provider.model] || provider.fallback, messages, max_tokens: 1536 })
      })
      if (!response.ok) return fail(502)
      const reply = (await response.json()).choices?.[0]?.message?.content
      if (typeof reply !== 'string' || !reply.trim()) return fail(502)
      return Response.json({ reply: reply.trim() }, { headers })
    } catch { return fail(502) }
    finally { clearTimeout(timeout) }
  }
}
