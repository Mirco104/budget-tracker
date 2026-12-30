import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Category, DashboardData, Transaction } from '../api/types'
import { DashboardPage } from './DashboardPage'

// Fictional values, shaped like the backend response.
const dashboard: DashboardData = {
  month: '2026-10',
  monthState: 'PAST',
  incomeTotal: 2000,
  averageIncome: 2000,
  minimumIncome: 2000,
  averageExpenses: 912.5,
  averageIncomeMonths: 12,
  averageIncomeFrom: '2025-10',
  averageIncomeTo: '2026-09',
  expenses: {
    target: 960,
    actual: 895,
    difference: 65,
    recurring: 840,
    oneOff: 55,
    fromBudget: 895,
    fromSetAside: 0,
    oneOffFromBudget: 55,
  },
  unplanned: 1040,
  unplannedLabel: 'Nicht verplant',
  unplannedMinimum: 1040,
  unplannedMinimumLabel: 'Nicht verplant',
  surplus: 1105,
  surplusLabel: 'Monatlicher Überschuss',
  categories: [
    { id: 1, name: 'Wohnen', target: 800, actual: 780, difference: 20 },
    { id: 3, name: 'Versicherungen', target: 60, actual: 80, difference: -20 },
    { id: 8, name: 'Freizeit', target: 100, actual: 0, difference: 100 },
    { id: 9, name: 'Urlaub', target: null, actual: 35, difference: null },
  ],
  income: [{ id: 20, name: 'Gehalt', actual: 2000 }],
  saving: { planned: 300, rate: 12, actual: 0, lines: [], reserves: 0 },
  expected: { count: 3, total: -170 },
}

// The plan of a category comes with the dashboard (P3); the number stays for the readability of the fixtures
function category(id: number, name: string, icon: string, plan: number | null = null): Category {
  void plan
  return {
    id,
    name,
    icon,
    archived: false,
    incomeOnly: false,
    parentId: null,
    path: name,
  }
}

const categories: Category[] = [
  category(1, 'Wohnen', 'home', 800),
  category(3, 'Versicherungen', 'shield', 60),
  category(8, 'Freizeit', 'music', 100),
  category(9, 'Urlaub', 'suitcase'),
  category(20, 'Gehalt', 'wallet'),
]

const transactions: Transaction[] = [
  {
    id: 4,
    amount: -780,
    description: 'Miete',
    date: '2026-10-01',
    categoryId: 1,
    categoryName: 'Wohnen',
    accountId: 1,
    accountName: 'Girokonto',
    transfer: false,
    counted: true,
    calculationCategoryId: 1,
    auto: true,
    fix: true,
  },
  {
    id: 7,
    amount: -35,
    description: 'Fähre',
    date: '2026-10-12',
    categoryId: 9,
    categoryName: 'Urlaub',
    accountId: 1,
    accountName: 'Girokonto',
    transfer: false,
    counted: true,
    calculationCategoryId: 9,
    auto: false, fix: false,
  },
]

function json(body: unknown) {
  return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
}

/** Another month in the page renderPage has opened. */
let showMonth: (month: string) => void

function renderPage(data: DashboardData = dashboard, categoryList: Category[] = categories) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    if (init?.method) return json({})
    if (url.startsWith('/api/plan')) return json({ items: [], categories: [], budgets: 0 })
    if (url === '/api/saving-goals') return json([{ id: 4, name: 'Urlaub' }])
    if (url.startsWith('/api/pots/choices')) return json({ terms: [], reserves: [], goals: [] })
    if (url.startsWith('/api/dashboard')) return json(data)
    if (url.startsWith('/api/categories')) return json(categoryList)
    if (url.startsWith('/api/transactions')) return json(transactions)
    return new Promise<Response>(() => {})
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const page = (month: string) => (
    <QueryClientProvider client={client}>
      <DashboardPage month={month} />
    </QueryClientProvider>
  )
  const view = render(page(data.month))
  showMonth = (month) => view.rerender(page(month))
  return fetchMock
}

// 27f3: the cards Einnahmen and Ausgaben are rows of their own
function tile(label: string) {
  return screen.getByRole('region', { name: label })
}

function item(name: string) {
  return screen.getByText(name, { selector: '.budget-name' }).closest('li') as HTMLElement
}

describe('DashboardPage', () => {
  it('requests the selected month and shows income, expenses, saving and expected payments', async () => {
    const fetchMock = renderPage()

    expect(await screen.findByRole('region', { name: 'Gespart' })).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith('/api/dashboard?month=2026-10', expect.anything())
    expect(tile('Einnahmen')).toHaveTextContent('2.000,00 €')
    expect(screen.getByText(/^Ø 2\.000,00 €/)).toHaveTextContent('Oktober 2025 – September 2026, 12 Monate')
    expect(tile('Ausgaben')).toHaveTextContent('895,00 €')
    expect(screen.getByText(/^fix /)).toHaveTextContent('fix 840,00 € · variabel 55,00 €')
    expect(within(tile('Ausgaben')).getByRole('link')).toHaveAttribute('href', '#/transaktionen?von=2026-10-01&bis=2026-10-31')
    // R23, decision 34: Ā over the same months as the Ø income
    expect(screen.getByText(/^Ø 912,50 €/)).toHaveTextContent('Oktober 2025 – September 2026, 12 Monate')
    // AP 27d: Sparen and Erwartet instead of the surplus tile
    expect(tile('Gespart')).toHaveTextContent('0,00 €von 300,00 € geplant · geplante Sparquote 12 %')
    expect(screen.getByRole('button', { name: /^Erwartet3 Zahlungen im Oktober/ })).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByText('Monatlicher Überschuss')).not.toBeInTheDocument()
    expect(screen.getByText('Abgeschlossener Monat.')).toBeInTheDocument()
    expect(screen.queryByText(/Nicht verplant/)).not.toBeInTheDocument()
  })

  // R104: ticked off on the Übersicht, the row stays there, struck through, and can be taken back
  it('ticks off an expected payment and keeps its row', async () => {
    const term = {
      itemId: 5, itemKey: 'k5', name: 'Verein', date: '2026-10-20', dueDate: '2026-10-20', amount: -20, categoryId: 8,
      categoryName: 'Freizeit', accountId: 1, entryMode: 'TICK', group: 'FIXED', status: 'EXPECTED', transactionId: null as number | null,
      linked: false, open: true, bookedAmount: null, targetAccountId: null, inDepot: false, run: null,
    }
    // Paid before the page was opened: not on the Übersicht
    const before = { ...term, itemKey: 'k6', name: 'Strom', status: 'FULFILLED', linked: true, open: false, transactionId: 3 }
    const page = renderPage()
    const others = page.getMockImplementation()!
    page.mockImplementation((url: string, init?: RequestInit) => {
      if (url === '/api/terms/paid') Object.assign(term, { status: 'FULFILLED', linked: true, open: false, transactionId: 9 })
      if (url.startsWith('/api/terms/paid?')) Object.assign(term, { status: 'EXPECTED', linked: false, open: true, transactionId: null })
      return url.startsWith('/api/terms?') ? json([term, before]) : others(url, init)
    })
    fireEvent.click(await screen.findByRole('button', { name: /^Erwartet/ }))
    fireEvent.click(await screen.findByRole('button', { name: 'Verein abhaken' }))

    const undo = await screen.findByRole('button', { name: 'Abhaken von Verein rückgängig machen' })
    expect(undo.closest('li')).toHaveClass('handled')
    expect(screen.queryByText('Strom')).not.toBeInTheDocument()
    // Folded and opened again it is still there
    fireEvent.click(screen.getByRole('button', { name: /^Erwartet/ }))
    fireEvent.click(screen.getByRole('button', { name: /^Erwartet/ }))
    expect(await screen.findByRole('button', { name: 'Abhaken von Verein rückgängig machen' })).toBeInTheDocument()
    // The same after a look at another month
    showMonth('2026-11')
    showMonth('2026-10')
    fireEvent.click(await screen.findByRole('button', { name: 'Abhaken von Verein rückgängig machen' }))
    expect(await screen.findByRole('button', { name: 'Verein abhaken' })).toBeInTheDocument()
  })

  // R92: what was saved per goal and savings plan; reserves stand next to it
  it('shows what was saved line by line', async () => {
    const lines = [{ name: 'Urlaub', amount: 150 }, { name: 'Ohne Ziel', amount: 50 }]
    renderPage({ ...dashboard, saving: { ...dashboard.saving!, actual: 200, lines, reserves: 40 } })

    const head = await screen.findByRole('button', { name: /^Gespart/ })
    expect(tile('Gespart')).toHaveTextContent('Urlaub150,00 €Ohne Ziel50,00 €dazu für Rücklagen 40,00 €')
    fireEvent.click(head)
    expect(screen.queryByText('Ohne Ziel')).not.toBeInTheDocument()
  })

  it('closes the previous month without a goal and takes it back', async () => {
    renderPage({ ...dashboard, monthState: 'CURRENT' as const, openLeftover: { month: '2026-09', amount: 90 } })

    fireEvent.click(await screen.findByRole('button', { name: 'Nicht zuordnen' }))
    expect(await screen.findByText('September abgeschlossen')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Rückgängig' }))
    expect(await screen.findByText(/blieben/)).toBeInTheDocument()
  })

  it('folds Gespart only when it has lines', async () => {
    const saving = { planned: 150, rate: 5, actual: 0, lines: [], reserves: 47 }
    renderPage({ ...dashboard, saving })

    expect(await screen.findByRole('region', { name: 'Gespart' })).toHaveTextContent('dazu für Rücklagen')
    expect(screen.queryByRole('button', { name: /^Gespart/ })).not.toBeInTheDocument()
  })

  // R93: the open leftover of the previous month goes to a goal and can be taken back
  it('assigns the leftover of the previous month and takes it back', async () => {
    const data = { ...dashboard, monthState: 'CURRENT' as const, openLeftover: { month: '2026-09', amount: 90 } }
    const fetchMock = renderPage(data)

    const card = await screen.findByRole('region', { name: 'Rest des Vormonats' })
    expect(card).toHaveTextContent('Im September blieben 90,00 € übrig')
    await within(card).findByRole('option', { name: 'Urlaub' })
    fireEvent.click(within(card).getByRole('button', { name: 'Zuordnen' }))
    expect(await screen.findByText(/aus September für Urlaub/)).toHaveTextContent('90,00 € aus September für Urlaub')
    const closing = fetchMock.mock.calls.find(([url, init]) => url === '/api/month-closings/2026-09' && init?.method === 'POST')
    expect(JSON.parse(String(closing?.[1]?.body))).toEqual({ savingGoalId: 4 })

    fireEvent.click(screen.getByRole('button', { name: 'Rückgängig' }))
    expect(await screen.findByText(/blieben/)).toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/month-closings/2026-09' && init?.method === 'DELETE')).toBe(true)
  })

  // US27: booking also starts on the overview, with the last used categories of the month
  it('opens the booking dialog with "+ Buchung" and the round button', async () => {
    renderPage()
    await screen.findByRole('region', { name: 'Gespart' })

    fireEvent.click(screen.getByRole('button', { name: 'Buchung' }))

    const dialog = screen.getByRole('dialog', { name: 'Neue Buchung' })
    // A past month starts at its first day
    expect(within(dialog).getByLabelText('Datum')).toHaveValue('2026-10-01')
    await waitFor(() =>
      expect(within(dialog).getByRole('group', { name: 'Zuletzt genutzt' })).toHaveTextContent('UrlaubWohnen'),
    )
    fireEvent.click(within(dialog).getByRole('button', { name: 'Schließen' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Neue Buchung' }))
    expect(screen.getByRole('dialog', { name: 'Neue Buchung' })).toBeInTheDocument()
  })

  // Decision 34: euros only
  it('has no switch between euros and percent', async () => {
    renderPage()

    expect(await screen.findByRole('region', { name: 'Gespart' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '%' })).not.toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Anzeige' })).not.toBeInTheDocument()
  })

  it('leaves out both averages when no month counts', async () => {
    renderPage({
      ...dashboard,
      averageIncome: null,
      averageExpenses: null,
      averageIncomeMonths: 0,
      averageIncomeFrom: null,
      averageIncomeTo: null,
    })

    expect(await screen.findByRole('region', { name: 'Gespart' })).toBeInTheDocument()
    expect(screen.queryByText(/^Ø /)).not.toBeInTheDocument()
  })

  it('shows a month without income', async () => {
    renderPage({ ...dashboard, incomeTotal: 0, surplus: -895, surplusLabel: 'Monatlicher Verlust', income: [] })

    expect(await screen.findByRole('button', { name: /^Einnahmen/ })).toBeInTheDocument()
    expect(tile('Einnahmen')).toHaveTextContent('0,00 €')
    expect(item('Wohnen')).toHaveTextContent('780,00 € von 800,00 €')
    // 27f2: the income list is in the Einnahmen tile, open on a click
    fireEvent.click(screen.getByRole('button', { name: /^Einnahmen/ }))
    expect(screen.getByText('Keine Einnahmen in diesem Monat.')).toBeInTheDocument()
  })

  // US12
  it('expands a category with its bookings and occurrences in the month', async () => {
    const fetchMock = renderPage()

    const wohnen = await screen.findByRole('button', { name: /Wohnen/ })
    expect(wohnen).toHaveAttribute('aria-expanded', 'false')
    expect(fetchMock).not.toHaveBeenCalledWith(expect.stringMatching(/^\/api\/transactions/), expect.anything())

    fireEvent.click(wohnen)

    expect(await screen.findByText('Miete')).toBeInTheDocument()
    expect(wohnen).toHaveAttribute('aria-expanded', 'true')
    expect(fetchMock).toHaveBeenCalledWith('/api/transactions?month=2026-10', expect.anything())
    const bookings = within(item('Wohnen'))
    expect(bookings.getByText('fix')).toBeInTheDocument()
    expect(bookings.getByText('01.10.2026')).toBeInTheDocument()
    expect(bookings.queryByText('Fähre')).not.toBeInTheDocument()

    fireEvent.click(wohnen)
    expect(screen.queryByText('Miete')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Freizeit/ }))
    expect(await screen.findByText('Keine Buchungen in diesem Monat.')).toBeInTheDocument()
  })

  // Ticket #138: one button opens and closes every budget row
  it('opens and closes all budget rows at once', async () => {
    renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Alle aufklappen' }))
    expect(screen.getByRole('button', { name: /Wohnen/ })).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('button', { name: /Freizeit/ })).toHaveAttribute('aria-expanded', 'true')
    expect(await screen.findByText('Miete')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Alle zuklappen' }))
    expect(screen.getByRole('button', { name: /Wohnen/ })).toHaveAttribute('aria-expanded', 'false')
  })

  it('shows no first steps in an empty past month', async () => {
    renderPage(
      { ...dashboard, categories: [], income: [] },
      categories.map((c) => ({ ...c, targetValidFrom: null })),
    )

    expect(await screen.findByRole('button', { name: /^Einnahmen/ })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Erste Schritte' })).not.toBeInTheDocument()
  })

  // P8, 27f2: the reserve of a rare item is a row like a transfer in the open budget row, orange when the pot was
  // too small
  it('shows what a rare item put aside and what its pot paid', async () => {
    const pot = {
      itemId: 5, name: 'Kfz-Versicherung', categoryId: 1, amount: 1200, monthly: 100, balance: 1000, due: false,
      nextDue: '2027-03-15', paid: 0, fromPot: 0, shortfall: 0, months: 12,
    }
    renderPage({ ...dashboard, reserves: [pot] })
    await screen.findByRole('button', { name: /^Einnahmen/ })
    expect(screen.queryByText('Rücklage Kfz-Versicherung', { exact: false })).not.toBeInTheDocument()
    fireEvent.click(within(item('Wohnen')).getByRole('button'))
    const row = (await screen.findByText(/Rücklage Kfz-Versicherung/)).closest('li') as HTMLElement
    expect(row).toHaveTextContent('zurückgelegt für 1.200,00 € jährlich · fällig im März')
    expect(row).not.toHaveTextContent('1.000,00')
    expect(row).toHaveTextContent('100,00 €')
  })

  // 27f4: the reserve row is grey like a transfer, not green
  it('shows the reserve row in the colour of a transfer', async () => {
    const pot = {
      itemId: 5, name: 'Kfz-Versicherung', categoryId: 1, amount: 1200, monthly: 100, balance: 1000, due: false,
      nextDue: '2027-03-15', paid: 0, fromPot: 0, shortfall: 0, months: 12,
    }
    renderPage({ ...dashboard, reserves: [pot] })
    await screen.findByRole('button', { name: /^Einnahmen/ })
    fireEvent.click(within(item('Wohnen')).getByRole('button'))
    const row = (await screen.findByText(/Rücklage Kfz-Versicherung/)).closest('li') as HTMLElement
    expect(within(row).getByText('100,00 €')).toHaveClass('transfer')
    expect(within(row).getByText('100,00 €')).not.toHaveClass('saving')
  })

  // 27f4: Ausgaben opens on the budget table; the head keeps the real expenses
  it('folds the budget table into the Ausgaben card', async () => {
    renderPage({ ...dashboard, expenses: { ...dashboard.expenses, fromBudget: 415, fromSetAside: 480 } })
    const head = await screen.findByRole('button', { name: /^Ausgaben/ })
    expect(head).toHaveAttribute('aria-expanded', 'true')
    expect(within(tile('Ausgaben')).getByText('Wohnen')).toBeInTheDocument()
    expect(tile('Ausgaben')).toHaveTextContent('aus dem Budget415,00 €aus Sparzielen und Rücklagen480,00 €')
    expect(within(tile('Ausgaben')).getByRole('link', { name: /Alle Buchungen im Oktober/ })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Budget' })).not.toBeInTheDocument()

    fireEvent.click(head)
    expect(head).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByText('Wohnen')).not.toBeInTheDocument()
    expect(tile('Ausgaben')).toHaveTextContent('895,00 €')
  })

  // R54: a payment the reserve covers in full says so and is no warning
  it('says gedeckt aus Rücklage when the pot covers the payment', async () => {
    const pot = {
      itemId: 5, name: 'Kfz-Versicherung', categoryId: 1, amount: 1200, monthly: 100, balance: 1200, due: true,
      nextDue: '2026-10-15', paid: 1200, fromPot: 1200, shortfall: 0, months: 12,
    }
    renderPage({ ...dashboard, reserves: [pot] })
    await screen.findByRole('button', { name: /^Einnahmen/ })
    fireEvent.click(within(item('Wohnen')).getByRole('button'))
    const row = (await screen.findByText(/^Rücklage Kfz-Versicherung/)).closest('li') as HTMLElement
    expect(row).toHaveTextContent('gedeckt aus Rücklage Kfz-Versicherung')
    expect(row).not.toHaveClass('short')
  })

  it('shows in orange what was missing in the pot', async () => {
    const pot = {
      itemId: 5, name: 'Kfz-Versicherung', categoryId: 1, amount: 1200, monthly: 100, balance: 1000, due: true,
      nextDue: '2026-10-15', paid: 1200, fromPot: 1000, shortfall: 200, months: 12,
    }
    renderPage({ ...dashboard, reserves: [pot] })
    await screen.findByRole('button', { name: /^Einnahmen/ })
    fireEvent.click(within(item('Wohnen')).getByRole('button'))
    const row = (await screen.findByText(/Rücklage Kfz-Versicherung/)).closest('li') as HTMLElement
    // 27f4 (decision 60): the row keeps the monthly share; the payment is its own booking
    expect(row).toHaveTextContent('Zahlung 1.200,00 € aus der Rücklage · 200,00 € fehlten darin')
    expect(row).toHaveTextContent('100,00 €')
    expect(row).toHaveClass('short')
  })

  // 27f3: a booking in an open category opens the booking dialog
  it('edits a booking right from the open category', async () => {
    renderPage()
    await screen.findByRole('region', { name: 'Gespart' })
    fireEvent.click(within(item('Wohnen')).getByRole('button'))
    fireEvent.click(await screen.findByRole('button', { name: /Miete/ }))
    expect(await screen.findByRole('dialog', { name: 'Buchung bearbeiten' })).toBeInTheDocument()
  })
})

// US43: the overview per Ist stage (R35, R36)
const stagePlan = {
  month: dashboard.month, income: 2500, fixed: 900, budgets: 400, saving: 200, unplanned: 1000, savingRate: 8, planTotal: 1300,
  averageIncome: null, minimumIncome: null, averageMonths: 0,
  categories: [{ group: 'BUDGET', categoryId: 1, categoryName: 'Lebensmittel', total: 400 }],
  items: [],
}

function renderStage(stage: 1 | 2 | 3, variable: unknown = { amount: null, moreThanExpected: false, date: '2026-11-30', accounts: 0 }, data = dashboard) {
  const me = { id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage: stage, setupDone: true }
  vi.stubGlobal('fetch', vi.fn((url: string) => {
    if (url === '/api/auth/me') return json(me)
    if (url.startsWith('/api/accounts/variable')) return json(variable)
    if (url.startsWith('/api/dashboard')) return json(data)
    if (url.startsWith('/api/plan')) return json(stagePlan)
    if (url.startsWith('/api/categories')) return json(categories)
    return new Promise<Response>(() => {})
  }))
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <DashboardPage month={dashboard.month} />
    </QueryClientProvider>,
  )
}

describe('DashboardPage per Ist stage', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('shows only the plan in stage 1, without booking', async () => {
    renderStage(1)

    expect(await screen.findByText(/Du verfolgst nur den Plan/)).toBeInTheDocument()
    expect(screen.getByLabelText('Plan des Monats')).toHaveTextContent('Nicht verplant1.000,00 €')
    expect(screen.getByRole('region', { name: 'Budgets im Monat' })).toHaveTextContent('Lebensmittel400,00 €')
    expect(screen.queryByRole('button', { name: 'Buchung' })).not.toBeInTheDocument()
  })

  // R36 (23.11.2026): a balance on any day; the overview names the period since the balance before
  it('shows the variable spending since the balance before in stage 2', async () => {
    renderStage(2, { amount: 320, moreThanExpected: false, date: '2026-11-15', from: '2026-10-31', accounts: 1 })

    expect(await screen.findByText('Variabel ausgegeben')).toBeInTheDocument()
    const row = screen.getByText('Variabel ausgegeben').closest('li') as HTMLElement
    expect(row).toHaveTextContent('320,00 € von 400,00 €')
    expect(row).toHaveTextContent('Seit dem Kontostand am 31.10.2026 bis zum 15.11.2026, gegen die Summe deiner Budgets.')
  })

  it('asks for the balance at the end of the month in stage 2 when the month has none', async () => {
    renderStage(2)

    expect(await screen.findByText(/Trag am Monatsende den Kontostand/)).toBeInTheDocument()
  })

  // R36 (review 23.11.2026): the very first balance is the start; the overview asks for the one at the end of the month
  it('calls the first balance the start in stage 2', async () => {
    renderStage(2, { amount: null, moreThanExpected: false, date: null, from: null, accounts: 0, start: '2026-11-22' })

    expect(await screen.findByText(/Dein Kontostand vom 22\.11\.2026 ist der Start\. Trag am Monatsende den nächsten/)).toBeInTheDocument()
  })

  // Review 23.11.2026: a period that starts within the month is marked as part of it
  it('marks a period that starts within the month', async () => {
    renderStage(2, { amount: 120, moreThanExpected: false, date: '2026-10-31', from: '2026-10-22', accounts: 1, start: '2026-10-22' })

    expect(await screen.findByText('Teilmonat seit 22.10.2026:')).toBeInTheDocument()
  })

  it('shows all budgets together in stage 3', async () => {
    renderStage(3)

    expect(await screen.findByText('Alle Budgets zusammen')).toBeInTheDocument()
    expect(screen.getByText(/Einzelne Budgets siehst du in Stufe 4/)).toBeInTheDocument()
  })

  it('leaves out of the budgets in stage 3 what a saving goal paid', async () => {
    renderStage(3, undefined, { ...dashboard, expenses: { ...dashboard.expenses, oneOff: 1140, oneOffFromBudget: 80 } })

    expect((await screen.findByText('Alle Budgets zusammen')).closest('li')).toHaveTextContent('80,00 € von')
  })
})

// R37: the expenses without a category stand in a row of their own, in no budget
describe('DashboardPage without category', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('shows the row Ohne Kategorie with a link to assign', async () => {
    renderPage({
      ...dashboard,
      categories: [...dashboard.categories, { id: null, name: 'Ohne Kategorie', target: null, actual: 45, difference: null }],
    })

    const row = (await screen.findByText('Ohne Kategorie')).closest('li') as HTMLElement
    expect(row).toHaveTextContent('45,00 €')
    expect(row).toHaveTextContent('zählt zu den variablen Kosten, aber zu keinem Budget')
    expect(within(row).getByRole('link', { name: 'Zuordnen ›' })).toBeInTheDocument()
  })
})
