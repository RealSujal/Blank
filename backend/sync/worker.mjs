export default {
  async fetch(request, env) {
    const reply = (status, text = '') => new Response(text, { status, headers: { 'Cache-Control': 'no-store' } })
    if (new URL(request.url).pathname !== '/v1/addons') return reply(404)
    const auth = request.headers.get('Authorization') || ''
    if (!/^Bearer [a-f0-9]{64}$/.test(auth)) return reply(401)
    const ip = request.headers.get('CF-Connecting-IP')
    if (!(await env.LIMIT.limit({ key: ip || 'unknown' })).success) return reply(429)
    const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(auth))
    const id = Array.from(new Uint8Array(hash), b => b.toString(16).padStart(2, '0')).join('')
    const db = env.DB
    if (request.method === 'GET') {
      const row = await db.prepare('SELECT revision,payload FROM vaults WHERE id=?').bind(id).first()
      return row ? reply(200, JSON.stringify(row)) : reply(404)
    }
    if (request.method === 'DELETE') {
      await db.prepare('DELETE FROM vaults WHERE id=?').bind(id).run()
      return reply(200)
    }
    if (request.method !== 'PUT') return reply(405)
    const size = Number(request.headers.get('Content-Length'))
    if (!size || size > 32768) return reply(413)
    const rev = Number(request.headers.get('If-Match') ?? -1)
    if (!Number.isSafeInteger(rev) || rev < 0) return reply(400)
    const data = await request.text()
    if (!/^[A-Za-z0-9_=-]{40,32768}$/.test(data)) return reply(400)
    const result = rev === 0
      ? await db.prepare('INSERT OR IGNORE INTO vaults VALUES (?,1,?)').bind(id,data).run()
      : await db.prepare('UPDATE vaults SET revision=revision+1,payload=? WHERE id=? AND revision=?').bind(data,id,rev).run()
    return result.meta.changes ? reply(200, String(rev+1)) : reply(409)
  }
}
