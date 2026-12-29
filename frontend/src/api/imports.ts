import type { BudgetSuggestion } from './types'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'

export type ImportProfile = 'C24' | 'TRADE_REPUBLIC' | 'N26' | 'SPARKASSE' | 'VR_BANK' | 'DEUTSCHE_BANK' | 'PAYPAL'

/** NEW and POSSIBLE_DUPLICATE can be imported; DUPLICATE was imported before; SKIPPED cannot be imported (R30). */
export type ImportStatus = 'NEW' | 'POSSIBLE_DUPLICATE' | 'DUPLICATE' | 'SKIPPED'

/** A source account of the bank file; accountId is the own account it went to last time, else null. */
export interface ImportSource {
  key: string
  name: string
  accountId: number | null
  suggestedName: string
  /** Decision 92: the balance the file delivers for the source, null without one */
  balanceDate: string | null
  balanceAmount: number | null
}

/**
 * One line of the file. categoryId is the suggestion (R29) with its certainty; transfer the suggestion of R27,
 * transferPeerId a stored counterpart that becomes a transfer as well.
 */
export interface ImportEntry {
  line: number
  status: ImportStatus
  reason: string | null
  fingerprint: string | null
  source: string | null
  date: string | null
  amount: number | null
  description: string | null
  counterparty: string | null
  bankCategory: string | null
  suggestionKey: string | null
  categoryId: number | null
  certain: boolean
  transfer: boolean
  transferCertain: boolean
  transferPeerId: number | null
  /** R27: the counterpart for the hint; line is set for a row of the same file (to jump to it), accountName is then its source. */
  transferPeer: {
    line: number | null
    date: string | null
    description: string | null
    amount: number | null
    accountName: string | null
  } | null
  /**
   * P5: the term of a planned item the row fulfils (recurringId is the id of the item version); categoryId is then the
   * category of the item, null for a saving item (decision 67). autoEntryId: the automatic entry of the term the row
   * replaces (P6).
   */
  replaces: {
    recurringId: number
    date: string
    description: string
    amount: number
    categoryId: number | null
    autoEntryId?: number | null
  } | null
  duplicateOf: { id: number; date: string; description: string } | null
  /** Issue #119: what else the bank says about the row; a field the bank does not deliver is null. */
  details: ImportDetails | null
  /** R33: the category the stored mapping of its bank category sets; null without one (decision 62). */
  /**
   * Decision 67: suggested as the kind Sparen, a transfer to a savings or depot account or a row that fulfils a saving
   * item.
   */
  saving?: boolean
  /** E40: the preselected direction when the row counts as Sparen; true is Entsparen (R49). */
  withdrawal?: boolean
}

export type BankCategoryStatus = 'EXISTING' | 'GUESSED' | 'NEW'



/** Issue #119: the details of a row; purpose as the bank sends it, kind the kind of booking. */
export interface ImportDetails {
  counterpartyIban: string | null
  purpose: string | null
  kind: string | null
  valueDate: string | null
  mandateId: string | null
  creditorId: string | null
  /** Decision 95: the fee of the booking, signed and already in the amount; only PayPal delivers one. */
  charges?: number | null
}

/**
 * R31: rows that look like a monthly series that does not exist yet; categoryId is only a suggestion. amount is the
 * median of the rows, lowest and highest the smallest and the largest amount by size (issue #119).
 */
export interface ImportSeries {
  lines: number[]
  startDate: string
  amount: number
  lowest: number
  highest: number
  description: string
  source: string
  categoryId: number | null
  /** Decision 67: all its rows are suggested as the kind Sparen; then there is no category. */
  saving?: boolean
  /** R69: the own account the rows of a saving series go to; null when unknown. */
  targetAccountId?: number | null
}

export interface ImportPreview {
  profile: ImportProfile
  profileLabel: string
  rows: number
  newRows: number
  duplicates: number
  skipped: number
  sources: ImportSource[]
  entries: ImportEntry[]
  series: ImportSeries[]
  /** Decision 91: budget suggestions (R38) from the expenses of the file that are no series, for the setup wizard */
  budgetSuggestions: BudgetSuggestion[]
  /** Decision 91: average and minimum income per month of the file (R23), null without income */
  income: { average: number | null; minimum: number | null; months: number }
}

export interface ImportRequest {
  profile: ImportProfile
  /** Decision 92: balanceDate and balanceAmount take the balance of the file over for the account */
  sources: { key: string; accountId?: number; newAccountName?: string; balanceDate?: string; balanceAmount?: number }[]
  rows: {
    fingerprint: string
    source: string
    date: string
    amount: number
    description: string
    counterparty: string | null
    bankCategory: string | null
    categoryId: number | null
    transfer: boolean
    transferPeerId?: number
    /** Ticket #238: the IBAN of the other side and the fingerprint of the counterpart in the same file. */
    counterpartyIban?: string
    transferPeerFingerprint?: string
    replaces?: { recurringId: number; date: string }
    /** R31: the index of the new series in series whose occurrence the row replaces. */
    series?: number
    /** Decision 67: the kind Sparen, without category. */
    saving?: boolean
    /** E40: Entsparen (true) or Sparen (false) of a saving row. */
    withdrawal?: boolean
  }[]
  /** R31: monthly series the import creates (code review, 08.11.2026); a saving series has no category (decision 67). */
  series?: {
    startDate: string
    amount: number
    description: string
    categoryId?: number
    source: string
    saving?: boolean
  }[]
}

export interface ImportBatch {
  id: number
  profile: ImportProfile
  profileLabel: string
  createdAt: string
  firstDate: string
  lastDate: string
  count: number
}

export interface ImportResult {
  batch: ImportBatch | null
  created: number
  skippedDuplicates: number
  /** P6: automatic entries the rows replaced. */
  replacedAuto?: number
  /** P6: automatic entries of the accounts of the file within its dates that the file does not contain. */
  missingAuto?: MissingAuto[]
}

/** Reads the file in the backend; nothing is stored (decision 44). */
/** accounts: the account chosen per source, null for a new one; without it the accounts the app knows. */
export function previewImport({ file, accounts }: { file: File; accounts?: Record<string, number | null> }): Promise<ImportPreview> {
  const body = new FormData()
  body.append('file', file)
  if (accounts) {
    body.append('accounts', new Blob([JSON.stringify(accounts)], { type: 'application/json' }))
  }
  return request<ImportPreview>('/imports/preview', { method: 'POST', body })
}

export function commitImport(input: ImportRequest): Promise<ImportResult> {
  return request<ImportResult>('/imports', { method: 'POST', body: JSON.stringify(input) })
}



export function fetchImports(): Promise<ImportBatch[]> {
  return request<ImportBatch[]>('/imports')
}

export function deleteImport(id: number): Promise<void> {
  return request<void>(`/imports/${id}`, { method: 'DELETE' })
}

export function useImports() {
  return useQuery({ queryKey: ['imports'], queryFn: fetchImports })
}

export function usePreviewImport() {
  return useMutation({ mutationFn: previewImport })
}

// An import changes bookings, accounts and everything calculated from them
function useInvalidateAfterImport() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all(
      ['imports', 'transactions', 'dashboard', 'reserves', 'history', 'evaluation', 'categories', 'bank-accounts', 'booking-suggestion', 'terms', 'savings-plans', 'wealth', 'saving-goals', 'pots'].map(
        (key) => queryClient.invalidateQueries({ queryKey: [key] }),
      ),
    )
}

export function useCommitImport() {
  const onSuccess = useInvalidateAfterImport()
  return useMutation({ mutationFn: commitImport, onSuccess })
}

export function useDeleteImport() {
  const onSuccess = useInvalidateAfterImport()
  return useMutation({ mutationFn: deleteImport, onSuccess })
}

/** P6: an automatic entry the import did not find in the file. */
export interface MissingAuto {
  id: number
  date: string
  description: string
  amount: number
  accountName: string
}
