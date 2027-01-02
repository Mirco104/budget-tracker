// Ticket #129: the app has one version; frontend/package.json and backend/pom.xml must name the same.
// Usage: node scripts/check-version.mjs [--released] (from any directory)
import { readFileSync } from 'node:fs'

const root = new URL('../', import.meta.url)
const frontend = JSON.parse(readFileSync(new URL('frontend/package.json', root), 'utf-8')).version
const pom = readFileSync(new URL('backend/pom.xml', root), 'utf-8')
// The first <version> after </parent> is the version of the project
const backend = pom.split('</parent>')[1]?.match(/<version>([^<]+)<\/version>/)?.[1]

if (frontend !== backend) {
  console.error(`Version mismatch: frontend/package.json ${frontend}, backend/pom.xml ${backend}`)
  process.exit(1)
}
// Ticket #159: every version has its section in CHANGELOG.md, which the app shows
const changelog = readFileSync(new URL('CHANGELOG.md', root), 'utf-8')
const section = changelog
  .split(/\r?\n/)
  .find((line) => line === `## ${frontend}` || line.startsWith(`## ${frontend} `))
if (!section) {
  console.error(`CHANGELOG.md has no section "## ${frontend}"`)
  process.exit(1)
}
// Merging into main releases the version (the action Release tag tags it), so its section needs the date by then.
// --released (CI on a pull request into main, Release tag on main): fail while the section still says
// "(unveröffentlicht)", so it is not merged and no tag is set.
// Otherwise (first CI step, pull requests into other branches): only a warning as a reminder.
if (section.includes('(unveröffentlicht)')) {
  const text =
    `CHANGELOG.md: "${section}" – vor dem Merge "(unveröffentlicht)" durch das Datum ersetzen, ` +
    `z. B. "## ${frontend} (TT.MM.JJJJ)"; erst dann setzt die Action Release tag das Tag v${frontend}.`
  if (process.argv.includes('--released')) {
    console.error(process.env.GITHUB_ACTIONS ? `::error title=Version noch unveröffentlicht::${text}` : text)
    process.exit(1)
  }
  console.log(process.env.GITHUB_ACTIONS ? `::warning title=Version noch unveröffentlicht::${text}` : `Warnung: ${text}`)
}
console.log(`Version ${frontend}`)
