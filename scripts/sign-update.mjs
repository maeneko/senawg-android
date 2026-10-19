#!/usr/bin/env node
// Signs the APK a release uploads, so the application installs only what we built (core/update/UpdateSource.kt). Next to
// SenAWG-<v>-android.apk it writes <file>.sig: base64 of the Ed25519 signature over the lines updateMessage() builds — the
// same lines as the desktop's scripts/sign-update.mjs and src/main/update/signature.ts, with `android` as the system.
//
//   UPDATE_SIGNING_KEY=<base64 PKCS#8 DER> node scripts/sign-update.mjs <dir>
//   node scripts/sign-update.mjs keygen <file>      a new key: the private half into <file> (0600), the public one printed
//
// It refuses a key whose public half is not in UPDATE_KEYS (UpdateSource.kt): an update signed with it would be thrown away by every
// copy of the application. --skip-app-check is for tests.
import crypto from 'node:crypto'
import { createReadStream, existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const KEYS_FILE = join(ROOT, 'app/src/main/kotlin/org/maeneko/senawg/core/update/UpdateSource.kt')
const NAME = /^SenAWG-[\w.-]+-android\.apk$/i

const fail = (message) => {
  console.error(`sign-update: ${message}`)
  process.exit(1)
}

const message = (name, size, sha256) => ['senawg-update-v1', 'android', name, String(size), sha256].join('\n')
const rawPublic = (key) => crypto.createPublicKey(key).export({ type: 'spki', format: 'der' }).subarray(-32).toString('base64')

const sha256 = (file) =>
  new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256')
    createReadStream(file).on('error', reject).on('data', (c) => hash.update(c)).on('end', () => resolve(hash.digest('hex')))
  })

const args = process.argv.slice(2)

if (args[0] === 'keygen') {
  const out = args[1] ?? fail('usage: sign-update.mjs keygen <file>')
  if (existsSync(out)) fail(`${out} уже есть — ключ не перезаписывается`)
  const { privateKey } = crypto.generateKeyPairSync('ed25519')
  writeFileSync(out, privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64') + '\n', { mode: 0o600, flag: 'wx' })
  console.log(`Закрытый ключ: ${out}`)
  console.log(`Открытый (в UPDATE_KEYS): ${rawPublic(privateKey)}`)
  process.exit(0)
}

const skipAppCheck = args.includes('--skip-app-check')
const dir = args.find((a) => !a.startsWith('--')) ?? fail('usage: sign-update.mjs <dir> [--skip-app-check]')
const secret = process.env.UPDATE_SIGNING_KEY?.trim() || fail('нет UPDATE_SIGNING_KEY')
let key
try {
  key = crypto.createPrivateKey({ key: Buffer.from(secret, 'base64'), format: 'der', type: 'pkcs8' })
} catch {
  fail('UPDATE_SIGNING_KEY — не ключ Ed25519 в base64 (PKCS#8 DER)')
}
if (key.asymmetricKeyType !== 'ed25519') fail('UPDATE_SIGNING_KEY — не ключ Ed25519')
const pub = rawPublic(key)
if (!skipAppCheck && !readFileSync(KEYS_FILE, 'utf8').includes(`"${pub}"`)) {
  fail(`открытого ключа ${pub} нет в UPDATE_KEYS (${KEYS_FILE}) — приложение не примет такую подпись`)
}

let signed = 0
for (const name of readdirSync(dir).sort()) {
  if (!NAME.test(name)) continue
  const file = join(dir, name)
  const { size } = statSync(file)
  const sig = crypto.sign(null, Buffer.from(message(name, size, await sha256(file)), 'utf8'), key)
  writeFileSync(`${file}.sig`, sig.toString('base64') + '\n')
  console.log(`${name}: подписан`)
  signed++
}
if (!signed) fail(`в ${dir} нет SenAWG-<версия>-android.apk`)
