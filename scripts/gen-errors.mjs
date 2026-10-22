// Writes the error catalog (core/errors/ErrorCatalog.kt) from the desktop's src/shared/errorCatalog.ts: the codes and texts are
// the desktop's, word for word, and are changed only there. Node runs the TypeScript file as it is (type stripping).
//   node scripts/gen-errors.mjs            write
//   node scripts/gen-errors.mjs --check    exit 1 if the Kotlin file differs from what the desktop's catalog gives
import { readFileSync, writeFileSync } from 'node:fs'
import { homedir } from 'node:os'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const desktop = process.env.AWG_TEST ?? join(homedir(), 'Projects/awg-test')
const source = join(desktop, 'src/shared/errorCatalog.ts')
const out = resolve(import.meta.dirname, '../app/src/main/kotlin/org/maeneko/senawg/core/errors/ErrorCatalog.kt')

// The desktop's package.json does not say «module»; Node guesses it right and says so on every run.
process.removeAllListeners('warning')
const { ERRORS, ERROR_AREAS } = await import(pathToFileURL(source).href)

const str = (s) => '"' + s.replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\$/g, '\\$') + '"'
const kinds = { undefined: 'SHOWN', log: 'LOG', hint: 'HINT', internal: 'INTERNAL' }

const lines = [
  '// Written by scripts/gen-errors.mjs from the desktop\'s src/shared/errorCatalog.ts: change the catalog there, then run the script.',
  'package org.maeneko.senawg.core.errors',
  '',
  '/** Where an error goes: shown with its code, only to the journal, under an input field without the code, or a bug of SenAWG\'s own. */',
  'enum class ErrorKind { SHOWN, LOG, HINT, INTERNAL }',
  '',
  '/** Every error a person can see, under a code that stays the same on the desktop and on Android (docs/errors.md there). */',
  'enum class ErrorCode(val id: String, val text: String, val kind: ErrorKind = ErrorKind.SHOWN) {',
]
let area = null
for (const [code, e] of Object.entries(ERRORS)) {
  const a = code.slice(0, 3)
  if (a !== area) {
    if (area !== null) lines.push('')
    lines.push(`    // ${a} — ${ERROR_AREAS[a]}`)
    area = a
  }
  const kind = e.kind ? `, ErrorKind.${kinds[e.kind]}` : ''
  lines.push(`    ${code.replace('-', '_')}(${str(code)}, ${str(e.text)}${kind}),`)
}
lines.push('    ;', '', '    companion object {', '        private val byId = entries.associateBy { it.id }', '', '        fun of(id: String): ErrorCode? = byId[id]', '    }', '}', '')
const text = lines.join('\n')

if (process.argv[2] === '--check') {
  let current = ''
  try { current = readFileSync(out, 'utf8') } catch {}
  if (current !== text) {
    console.error('core/errors/ErrorCatalog.kt расходится с каталогом десктопа: node scripts/gen-errors.mjs')
    process.exit(1)
  }
  console.log(`ErrorCatalog.kt совпадает с каталогом десктопа (${Object.keys(ERRORS).length} кодов)`)
} else {
  writeFileSync(out, text)
  console.log(`ErrorCatalog.kt ← ${source} (${Object.keys(ERRORS).length} кодов)`)
}
