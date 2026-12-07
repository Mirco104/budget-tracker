// The text of the GitHub Release of a version: its section in CHANGELOG.md without the heading, up to the next one.
// Usage: node scripts/changelog-section.mjs <version> [--title] (from any directory)
//   without --title: the section text (Markdown) on stdout
//   with --title: the heading without "## ", e.g. "0.9.0-alpha (08.12.2026)"
import { readFileSync } from 'node:fs'

const version = process.argv[2]
if (!version) {
  console.error('Usage: node scripts/changelog-section.mjs <version> [--title]')
  process.exit(1)
}
const lines = readFileSync(new URL('../CHANGELOG.md', import.meta.url), 'utf-8').split(/\r?\n/)
const start = lines.findIndex((line) => line === `## ${version}` || line.startsWith(`## ${version} `))
if (start < 0) {
  console.error(`CHANGELOG.md has no section "## ${version}"`)
  process.exit(1)
}
if (process.argv.includes('--title')) {
  console.log(lines[start].slice(3))
  process.exit(0)
}
const next = lines.findIndex((line, i) => i > start && line.startsWith('## '))
const body = lines.slice(start + 1, next < 0 ? lines.length : next).join('\n').trim()
console.log(body)
