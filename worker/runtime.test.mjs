import { test } from "node:test"
import { readFileSync } from "node:fs"
import assert from "node:assert/strict"
import { Miniflare, Response } from "miniflare"

test("Worker local e D1 com requisições concorrentes", async t => {
  const token = crypto.randomUUID()
  let hits = 0
  const mf = new Miniflare({
    modules: true,
    script: readFileSync(new URL("index.mjs", import.meta.url), "utf8"),
    compatibilityDate: "2025-06-01",
    d1Databases: ["DB"],
    bindings: { APP_TOKEN: token, NVIDIA_API_KEY: "test" },
    outboundService(request) {
      assert.equal(new URL(request.url).host, "integrate.api.nvidia.com")
      hits++
      return new Response(JSON.stringify({choices:[{message:{content:"ok"}}]}), {
        headers: {"Content-Type":"application/json"}
      })
    }
  })
  t.after(() => mf.dispose())
  const db = await mf.getD1Database("DB")
  await db.prepare(readFileSync(new URL("schema.sql", import.meta.url), "utf8")).run()
  const send = async key => (await mf.dispatchFetch("https://local.test/v1/chat", {
    method: "POST", headers: {Authorization: "Bearer " + key, "Content-Type": "application/json"},
    body: JSON.stringify({provider:"nvidia", message:"Olá"})
  })).status
  assert.equal(await send("invalid"), 401)
  assert.equal(hits, 0)
  // Start away from a fixed-window boundary.
  if (Date.now() % 60000 > 55000) await new Promise(resolve => setTimeout(resolve, 5100))
  const replies = await Promise.all(Array.from({length: 14}, () => send(token)))
  assert.equal(replies.filter(status => status === 200).length, 12, replies.join(","))
  assert.equal(replies.filter(status => status === 429).length, 2)
  assert.equal(hits, 12)
  assert.equal((await db.prepare("SELECT requests FROM quota").first()).requests, 12)
})
