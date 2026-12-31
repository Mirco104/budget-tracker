import { useLayoutEffect, useRef, useSyncExternalStore } from 'react'

/** Pages with their address (US29); the hash keeps the app a single static page. */
export const ROUTES = {
  // Section 28: the start page "Meine Finanzen" with the two areas Budget and Vermögen
  home: '#/start',
  overview: '#/uebersicht',
  transactions: '#/transaktionen',
  planning: '#/planung',
  evaluation: '#/auswertung',
  accounts: '#/konten',
  settings: '#/einstellungen',
  setup: '#/einrichtung',
  // Section 28: the pages of the area Vermögen
  wealth: '#/vermoegen',
  wealthSetup: '#/vermoegen/einrichtung',
  depots: '#/vermoegen/depots',
  saving: '#/vermoegen/sparen',
  forecast: '#/vermoegen/prognose',
  tax: '#/vermoegen/steuern',
} as const

export type Page = keyof typeof ROUTES

/** Section 29: the page Sparen was called Sparpläne before; its old address leads to it. */
export const FORMER_SAVING_ROUTE = '#/vermoegen/sparplaene'

/** Section 28: the pages of the area Vermögen; all others belong to the area Budget. */
export const WEALTH_PAGES: Page[] = ['wealth', 'wealthSetup', 'depots', 'saving', 'forecast', 'tax']

export type Area = 'budget' | 'wealth'

/** The area a page belongs to; the start page belongs to none. */
export function areaOf(page: Page): Area | null {
  if (page === 'home') {
    return null
  }
  return WEALTH_PAGES.includes(page) ? 'wealth' : 'budget'
}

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

// A page also owns the addresses below it, e.g. "#/auswertung/rueckblick"; the longest address wins, so
// "#/vermoegen/depots" is the page Depots and not the page Vermögen. An empty address is the start page.
export function pageOf(hash: string): Page {
  if (hash === '' || hash === '#' || hash === '#/') {
    return 'home'
  }
  if (hash === FORMER_SAVING_ROUTE) {
    return 'saving'
  }
  const matches = (Object.keys(ROUTES) as Page[]).filter(
    (page) => ROUTES[page] === hash || hash.startsWith(`${ROUTES[page]}/`) || hash.startsWith(`${ROUTES[page]}?`),
  )
  matches.sort((a, b) => ROUTES[b].length - ROUTES[a].length)
  return matches[0] ?? 'overview'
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

/**
 * A page opened by a link or a tab starts at the top. Back and forward lead to an entry of the browser history that was
 * shown before; there the browser restores the position itself. "Erwartet" is a section and scrolls to itself while the
 * list above it still loads; a jump to the top in between would leave it out of sight.
 */
export function useStartAtTop() {
  const hash = useHash()
  const shown = useRef(pathOf(hash))
  useLayoutEffect(() => {
    const state = window.history.state as { shown?: boolean } | null
    if (!state?.shown) {
      window.history.replaceState({ ...state, shown: true }, '')
      // Another filter in the address of the same page moves nothing
      if (pathOf(hash) !== shown.current && hash !== EXPECTED_ROUTE) {
        window.scrollTo(0, 0)
      }
    }
    shown.current = pathOf(hash)
  }, [hash])
}

function pathOf(hash: string): string {
  return hash.split('?')[0]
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

/**
 * A filter of the transaction list in the address bar (R46): a category id or "ohne" (R37), and the direction
 * Einnahmen or Ausgaben.
 */
export interface TransactionsLinkFilter {
  category?: number | null
  direction?: 'income' | 'expense'
  account?: number
}

/**
 * "#/transaktionen?von=2026-11-01&bis=2026-11-30": the transaction list with a period, e.g. after an import; with a
 * filter also "&kategorie=12" (or "ohne"), "&art=ausgaben" (or "einnahmen") and "&konto=3".
 */
export function transactionsPeriodHref(from: string, to: string, filter?: TransactionsLinkFilter): string {
  let href = `${ROUTES.transactions}?von=${from}&bis=${to}`
  if (filter && filter.category !== undefined) {
    href += `&kategorie=${filter.category === null ? 'ohne' : filter.category}`
  }
  if (filter?.direction) {
    href += `&art=${filter.direction === 'income' ? 'einnahmen' : 'ausgaben'}`
  }
  if (filter?.account !== undefined) {
    href += `&konto=${filter.account}`
  }
  return href
}

/** "#/transaktionen?konto=3": the transaction list of one account (R115). */
export function transactionsAccountHref(accountId: number): string {
  return `${ROUTES.transactions}?konto=${accountId}`
}

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/

/** The import page or the transaction list, with the period from the address bar when it has a valid one. */
export function useTransactionsRoute(): {
  hash: string
  importPage: boolean
  expected: boolean
  period: { from: string; to: string } | null
  /** The category filter value of the list ("without" for "ohne"), '' without */
  category: string
  /** The direction filter value of the list (INCOME or EXPENSE), '' without */
  direction: string
  /** The account filter value of the list, '' without */
  account: string
} {
  const hash = useHash()
  const none = { period: null, category: '', direction: '', account: '' }
  if (hash === IMPORT_ROUTE) {
    return { hash, importPage: true, expected: false, ...none }
  }
  if (hash === EXPECTED_ROUTE) {
    return { hash, importPage: false, expected: true, ...none }
  }
  const query = hash.split('?')[1]
  if (!query) {
    return { hash, importPage: false, expected: false, ...none }
  }
  const params = new URLSearchParams(query)
  const from = params.get('von') ?? ''
  const to = params.get('bis') ?? ''
  const period = ISO_DATE.test(from) && ISO_DATE.test(to) && from <= to ? { from, to } : null
  const rawCategory = params.get('kategorie') ?? ''
  const category = rawCategory === 'ohne' ? 'without' : /^\d+$/.test(rawCategory) ? rawCategory : ''
  const art = params.get('art')
  const rawAccount = params.get('konto') ?? ''
  const account = /^\d+$/.test(rawAccount) ? rawAccount : ''
  const direction = art === 'einnahmen' ? 'INCOME' : art === 'ausgaben' ? 'EXPENSE' : ''
  return { hash, importPage: false, expected: false, period, category, direction, account }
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
