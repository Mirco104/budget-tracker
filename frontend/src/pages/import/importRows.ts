import type { ImportEntry, ImportPreview } from '../../api/imports'
import type { BankAccount, Category, IstStage } from '../../api/types'
import { formatDate, formatSigned } from '../../format'

/** The value of the category field for a transfer between own accounts (R27). */
export const TRANSFER = 'transfer'
/** The value of the category field for the kind Sparen, a transfer that counts as saving (P1, decision 67). */
export const SAVING = 'saving'
/** The value of the account field for a new account with the suggested name, created when the rows are taken over. */
export const NEW_ACCOUNT = 'new'
/** The value of the account field that opens the field for a new account with an own name (08.11.2026). */
export const NEW_NAMED_ACCOUNT = 'new-named'
/** The value of the category filter for the chosen rows without a category (ticket #84). */
export const WITHOUT_CATEGORY = 'open'

/**
 * What the user chose for one row: import it or not, its category ('' while open, TRANSFER for a transfer) and whether
 * it replaces the planned occurrence the preview found (R28); without an own choice it does.
 */
export interface Choice {
  selected: boolean
  category: string
  replace?: boolean
  /** R30: the user answered the question of a possible duplicate or used the switch. */
  decided?: boolean
  /** E40: the direction the user chose for a saving row; undefined keeps the preselection of the preview. */
  withdrawal?: boolean
}

/** A suggestion for a row as the value of its category field: a transfer (R27) or a category (R28, R29). */
export interface RowSuggestion {
  value: string
  name: string
  icon: string | null
}

/** Ticket #162: after a category was chosen in a row, the offer to give it to the open rows of the same kind. */
export interface SameOffer {
  line: number
  category: string
  fingerprints: string[]
}

/** The value of the category field a row gets from the term it fulfils: Sparen for a saving item (decision 67). */
export function replacesValue(entry: ImportEntry): string {
  return entry.replaces?.categoryId === null ? SAVING : String(entry.replaces?.categoryId)
}

/** P6: the row is taken over next to the automatic entry of the same term, so the money counts twice. */
export function countsTwice(entry: ImportEntry, choice: Choice): boolean {
  return (
    entry.replaces?.autoEntryId != null && choice.selected && (choice.replace === false || choice.category === TRANSFER)
  )
}

/**
 * The suggestion of a row: a recognized transfer (R27); else the category the user chose in this preview for a row with
 * the same key (R29), which only suggests and never sets (after the test, 07.11.2026); else the suggestion of the
 * backend. A transfer the user chose is never passed on, because the same counterparty (e.g. a payment service) can
 * stand for both.
 */
export function suggestionOf(
  entry: ImportEntry,
  categories: Category[],
  chosenByKey: Record<string, string>,
): RowSuggestion | null {
  // Decision 67: a transfer to a savings or depot account, or a row that fulfils a saving item
  if (entry.saving) {
    return { value: SAVING, name: 'Sparen', icon: null }
  }
  if (entry.transfer) {
    return { value: TRANSFER, name: 'Umbuchung', icon: null }
  }
  const chosen = entry.suggestionKey ? chosenByKey[entry.suggestionKey] : undefined
  const id = chosen !== undefined ? Number(chosen) : entry.categoryId
  const category = categories.find((c) => c.id === id)
  return category ? { value: String(category.id), name: category.path, icon: category.icon } : null
}

/**
 * R27: the counterpart of an uncertain transfer like a booking, so the user can judge it without line numbers (code
 * review, 08.11.2026): „Auf Pocket“, +100,00 € vom 04.11.2026 (Pocket Urlaub, in dieser Datei).
 */
export function peerText(peer: NonNullable<ImportEntry['transferPeer']>): string {
  const amount = peer.amount !== null ? `, ${formatSigned(peer.amount)}` : ''
  const date = peer.date ? ` vom ${formatDate(peer.date)}` : ''
  const where = peer.line !== null ? `${peer.accountName ?? ''}, in dieser Datei` : (peer.accountName ?? '')
  return `„${peer.description ?? ''}“${amount}${date} (${where})`
}

/** Decision 74: Einnahmen or Ausgaben, as on Transaktionen. */
export function directionOf(entry: ImportEntry): string {
  return entry.amount !== null && entry.amount > 0 ? 'INCOME' : 'EXPENSE'
}

/**
 * Ticket #162, decision 72: rows with the same description, the same IBAN of the counterparty (two rows without one count
 * as the same) and the same direction belong together.
 */
export function sameRowKey(entry: ImportEntry): string {
  const description = (entry.description ?? '').trim().toLocaleLowerCase('de-DE')
  const iban = (entry.details?.counterpartyIban ?? '').replace(/\s/g, '').toUpperCase()
  return `${directionOf(entry)}|${description}|${iban}`
}

export function importable(entry: ImportEntry): boolean {
  return entry.status === 'NEW' || entry.status === 'POSSIBLE_DUPLICATE'
}

/** Decisions 104 and 108: the rows of the file that are not imported, one group per reason, with a sentence. */
export interface SkippedGroup {
  key: string
  label: string
  sentence: string
  entries: ImportEntry[]
}

export function skippedGroups(entries: ImportEntry[]): SkippedGroup[] {
  const groups = new Map<string, SkippedGroup>()
  for (const entry of entries) {
    if (importable(entry)) {
      continue
    }
    const reason = entry.reason ?? ''
    const group =
      entry.status === 'DUPLICATE'
        ? { key: 'duplicate', label: 'schon importiert', sentence: 'Aus einem früheren Import. Sie werden nicht doppelt angelegt.' }
        : reason.startsWith('vorgemerkt')
          ? { key: 'pending', label: 'vorgemerkt', sentence: 'Bei der Bank noch nicht gebucht. Sie kommen mit dem nächsten Export.' }
          : { key: `other:${reason}`, label: reason || 'nicht lesbar', sentence: 'Diese Buchungen kann die App nicht übernehmen.' }
    const current = groups.get(group.key) ?? { ...group, entries: [] }
    current.entries.push(entry)
    groups.set(group.key, current)
  }
  return [...groups.values()]
}

/** "1 Buchung", "3 Buchungen". */
export function bookings(count: number): string {
  return count === 1 ? '1 Buchung' : `${count} Buchungen`
}

/**
 * Decision 105: the planned items whose terms rows of the file fulfil, each with its rows (also a single one), in the
 * order of the file. recurringId is the id of the item version.
 */
export interface PlannedPost {
  recurringId: number
  description: string
  /** null for a saving item (decision 67). */
  categoryId: number | null
  entries: ImportEntry[]
}

export function plannedPosts(entries: ImportEntry[]): PlannedPost[] {
  const byId = new Map<number, PlannedPost>()
  for (const entry of entries) {
    if (!entry.replaces || !importable(entry) || entry.fingerprint === null) {
      continue
    }
    const { recurringId, description, categoryId } = entry.replaces
    const post = byId.get(recurringId) ?? { recurringId, description, categoryId, entries: [] }
    post.entries.push(entry)
    byId.set(recurringId, post)
  }
  return [...byId.values()]
}

/**
 * R30, US33: what each row starts with. Decision 105 (changes decision 46 for these rows): a row that fulfils a term
 * starts with the category of its item (Sparen for a saving item) and ticks the term off or replaces its automatic entry;
 * a transfer does so for a saving item only; every other row starts without a
 * category, its suggestion is offered next to the field. A possible duplicate is not imported unless the user says so.
 * A row of an archived category starts open.
 */
export function initialChoices(
  preview: ImportPreview,
  stage: IstStage,
  categories: Category[],
): Record<string, Choice> {
  const choices: Record<string, Choice> = {}
  // Decision 91: stage 2 takes only rows of a recurring series (R31) or rows that fulfil a term (P5)
  const recurring = new Set(preview.series.flatMap((s) => s.lines))
  for (const entry of preview.entries) {
    if (!importable(entry) || entry.fingerprint === null) {
      continue
    }
    const wanted = stage !== 2 || recurring.has(entry.line) || entry.replaces !== null
    const value = entry.replaces && (!entry.transfer || replacesValue(entry) === SAVING) ? replacesValue(entry) : ''
    const known = value === SAVING || categories.some((c) => String(c.id) === value)
    choices[entry.fingerprint] = {
      selected: entry.status === 'NEW' && wanted,
      // R35: below stage 4 a row has no category, a saving row keeps its kind
      category: known && (stage === 4 || value === SAVING) ? value : '',
      replace: known,
    }
  }
  return choices
}

/**
 * The choices after the preview was calculated again for other accounts: a row the preview sees as before keeps what the
 * user chose, every other row starts again.
 */
export function carriedChoices(
  before: Record<string, Choice>,
  current: Record<string, Choice>,
  after: Record<string, Choice>,
): Record<string, Choice> {
  return Object.fromEntries(
    Object.entries(after).map(([key, choice]) => [
      key,
      current[key] && JSON.stringify(before[key]) === JSON.stringify(choice) ? current[key] : choice,
    ]),
  )
}

/** The account of each source as the preview was calculated: null for a new one. */
export function accountIds(sourceAccounts: Record<string, string>): Record<string, number | null> {
  return Object.fromEntries(
    Object.entries(sourceAccounts).map(([key, value]) => [key, value === NEW_ACCOUNT ? null : Number(value)]),
  )
}

/** Decision 92: per source with a balance in the file whether it is taken over (ticked at the start). */
export function initialBalances(preview: ImportPreview): Record<string, boolean> {
  return Object.fromEntries(preview.sources.filter((s) => s.balanceAmount !== null).map((s) => [s.key, true]))
}

/** The account of each source: the one it went to last time, else a new one with the suggested name. */
export function initialAccounts(preview: ImportPreview, accounts: BankAccount[]): Record<string, string> {
  const result: Record<string, string> = {}
  for (const source of preview.sources) {
    const known = accounts.some((account) => account.id === source.accountId)
    result[source.key] = known ? String(source.accountId) : NEW_ACCOUNT
  }
  return result
}
