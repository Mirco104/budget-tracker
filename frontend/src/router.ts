import { useSyncExternalStore } from 'react'

/** Pages with their address (US29); the hash keeps the app a single static page. */
export const ROUTES = {
  overview: '#/uebersicht',
  transactions: '#/transaktionen',
  planning: '#/planung',
  evaluation: '#/auswertung',
  accounts: '#/konten',
  settings: '#/einstellungen',
  setup: '#/einrichtung',
} as const

export type Page = keyof typeof ROUTES

/** R41: sub pages of the Auswertung in their order; each stage unlocks one more. */
export const EVALUATION_ROUTES = {
  plan: '#/auswertung/plan',
  history: '#/auswertung/rueckblick',
  spending: '#/auswertung/ausgaben',
  categories: '#/auswertung/kategorien',
} as const

/** R41: the former Vorausschau is part of the Plan now. */
const FORMER_OUTLOOK_ROUTE = '#/auswertung/vorausschau'

export type EvaluationPage = keyof typeof EVALUATION_ROUTES

// A page also owns the addresses below it, e.g. "#/auswertung/rueckblick"
function pageOf(hash: string): Page {
  const match = (Object.keys(ROUTES) as Page[]).find(
    (page) => ROUTES[page] === hash || hash.startsWith(`${ROUTES[page]}/`) || hash.startsWith(`${ROUTES[page]}?`),
  )
  return match ?? 'overview'
}

function subscribe(onChange: () => void) {
  window.addEventListener('hashchange', onChange)
  return () => window.removeEventListener('hashchange', onChange)
}

export function useHash(): string {
  return useSyncExternalStore(subscribe, () => window.location.hash)
}

/** The page in the address bar; an empty or unknown address shows the overview. */
export function usePage(): Page {
  return pageOf(useHash())
}

/** Sub pages of the settings (US10); "#/einstellungen" alone shows the categories. */
export const SETTINGS_ROUTES = {
  categories: '#/einstellungen/kategorien',
  bankAccounts: '#/einstellungen/bankkonten',
  account: '#/einstellungen/konto',
  invitations: '#/einstellungen/einladungen',
  users: '#/einstellungen/nutzer',
  stage: '#/einstellungen/einrichtung',
} as const

export type SettingsPage = keyof typeof SETTINGS_ROUTES

/** The sub page of the settings in the address bar; the categories when none is chosen. */
export function useSettingsPage(): SettingsPage {
  const hash = useHash()
  const match = (Object.keys(SETTINGS_ROUTES) as SettingsPage[]).find((page) => SETTINGS_ROUTES[page] === hash)
  return match ?? 'categories'
}

/** The import of bank files below Transaktionen (US33). */
export const IMPORT_ROUTE = '#/transaktionen/import'

/** The section "Erwartet" of the transaction list (concept 4.2). */
export const EXPECTED_ROUTE = '#/transaktionen/erwartet'

/** "#/transaktionen?von=2026-11-01&bis=2026-11-30": the transaction list with a period, e.g. after an import. */
export function transactionsPeriodHref(from: string, to: string): string {
  return `${ROUTES.transactions}?von=${from}&bis=${to}`
}

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/

/** The import page or the transaction list, with the period from the address bar when it has a valid one. */
export function useTransactionsRoute(): {
  hash: string
  importPage: boolean
  expected: boolean
  period: { from: string; to: string } | null
} {
  const hash = useHash()
  if (hash === IMPORT_ROUTE) {
    return { hash, importPage: true, expected: false, period: null }
  }
  if (hash === EXPECTED_ROUTE) {
    return { hash, importPage: false, expected: true, period: null }
  }
  const query = hash.split('?')[1]
  if (!query) {
    return { hash, importPage: false, expected: false, period: null }
  }
  const params = new URLSearchParams(query)
  const from = params.get('von') ?? ''
  const to = params.get('bis') ?? ''
  const period = ISO_DATE.test(from) && ISO_DATE.test(to) && from <= to ? { from, to } : null
  return { hash, importPage: false, expected: false, period }
}

/** The sub page of the Auswertung in the address bar; null when none is chosen (the stage picks one, R41). */
export function useEvaluationPage(): EvaluationPage | null {
  const hash = useHash()
  if (hash === FORMER_OUTLOOK_ROUTE) {
    return 'plan'
  }
  const match = (Object.keys(EVALUATION_ROUTES) as EvaluationPage[]).find((page) => EVALUATION_ROUTES[page] === hash)
  return match ?? null
}
