import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type {
  EvaluationData,
  EvaluationMonth,
  IstStage,
  Plan,
  PlanYearData,
  ReserveData,
  SpendingData,
} from '../api/types'
import { EvaluationPage } from './EvaluationPage'

// Fictional values (spec section 12), shaped like the backend responses. Today is 5 December 2026.

const plan: Plan = {
  month: '2026-12',
  income: 3000,
  fixed: 1200,
  budgets: 800,
  saving: 300,
  unplanned: 700,
  savingRate: 10,
  planTotal: 2000,
  averageIncome: null,
  minimumIncome: null,
  averageMonths: 0,
  categories: [
    { group: 'FIXED', categoryId: 1, categoryName: 'Wohnen', total: 1200 },
    { group: 'BUDGET', categoryId: 7, categoryName: 'Lebensmittel', total: 800 },
  ],
  items: [],
}

const planYear: PlanYearData = {
  month: '2026-12',
  income: 3000,
  fixedShare: 40,
  budgetShare: 26.7,
  budgetCount: 1,
  monthly: 2000,
  yearly: 24000,
  categories: [
    {
      id: 1,
      name: 'Wohnen',
      icon: 'home',
      monthly: 1200,
      yearly: 14400,
      share: 40,
      items: [
        { id: 11, name: 'Miete', amount: 1100, rhythmUnit: 'MONTH', rhythmCount: 1, monthly: 1100, yearly: 13200 },
        { id: 12, name: 'Hausrat', amount: 1200, rhythmUnit: 'MONTH', rhythmCount: 12, monthly: 100, yearly: 1200 },
      ],
    },
    {
      id: 7,
      name: 'Lebensmittel',
      icon: 'cart',
      monthly: 800,
      yearly: 9600,
      share: 26.7,
      items: [{ id: 13, name: 'Lebensmittel', amount: 800, rhythmUnit: null, rhythmCount: null, monthly: 800, yearly: 9600 }],
    },
  ],
  forecast: Array.from({ length: 12 }, (_, i) => ({
    month: `${i === 0 ? 2026 : 2027}-${String(i === 0 ? 12 : i).padStart(2, '0')}`,
    plannedIncome: 3000,
    plannedOut: 2300,
  })),
}

const reserves: ReserveData = {
  month: '2026-12',
  monthlyReserve: 100,
  reserveBalance: 400,
  reserveTotal: 1200,
  reserves: [
    {
      itemId: 12,
      description: 'Hausrat',
      categoryName: 'Wohnen',
      amount: 1200,
      rhythmUnit: 'MONTH',
      rhythmCount: 12,
      nextDate: '2027-08-01',
      reserve: true,
      monthly: 100,
      saved: 400,
      ratesLeft: 8,
    },
    {
      itemId: 13,
      description: 'Klassenfahrt',
      categoryName: 'Wohnen',
      amount: 300,
      rhythmUnit: 'MONTH',
      rhythmCount: 12,
      nextDate: '2027-08-20',
      reserve: false,
      monthly: 0,
      saved: 0,
      ratesLeft: 8,
    },
  ],
  forecast: [],
}

function month(m: string, values: Partial<EvaluationMonth> = {}): EvaluationMonth {
  return { month: m, income: 3000, expenses: 1800, fixed: 1200, variable: 600, saving: 300, setAside: 0, rest: 900, balance: 5000, balanceGap: null, ...values }
}

const evaluation: EvaluationData = {
  from: '2025-12',
  to: '2026-11',
  months: 2,
  requestedMonths: 12,
  averages: { income: 3000, expenses: 1900, fixed: 1200, variable: 700, saving: 300, setAside: 0, rest: 800, savingRate: 10 },
  totals: { income: 6000, expenses: 3800, fixed: 2400, variable: 1400, saving: 600, setAside: 0, rest: 1600, savingRate: 10 },
  previous: null,
  history: [month('2026-10', { balanceGap: 140 }), month('2026-11', { expenses: 2000, variable: 800, rest: 700, balance: 5700 })],
  plan: {
    income: { plan: 3000, actual: 3000, monthsInPlan: 2, ratedMonths: 2, missed: false, difference: 0 },
    fixed: { plan: 1200, actual: 1200, monthsInPlan: 2, ratedMonths: 2, missed: false, difference: 0 },
    variable: { plan: 608, actual: 700, monthsInPlan: 1, ratedMonths: 2, missed: true, difference: 92 },
    saving: { plan: 300, actual: 300, monthsInPlan: 2, ratedMonths: 2, missed: false, difference: 0 },
  },
  accounts: [
    {
      id: 1,
      name: 'Girokonto',
      start: 4300,
      end: 5700,
      change: 1400,
      statements: 2,
      checks: 1,
      gaps: 1,
      gapTotal: 140,
      holdings: false,
      months: [
        { month: '2026-10', balance: 5000, entered: true, gap: 140 },
        { month: '2026-11', balance: 5700, entered: true, gap: null },
      ],
    },
    {
      id: 2,
      name: 'Kreditkarte',
      start: null,
      end: null,
      change: null,
      statements: 0,
      checks: 0,
      gaps: 0,
      gapTotal: null,
      holdings: false,
      months: [
        { month: '2026-10', balance: null, entered: false, gap: null },
        { month: '2026-11', balance: null, entered: false, gap: null },
      ],
    },
  ],
  flows: {
    income: [{ name: 'Gehalt/Lohn (netto)', average: 3000, total: 6000 }],
    fixed: [{ name: 'Wohnen', average: 1200, total: 2400 }],
    variable: [{ name: 'Lebensmittel', average: 700, total: 1400 }],
  },
  income: [
    {
      id: 15,
      name: 'Gehalt/Lohn (netto)',
      icon: 'wallet',
      total: 6000,
      average: 3000,
      monthsWithAmount: 2,
      averageFixed: null,
      averageVariable: null,
      change: null,
      budgetMonths: null,
      monthsWithBudget: null,
      averageBudget: null,
      months: [
        { month: '2026-10', amount: 3000, variable: null, budget: null },
        { month: '2026-11', amount: 3000, variable: null, budget: null },
      ],
    },
  ],
  expenses: [
    {
      id: 1,
      name: 'Wohnen',
      icon: 'home',
      total: 2400,
      average: 1200,
      monthsWithAmount: 2,
      averageFixed: 1200,
      averageVariable: 0,
      change: null,
      budgetMonths: null,
      monthsWithBudget: null,
      averageBudget: null,
      months: [
        { month: '2026-10', amount: 1200, variable: 0, budget: null },
        { month: '2026-11', amount: 1200, variable: 0, budget: null },
      ],
    },
    {
      id: 7,
      name: 'Lebensmittel',
      icon: 'cart',
      total: 1400,
      average: 700,
      monthsWithAmount: 2,
      averageFixed: 0,
      averageVariable: 700,
      change: 12,
      budgetMonths: 1,
      monthsWithBudget: 2,
      averageBudget: 650,
      months: [
        { month: '2026-10', amount: 600, variable: 600, budget: 650 },
        { month: '2026-11', amount: 800, variable: 800, budget: 650 },
      ],
    },
  ],
  insights: [
    { type: 'SAVING_RATE', label: null, amount: 300, amount2: 600, share: 10, count: 2, count2: 2, month: null, month2: null, date: null, names: [] },
    { type: 'MOST_EXPENSIVE_MONTH', label: null, amount: 2000, amount2: 1800, share: null, count: null, count2: null, month: '2026-11', month2: '2026-10', date: null, names: [] },
  ],
}

const spending: SpendingData = {
  months: 2,
  count: 3,
  perMonth: 2,
  total: 130,
  average: 43.33,
  median: 40,
  weekdays: [1, 2, 3, 4, 5, 6, 7].map((day) => ({ day, total: day === 6 ? 90 : day === 1 ? 40 : 0, share: day === 6 ? 69.2 : day === 1 ? 30.8 : 0 })),
  topWeekday: 6,
  shareUntil15: 61.5,
  counterparties: [
    { name: 'Supermarkt Nord', count: 2, total: 120, averagePerMonth: 60, categoryName: 'Lebensmittel' },
    { name: 'Bäckerei', count: 1, total: 10, averagePerMonth: 5, categoryName: 'Lebensmittel' },
  ],
  largest: [
    { id: 3, date: '2026-11-07', amount: 80, counterparty: 'Supermarkt Nord', categoryName: 'Lebensmittel' },
    { id: 2, date: '2026-10-05', amount: 40, counterparty: 'Supermarkt Nord', categoryName: 'Lebensmittel' },
  ],
  smallCount: 0,
  smallTotal: 0,
  course: {
    month: '2026-12',
    running: true,
    budgets: 800,
    days: Array.from({ length: 31 }, (_, i) => ({ day: i + 1, average: 2 * (i + 1), compare: i < 5 ? i : null })),
  },
}

function json(body: unknown, status = 200) {
  return Promise.resolve(new Response(JSON.stringify(body), { status }))
}

function renderPage(stage: IstStage = 4, overrides: { evaluation?: EvaluationData; firstBooking?: string | null } = {}) {
  const fetchMock = vi.fn((url: string) => {
    if (url === '/api/auth/me') {
      return json({ id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage: stage, setupDone: true })
    }
    if (url === '/api/transactions/range') {
      const from = overrides.firstBooking === undefined ? '2020-01-05' : overrides.firstBooking
      return json({ from, to: from })
    }
    if (url.startsWith('/api/evaluation/plan')) return json(planYear)
    if (url.startsWith('/api/evaluation/spending')) return json(spending)
    if (url.startsWith('/api/evaluation/bookings')) {
      return json({
        count: 9,
        bookings: [{ id: 5, date: '2026-11-07', description: 'Einkauf', counterparty: 'Supermarkt Nord', amount: -80, fix: false }],
      })
    }
    if (url.startsWith('/api/evaluation')) return json(overrides.evaluation ?? evaluation)
    if (url.startsWith('/api/plan')) return json(plan)
    if (url.startsWith('/api/reserves')) return json(reserves)
    if (url === '/api/accounts') {
      return json([
        {
          role: 'EVERYDAY',
          total: 0,
          accounts: [
            {
              id: 2,
              name: 'Kreditkarte',
              iban: null,
              role: 'EVERYDAY',
              defaultAccount: false,
              archived: false,
              balance: -280,
              statementDate: null,
              statementAmount: null,
              lowerLimitMode: 'OFF',
              lowerLimit: null,
              belowLimit: false,
            },
          ],
        },
      ])
    }
    if (url.startsWith('/api/bank-accounts')) return json([])
    return new Promise<Response>(() => {})
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <EvaluationPage />
    </QueryClientProvider>,
  )
  return fetchMock
}

function goTo(hash: string) {
  act(() => {
    window.location.hash = hash
    window.dispatchEvent(new HashChangeEvent('hashchange'))
  })
}

async function nav() {
  return screen.findByRole('navigation', { name: 'Auswertung' })
}

describe('EvaluationPage', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(2026, 11, 5))
    window.location.hash = '#/auswertung'
  })

  afterEach(() => {
    vi.useRealTimers()
    window.location.hash = ''
    localStorage.clear()
  })

  // R41: every stage unlocks one more sub page; each has its own address
  it('shows all four sub pages in stage 4 and opens the Rückblick', async () => {
    renderPage(4)

    const links = within(await nav()).getAllByRole('link')
    expect(links.map((l) => l.textContent)).toEqual(['Plan', 'Rückblick', 'Ausgaben', 'Kategorien'])
    expect(within(await nav()).getByRole('link', { name: 'Ausgaben' })).toHaveAttribute('href', '#/auswertung/ausgaben')
    expect(within(await nav()).getByRole('link', { name: 'Rückblick' })).toHaveAttribute('aria-current', 'page')
    expect(await screen.findByText('Gesamt Oktober 2026 bis November 2026')).toBeInTheDocument()
  })

  // Issue #316
  it('opens the Plan while there is no booking before this month', async () => {
    renderPage(4, { firstBooking: null })

    expect(await screen.findByRole('link', { name: 'Plan' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: 'Rückblick' })).toBeInTheDocument()
  })

  it('shows only the Plan in stage 1 with a hint on the next stage', async () => {
    renderPage(1)

    expect(await screen.findByText('Dein Plan aufs Jahr gerechnet')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Auswertung' })).not.toBeInTheDocument()
    expect(screen.getByText(/Trägst du deinen Kontostand ein \(Stufe 2\)/)).toBeInTheDocument()
  })

  it('opens the start page when the stage does not have the chosen one', async () => {
    window.location.hash = '#/auswertung/kategorien'
    renderPage(2)

    const links = within(await nav()).getAllByRole('link')
    expect(links.map((l) => l.textContent)).toEqual(['Plan', 'Rückblick'])
    expect(within(await nav()).getByRole('link', { name: 'Rückblick' })).toHaveAttribute('aria-current', 'page')
  })

  // R41: the former Vorausschau is part of the Plan
  it('opens the Plan for the address of the former Vorausschau', async () => {
    window.location.hash = '#/auswertung/vorausschau'
    renderPage(3)

    expect(within(await nav()).getByRole('link', { name: 'Plan' })).toHaveAttribute('aria-current', 'page')
  })

  // R42
  it('shows the plan tiles, the year per category with its items, the next 12 months and the reserves', async () => {
    window.location.hash = '#/auswertung/plan'
    renderPage(4)

    expect(await screen.findByText('40 % vom Einkommen')).toBeInTheDocument()
    expect(screen.getByText('26,7 % in 1 Budget')).toBeInTheDocument()
    expect(screen.getByText('Sparquote 10 %')).toBeInTheDocument()
    const table = screen.getByRole('table', { name: 'Plan aufs Jahr' })
    expect(within(table).getByText('14.400,00')).toBeInTheDocument()
    expect(within(table).queryByText('Miete')).not.toBeInTheDocument()
    fireEvent.click(within(table).getByRole('button', { name: /Wohnen/ }))
    expect(within(table).getByText('Miete')).toBeInTheDocument()
    expect(within(table).getByText('1.200,00 € jährlich')).toBeInTheDocument()
    expect(screen.getByText('Die nächsten 12 Monate')).toBeInTheDocument()
    expect(await screen.findByText('400,00 € von 1.200,00 € in Rücklagen')).toBeInTheDocument()
    expect(screen.getByText('Jeden Monat 100,00 € eingeplant')).toBeInTheDocument()
    // The reserves are grouped by due month, collapsed until a month is opened
    const reserveTable = screen.getByRole('table', { name: 'Kosten, die nicht jeden Monat kommen' })
    const august = within(reserveTable).getByRole('button', { name: /August 2027/ })
    expect(august).toHaveAttribute('aria-expanded', 'false')
    expect(within(reserveTable).queryByText('Hausrat')).not.toBeInTheDocument()
    fireEvent.click(august)
    expect(august).toHaveAttribute('aria-expanded', 'true')
    expect(within(reserveTable).getByText('Hausrat')).toBeInTheDocument()
    expect(within(reserveTable).getByText('jährlich, am 01.08.2027')).toBeInTheDocument()
    // R89: the month and the item name what is really set aside, an item paid at once has no reserve
    expect(within(reserveTable).getAllByText('400,00 € von 1.200,00 €')).toHaveLength(2)
    expect(within(reserveTable).getByText('wird auf einmal bezahlt')).toBeInTheDocument()
  })

  // R43
  // Ticket #244: a period up to the current month is possible and says that the month is not over yet
  it('allows the current month as the end of a period with a hint', async () => {
    renderPage(4)
    await screen.findByText(/Es zählen/)

    fireEvent.click(screen.getByRole('button', { name: 'Zeitraum …' }))
    const to = screen.getByLabelText('Bis')
    expect(to).toHaveAttribute('max', '2026-12')
    fireEvent.change(to, { target: { value: '2026-12' } })
    expect(screen.getByText('Dezember 2026 läuft noch; seine Zahlen sind vorläufig.')).toBeInTheDocument()
  })

  it('shows the averages, the months, Plan und Ist with a missed area in orange and the accounts', async () => {
    renderPage(4)

    expect(await screen.findByText('Es zählen 2 Monate von 12, weil es erst ab Oktober 2026 Buchungen gibt.')).toBeInTheDocument()
    expect(screen.getByText(/^6\.000,00\s€$/)).toBeInTheDocument()
    expect(screen.getByText('Sparquote 10 %')).toBeInTheDocument()
    // Without the months before there is no comparison line
    expect(screen.queryByText(/ggü\./)).not.toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Monat für Monat' })).toBeInTheDocument()
    expect(screen.queryByText('Rücklagen (€)')).not.toBeInTheDocument()
    const missed = screen.getByText('92,00 € über Plan')
    expect(missed).toHaveClass('negative')
    expect(screen.getByText('1 von 2 Monaten unter den Budgets')).toBeInTheDocument()
    const accounts = screen.getByRole('table', { name: 'Konten' })
    expect(within(accounts).getByText('+1.400,00 €')).toBeInTheDocument()
  })

  // R117: the sum of the months until the average is chosen, which stays chosen
  it('switches between the sum and the average month', async () => {
    renderPage(4)

    fireEvent.click(await screen.findByRole('button', { name: 'Ø Monat' }))
    expect(screen.getByText('Ø Einnahmen')).toBeInTheDocument()
    expect(screen.getByText('Dein durchschnittlicher Monat')).toBeInTheDocument()
    expect(screen.getAllByText(/^3\.000,00\s€$/).length).toBeGreaterThan(0)
    expect(localStorage.getItem('budget.history')).toBe('average')
  })

  // R92: income − expenses − saved − set aside = left
  it('shows what was set aside or paid from it, so the numbers add up', async () => {
    renderPage(4, {
      evaluation: {
        ...evaluation,
        totals: { ...evaluation.totals!, setAside: -80, rest: 1680 },
        history: [month('2026-10', { setAside: 47, rest: 853 }), month('2026-11', { setAside: -127, rest: 1027 })],
      },
    })

    expect(await screen.findByText(/^mit 80,00\s€ aus Rücklagen und Sparzielen$/)).toBeInTheDocument()
    const table = screen.getByRole('table', { name: 'Monat für Monat' })
    expect(within(table).getByRole('columnheader', { name: 'Rücklagen (€)' })).toBeInTheDocument()
    expect(within(table).getByRole('cell', { name: '47,00' })).toBeInTheDocument()
  })

  // Ticket #302: against a plan of 0 every month would count as reached
  it('does not rate saving in months without a savings plan', async () => {
    const plan = { ...evaluation.plan!, saving: { plan: 0, actual: 50, monthsInPlan: 0, ratedMonths: 0, missed: false, difference: 50 } }
    renderPage(4, { evaluation: { ...evaluation, plan } })

    expect(await screen.findByText('nichts geplant')).toBeInTheDocument()
    expect(screen.queryByText(/wie geplant gespart/)).not.toBeInTheDocument()
  })

  // E22
  it('shows the check of each account and opens the account window for one without a balance', async () => {
    renderPage(4)

    const accounts = await screen.findByRole('table', { name: 'Konten' })
    // The table is closed by default; its summary names what the check found
    expect(accounts.closest('details')).not.toHaveAttribute('open')
    expect(screen.getByText('· 1 Lücke · 1 Konto ohne Kontostand')).toBeInTheDocument()
    // The check stands in its own column and, for narrow screens, below the name (CSS shows one of them)
    expect(within(accounts).getAllByText('1 Lücke, zusammen 140,00 €')).toHaveLength(2)
    expect(within(accounts).getAllByText('kein Kontostand, zählt nicht mit')).toHaveLength(2)
    expect(screen.getByText('Lücke: Buchungen gehen nicht auf')).toBeInTheDocument()

    fireEvent.click(within(accounts).getAllByRole('button', { name: 'Kontostand eintragen' })[0])

    // The window of the page Konten, with the end of the last month as the day of the balance
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByDisplayValue('Kreditkarte')).toBeInTheDocument()
    expect(within(dialog).getByLabelText('Stichtag des Kontostands')).toHaveValue('2026-11-30')
  })

  // Decision 153: the purchases of a Bestand are not booked, so nothing is checked and no reason is named
  it('says only that a depot with a Bestand is not checked', async () => {
    const depot = { ...evaluation.accounts[0], name: 'Depot A', statements: 1, checks: 0, gaps: 0, gapTotal: null, holdings: true }
    renderPage(4, { evaluation: { ...evaluation, accounts: [depot, { ...depot, id: 9, statements: 3, checks: 1 }] } })

    const accounts = await screen.findByRole('table', { name: 'Konten' })
    expect(within(accounts).getAllByText('nicht geprüft')).toHaveLength(4)
    expect(within(accounts).queryByText('Buchungen gehen auf')).not.toBeInTheDocument()
  })

  it('names the change against the months before', async () => {
    renderPage(4, {
      evaluation: {
        ...evaluation,
        previous: {
          months: 12,
          averages: { ...evaluation.averages!, savingRate: 8 },
          changes: { income: 0, expenses: 5, rest: -3 },
        },
      },
    })

    expect(await screen.findByText('gleich wie in den 12 Monaten davor')).toBeInTheDocument()
    expect(screen.getByText('+5 % ggü. den 12 Monaten davor')).toHaveClass('negative')
    expect(screen.getByText('−3 % ggü. den 12 Monaten davor')).toHaveClass('negative')
  })

  // R44
  it('words the cards of "Gut zu wissen" with their formula behind the info symbol', async () => {
    renderPage(4)

    expect(await screen.findByText('Gut zu wissen')).toBeInTheDocument()
    expect(screen.getByText('in 2 von 2 Monaten gespart')).toBeInTheDocument()
    const cards = screen.getByRole('list', { name: 'Gut zu wissen' })
    expect(within(cards).getByText('November 2026')).toBeInTheDocument()
    expect(screen.getByText('Sparsamster: Oktober 2026 mit 1.800,00 €')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Erklärung: Sparquote' }))
    expect(screen.getByRole('tooltip')).toHaveTextContent('Ø gespart ÷ Ø Einnahmen')
  })

  // E21: the card names at most three items, cut when long, and how many rose in all
  it('keeps the card "Fixkosten gestiegen" short', async () => {
    renderPage(4, {
      evaluation: {
        ...evaluation,
        insights: [{
          type: 'FIXED_INCREASE', label: null, amount: 541.85, amount2: 6502.2, share: null, count: 16, count2: null,
          month: null, month2: null, date: null,
          names: ['Putzfrau', 'Bausparkasse Bausparvertrag Sparrate 75,00 EUR', 'KFZ-Versicherung'],
        }],
      },
    })

    expect(await screen.findByText('+541,85 € im Monat')).toBeInTheDocument()
    expect(
      screen.getByText('16 Posten neu oder teurer, am meisten Putzfrau, Bausparkasse Bausparvertrag… und KFZ-Versicherung'),
    ).toBeInTheDocument()
    expect(screen.getByText('6.502,20 € mehr im Jahr')).toBeInTheDocument()
  })

  it('explains a period without a counted month', async () => {
    renderPage(4, {
      evaluation: { ...evaluation, months: 0, averages: null, totals: null, plan: null, history: [], accounts: [], insights: [] },
    })

    expect(await screen.findByText(/noch keinen Monat mit Buchungen/)).toBeInTheDocument()
    expect(screen.queryByText('Gesamt Oktober 2026 bis November 2026')).not.toBeInTheDocument()
  })

  it('asks for the period of the new request', async () => {
    const fetchMock = renderPage(4)
    await screen.findByText('Gesamt Oktober 2026 bis November 2026')

    fireEvent.click(screen.getByRole('button', { name: 'Letzte 3 Monate' }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/evaluation?from=2026-09&to=2026-11', expect.anything()))
  })

  // R45
  it('shows the spending with counterparties, weekdays, the course and the largest expenses', async () => {
    window.location.hash = '#/auswertung/ausgaben'
    const fetchMock = renderPage(3)

    expect(await screen.findByText('Samstag')).toBeInTheDocument()
    expect(screen.getByText('69,2 % deiner variablen Ausgaben')).toBeInTheDocument()
    expect(screen.getByText('Median 40,00 €')).toBeInTheDocument()
    expect(within(screen.getByRole('table', { name: 'Gegenseiten' })).getByText('Supermarkt Nord')).toBeInTheDocument()
    // Stage 3 has no category column
    expect(within(screen.getByRole('table', { name: 'Gegenseiten' })).queryByText('Kategorie')).not.toBeInTheDocument()
    expect(screen.getByRole('table', { name: 'Größte Einzelausgaben' })).toBeInTheDocument()
    expect(screen.getByText(/Mit Kategorien an deinen Buchungen \(Stufe 4\)/)).toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Vergleichen mit'), { target: { value: '2026-10' } })
    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/evaluation/spending?from=2025-12&to=2026-11&compare=2026-10',
        expect.anything(),
      ),
    )
  })

  // R46
  it('opens a category with its numbers and its newest bookings', async () => {
    window.location.hash = '#/auswertung/kategorien'
    const fetchMock = renderPage(4)

    const table = await screen.findByRole('table', { name: 'Kategorien' })
    expect(within(table).getByText('1/2')).toBeInTheDocument()
    expect(within(table).getByText('+12 %')).toHaveClass('negative')
    fireEvent.click(within(table).getByRole('button', { name: /Lebensmittel/ }))

    expect(within(table).getByText('1 von 2 Monaten')).toBeInTheDocument()
    expect(await within(table).findByText('Supermarkt Nord')).toBeInTheDocument()
    expect(within(table).getByText('Alle 9 Buchungen in Transaktionen ansehen →')).toHaveAttribute(
      'href',
      '#/transaktionen?von=2026-10-01&bis=2026-11-30&kategorie=7&art=ausgaben',
    )
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/evaluation/bookings?from=2025-12&to=2026-11&category=7&kind=expense',
      expect.anything(),
    )
  })

  it('switches the categories to the income', async () => {
    window.location.hash = '#/auswertung/kategorien'
    renderPage(4)

    await screen.findByRole('table', { name: 'Kategorien' })
    fireEvent.click(screen.getByRole('button', { name: 'Einnahmen' }))

    expect(screen.getByText('Einnahmen je Kategorie')).toBeInTheDocument()
    expect(within(screen.getByRole('table', { name: 'Kategorien' })).getByText('Gehalt/Lohn (netto)')).toBeInTheDocument()
  })

  // R46: an income category opens like an expense category, with the link into Transaktionen filtered on it
  it('opens an income category with its bookings and the filtered link', async () => {
    window.location.hash = '#/auswertung/kategorien'
    const fetchMock = renderPage(4)

    await screen.findByRole('table', { name: 'Kategorien' })
    fireEvent.click(screen.getByRole('button', { name: 'Einnahmen' }))
    const table = screen.getByRole('table', { name: 'Kategorien' })
    fireEvent.click(within(table).getByRole('button', { name: /Gehalt\/Lohn/ }))

    expect(await within(table).findByText('Alle 9 Buchungen in Transaktionen ansehen →')).toHaveAttribute(
      'href',
      '#/transaktionen?von=2026-10-01&bis=2026-11-30&kategorie=15&art=einnahmen',
    )
    // Without sign like the sums of the table
    expect(within(table).getByText('80,00 €')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/evaluation/bookings?from=2025-12&to=2026-11&category=15&kind=income',
      expect.anything(),
    )
  })

  // R41: the period stays while switching between the sub pages
  it('keeps the period when switching between Rückblick and Kategorien', async () => {
    const fetchMock = renderPage(4)
    await screen.findByText('Gesamt Oktober 2026 bis November 2026')
    fireEvent.click(screen.getByRole('button', { name: 'Letzte 6 Monate' }))

    goTo('#/auswertung/kategorien')

    expect(screen.getByRole('button', { name: 'Letzte 6 Monate' })).toHaveAttribute('aria-pressed', 'true')
    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/evaluation?from=2026-06&to=2026-11', expect.anything()))
  })
})
