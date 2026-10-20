#!/usr/bin/env node
// A stand-in for the site's downloads, for scripts/update-demo.sh: GET /api/page/downloads/android offers one version, and the APK
// beside it (with its .sig) is sent at [bytes/s], so the download's progress can be watched. Ranges are honoured, as the app resumes
// with them. [stall] (0..1) stops the APK at that share for good: past it a byte goes every 10 s, which keeps the app's read from
// timing out, so the bar stays where it is. Not for anything but trying the update card.
//
//   node tools/update-demo/server.mjs <dir with SenAWG-<v>-android.apk and .sig> <version> [port] [bytes/s] [stall]
import { closeSync, createReadStream, existsSync, openSync, readSync, statSync } from 'node:fs'
import http from 'node:http'
import { basename, join } from 'node:path'

const [dir, version, port = '8787', rate = '2000000', stall] = process.argv.slice(2)
if (!dir || !version) {
  console.error('usage: server.mjs <dir> <version> [port] [bytes/s] [stall]')
  process.exit(1)
}
const name = `SenAWG-${version}-android.apk`
const perSecond = Number(rate)

http
  .createServer((req, res) => {
    const url = new URL(req.url, 'http://demo')
    console.log(`${req.method} ${url.pathname}${req.headers.range ? ` ${req.headers.range}` : ''}`)
    if (url.pathname === '/api/page/downloads/android') {
      res.writeHead(200, { 'Content-Type': 'application/json' })
      res.end(JSON.stringify({ success: true, os: 'android', version, url: `/r/${name}`, os_version: '8.0' }))
      return
    }
    const file = join(dir, basename(url.pathname))
    if (!url.pathname.startsWith('/r/') || !existsSync(file)) {
      res.writeHead(404).end()
      return
    }
    const size = statSync(file).size
    const from = Number(/^bytes=(\d+)-$/.exec(req.headers.range ?? '')?.[1] ?? 0)
    const headers = { 'Content-Type': 'application/octet-stream', 'Content-Length': size - from, 'Accept-Ranges': 'bytes' }
    if (from > 0) headers['Content-Range'] = `bytes ${from}-${size - 1}/${size}`
    res.writeHead(from > 0 ? 206 : 200, headers)
    if (req.method === 'HEAD') {
      res.end()
      return
    }
    // The signature is small: only the APK is slowed down.
    const slow = file.endsWith('.apk')
    const stop = slow && stall ? Math.floor(size * Number(stall)) : size
    let sent = from
    let trickle
    const input = createReadStream(file, { start: from, highWaterMark: 64 * 1024 })
    input.on('data', (chunk) => {
      if (sent + chunk.length > stop) {
        input.destroy()
        res.write(chunk.subarray(0, Math.max(0, stop - sent)))
        sent = Math.max(sent, stop)
        console.log(`update-demo: стоим на ${Math.round((sent / size) * 100)}%`)
        trickle = setInterval(() => {
          if (sent >= size) return res.end()
          const fd = openSync(file, 'r')
          const one = Buffer.alloc(1)
          readSync(fd, one, 0, 1, sent)
          closeSync(fd)
          res.write(one)
          sent++
        }, 10_000)
        return
      }
      res.write(chunk)
      sent += chunk.length
      if (!slow) return
      input.pause()
      setTimeout(() => input.resume(), (chunk.length / perSecond) * 1000)
    })
    input.on('end', () => res.end())
    res.on('close', () => {
      input.destroy()
      clearInterval(trickle)
    })
  })
  .listen(Number(port), () => console.log(`update-demo: ${name} на :${port}, ${perSecond} байт/с`))
