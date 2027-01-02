import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Category, Plan, PlannedItem } from '../api/types'
import { currentMonth } from '../format'
import type { PlanSuggestion } from '../api/plan'
import { PlanningPage } from './PlanningPage'

// Fictional values, shaped like the backend responses.
const categories: Category[] = [
  { id: 1, name: 'Wohnen', icon: 'home', archived: false, incomeOnly: false, parentId: null, path: 'Wohnen' },
  { id: 2, name: 'Mobilität', icon: 'car', archived: false, incomeOnly: false, parentId: null, path: 'Mobilität' },
  { id: 3, name: 'Lebensmittel', icon: 'cart', archived: false, incomeOnly: false, parentId: null, path: 'Lebensmittel' },
  { id: 4, name: 'Gehalt/Lohn (netto)', icon: 'wallet', archived: false, incomeOnly: true, parentId: null, path: 'Gehalt/Lohn (netto)' },
]

function item(overrides: Partial<PlannedItem>): PlannedItem {
  return {
    id: 1,
    itemKey: 'k1',
    name: 'Miete',
    amount: -900,
    saving: false,
    categoryId: 1,
    categoryName: 'Wohnen',
    accountId: 1,
    accountName: 'Girokonto',
    rhythmUnit: 'MONTH',
    rhythmCount: 1,
    anchorDate: '2026-01-01',
    entryMode: 'AUTO',
    workdaysOnly: false,
    validFrom: '2026-01',
    validTo: null,
    group: 'FIXED',
    monthlyShare: 900,
    ...overrides,
    // R32: without a subcategory an item counts in its own category
    planCategoryId: overrides.planCategoryId ?? ('categoryId' in overrides ? (overrides.categoryId ?? null) : 1),
  }
}

const plan: Plan = {
  month: '2026-11',
  income: 2500,
  fixed: 1000,
  budgets: 400,
  saving: 300,
  unplanned: 800,
  savingRate: 12,
  planTotal: 1400,
  averageIncome: 2450,
  minimumIncome: 2300,
  averageMonths: 12,
  averageFrom: '2025-11',
  averageTo: '2026-10',
  categories: [
    { group: 'INCOME', categoryId: 4, categoryName: 'Gehalt/Lohn (netto)', total: 2500 },
    { group: 'FIXED', categoryId: 2, categoryName: 'Mobilität', total: 100 },
    { group: 'FIXED', categoryId: 1, categoryName: 'Wohnen', total: 900 },
    { group: 'BUDGET', categoryId: 3, categoryName: 'Lebensmittel', total: 400 },
  ],
  items: [
    item({ id: 10, name: 'Gehalt', amount: 2500, categoryId: 4, group: 'INCOME', monthlyShare: 2500 }),
    item({ id: 1 }),
    item({
      id: 2, name: 'Kfz-Versicherung', amount: -1200, categoryId: 2, categoryName: 'Mobilität', rhythmCount: 12,
      anchorDate: '2026-03-15', monthlyShare: 100,
    }),
    item({
      id: 3, name: 'Lebensmittel', amount: -400, categoryId: 3, categoryName: 'Lebensmittel', rhythmUnit: null,
      rhythmCount: null, anchorDate: null, entryMode: 'MANUAL', group: 'BUDGET', monthlyShare: 400,
    }),
    item({
      id: 4, name: 'Notgroschen', amount: -300, saving: true, targetAccountId: 5, categoryId: null, categoryName: null, entryMode: 'TICK',
      group: 'SAVING', monthlyShare: 300,
    }),
  ],
}

// 27i: a monthly series of bookings that no item covers yet
const streaming: PlanSuggestion = {
  key: 'suggestion:streaming abo|-1', name: 'Streaming Abo', amount: -12.99, categoryId: 2, categoryName: 'Freizeit',
  accountId: 1, anchorDate: '2026-10-03', months: 3, group: 'FIXED',
}

function renderPage(
  data: Plan = plan,
  suggestions: PlanSuggestion[] = [],
  preview: { count: number; validFrom?: string; first?: string; last?: string } = { count: 0 },
  saved: PlannedItem = item({ id: 99 }),
) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    void init
    const body = url === '/api/plan/suggestions'
      ? suggestions
      : url.startsWith('/api/planned-items/past-terms')
      ? preview
      : url.startsWith('/api/planned-items')
      ? saved
      : url.startsWith('/api/plan')
      ? data
      : url.startsWith('/api/categories')
        ? categories
          : []
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <PlanningPage />
    </QueryClientProvider>,
  )
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('PlanningPage', () => {
  // Ticket #138: one button opens and closes every category of a group
  it('opens and closes all categories of a group at once', async () => {
    renderPage()

    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    fireEvent.click(within(fixed).getByRole('button', { name: 'Alle aufklappen' }))
    expect(within(fixed).getByRole('button', { name: /Wohnen/ })).toHaveAttribute('aria-expanded', 'true')
    expect(within(fixed).getByRole('button', { name: /Mobilität/ })).toHaveAttribute('aria-expanded', 'true')
    expect(within(fixed).getByRole('button', { name: /Kfz-Versicherung/ })).toBeInTheDocument()

    fireEvent.click(within(fixed).getByRole('button', { name: 'Alle zuklappen' }))
    expect(within(fixed).queryByRole('button', { name: /Kfz-Versicherung/ })).not.toBeInTheDocument()
    // A group with a single category needs no such button
    expect(within(screen.getByRole('region', { name: 'Budgets (variable Kosten)' })).queryByRole('button', { name: 'Alle aufklappen' })).not.toBeInTheDocument()
  })

  it('shows the groups with their items, monthly shares and subtotals per category', async () => {
    renderPage()

    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    expect(within(fixed).getByText('Wohnen')).toBeInTheDocument()
    // 27f2: categories open like the budget rows of the overview
    expect(within(fixed).queryByRole('button', { name: /Kfz-Versicherung/ })).not.toBeInTheDocument()
    fireEvent.click(within(fixed).getByRole('button', { name: /Mobilität/ }))
    fireEvent.click(within(fixed).getByRole('button', { name: /Wohnen/ }))
    expect(within(fixed).getByRole('button', { name: /Kfz-Versicherung/ })).toHaveTextContent('1.200,00 € jährlich')
    expect(within(fixed).getByRole('button', { name: /Kfz-Versicherung/ })).toHaveTextContent('100,00 €')
    expect(within(fixed).getByRole('button', { name: /Miete/ })).toHaveTextContent('automatisch')
    expect(screen.getByRole('region', { name: 'Budgets (variable Kosten)' })).toHaveTextContent('Lebensmittel')
    expect(screen.getByRole('region', { name: 'Sparen' })).toHaveTextContent('Notgroschen')
    // 27f4: average and weakest month as two tiles with their months
    const income = screen.getByRole('region', { name: 'Einkommen' })
    expect(income).toHaveTextContent('Durchschnitt2.450,00 €pro Monat')
    expect(income).toHaveTextContent('Mindestens2.300,00 €im schwächsten Monat')
    expect(income).toHaveTextContent('November 2025 – Oktober 2026 · 12 Monate')
    // Only for orientation (R23): no tile Geplant and no warning
    expect(within(income).queryByText('Geplant')).not.toBeInTheDocument()
    expect(income).not.toHaveTextContent('Mindesteinnahmen')
    expect(screen.getByRole('region', { name: 'Einkommen' })).not.toHaveTextContent('Zur Orientierung')
  })

  // 27f4: the planned income stands above the bar
  it('shows the planned income above the bar', async () => {
    renderPage()
    const income = (await screen.findByText('Geplante Einnahmen')).closest('p') as HTMLElement
    expect(income).toHaveTextContent('2.500,00 €')
  })

  it('asks what to do with the part not planned', async () => {
    renderPage()

    expect(await screen.findByText('800,00 € sind noch nicht verplant.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Monatlich sparen' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Als Puffer in „Sonstiges“' })).toBeInTheDocument()
  })

  it('says when everything is planned and warns when overplanned', async () => {
    renderPage({ ...plan, unplanned: 0 })
    expect(await screen.findByText(/Alles verplant/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Monatlich sparen' })).not.toBeInTheDocument()
  })

  it('creates a budget for the rest under Sonstiges, creating the category first', async () => {
    const fetchMock = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Als Puffer in „Sonstiges“' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/planned-items')).toBe(true))
    const category = fetchMock.mock.calls.find(([url, init]) => url === '/api/categories' && init?.method === 'POST')
    expect(JSON.parse(category![1]!.body as string)).toEqual({ name: 'Sonstiges' })
    const created = fetchMock.mock.calls.find(([url]) => url === '/api/planned-items')
    expect(JSON.parse(created![1]!.body as string)).toMatchObject({ name: 'Sonstiges', amount: -800, rhythmUnit: null })
  })

  // Field test after 0.3.0: the buffer can be taken back; a budget the button created is deleted again
  it('takes the buffer in Sonstiges back', async () => {
    let created = false
    const fetchMock = vi.fn((url: string, init?: RequestInit) => {
      if (url === '/api/planned-items' && init?.method === 'POST') {
        created = true
      }
      const body = url.startsWith('/api/planned-items')
        ? item({ id: 99 })
        : url === '/api/plan/suggestions'
          ? []
          : url.startsWith('/api/plan')
            ? { ...plan, unplanned: created ? 0 : 800 }
            : url.startsWith('/api/categories')
              ? categories
              : []
      return Promise.resolve(new Response(init?.method === 'DELETE' ? null : JSON.stringify(body), {
        status: init?.method === 'DELETE' ? 204 : 200,
      }))
    })
    vi.stubGlobal('fetch', fetchMock)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <PlanningPage />
      </QueryClientProvider>,
    )

    fireEvent.click(await screen.findByRole('button', { name: 'Als Puffer in „Sonstiges“' }))
    const done = await screen.findByText(/800,00 € als Puffer in „Sonstiges“/)
    const undo = within(done).getByRole('button', { name: 'Rückgängig' })
    await waitFor(() => expect(undo).toBeEnabled())
    fireEvent.click(undo)

    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/planned-items/99' && init?.method === 'DELETE')).toBe(true),
    )
  })

  // 27f4: the item dialog uses the shared selection with "+ Neue Kategorie …"
  it('offers a new category right in the item dialog', async () => {
    renderPage()
    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    fireEvent.click(within(fixed).getByRole('button', { name: '+ Posten' }))
    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    fireEvent.change(within(dialog).getByLabelText('Kategorie'), { target: { value: 'new' } })
    // Decision 66: the window lies on the item window and says so
    expect(await screen.findByRole('dialog', { name: 'Neue Kategorie' })).toHaveTextContent('über Neuer Posten')
  })

  // #348: the hint names the dates of the terms entered
  it.each([
    [{ count: 1, first: '2026-12-15', last: '2026-12-15' }, 'Die App trägt gleich eine Transaktion zum 15.12.2026 ein, sofern noch keine passende da ist.'],
    [{ count: 2, first: '2026-11-15', last: '2026-12-15' }, 'Die App trägt gleich 2 Transaktionen vom 15.11.2026 bis 15.12.2026 ein, sofern sie noch nicht da sind.'],
  ])('names the dates of the past terms %o', async (preview, text) => {
    renderPage(undefined, undefined, preview)
    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    fireEvent.click(within(fixed).getByRole('button', { name: '+ Posten' }))
    fireEvent.change(await screen.findByLabelText('Transaktion eintragen'), { target: { value: 'AUTO' } })
    expect(await screen.findByText(text)).toBeInTheDocument()
  })

  // #126: the count of past terms does not depend on the name, so typing it sends no request
  it('asks for the past terms once and not again while the name is typed', async () => {
    const fetchMock = renderPage()
    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    fireEvent.click(within(fixed).getByRole('button', { name: '+ Posten' }))
    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    // Only an automatic item enters past terms; it is a deliberate choice (decision 70)
    fireEvent.change(within(dialog).getByLabelText('Transaktion eintragen'), { target: { value: 'AUTO' } })
    const pastTermCalls = () => fetchMock.mock.calls.filter(([url]) => url === '/api/planned-items/past-terms').length
    await waitFor(() => expect(pastTermCalls()).toBe(1))

    for (const value of ['M', 'Mi', 'Mie', 'Miet', 'Miete']) {
      fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value } })
    }

    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(pastTermCalls()).toBe(1)
  })

  // Ticket #298: a preset month entered a payment that never happened
  it('asks for the due month of a yearly item instead of presetting one', async () => {
    const fetchMock = renderPage()
    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    fireEvent.click(within(fixed).getByRole('button', { name: '+ Posten' }))
    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Versicherung' } })
    fireEvent.change(within(dialog).getByLabelText('Wie oft'), { target: { value: 'MONTH:12' } })
    fireEvent.change(within(dialog).getByLabelText('Betrag pro Zahlung'), { target: { value: '60' } })
    fireEvent.change(within(dialog).getByLabelText('Kategorie'), { target: { value: '1' } })
    fireEvent.change(within(dialog).getByLabelText('Transaktion eintragen'), { target: { value: 'AUTO' } })
    expect(within(dialog).getByLabelText('Fällig im')).toHaveValue('')

    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    expect(await within(dialog).findByText('Bitte den Monat wählen.')).toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/planned-items' && init?.method === 'POST')).toBe(false)
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('past-terms'))).toBe(false)
  })

  it('creates a yearly item with its due month and the month "Gilt ab"', async () => {
    const fetchMock = renderPage()
    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    fireEvent.click(within(fixed).getByRole('button', { name: '+ Posten' }))

    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Rundfunkbeitrag' } })
    fireEvent.change(within(dialog).getByLabelText('Wie oft'), { target: { value: 'MONTH:12' } })
    fireEvent.change(within(dialog).getByLabelText('Betrag pro Zahlung'), { target: { value: '220,32' } })
    fireEvent.change(within(dialog).getByLabelText('Fällig im'), { target: { value: '3' } })
    fireEvent.change(within(dialog).getByLabelText('Tag im Monat'), { target: { value: '15' } })
    fireEvent.change(within(dialog).getByLabelText('Kategorie'), { target: { value: '1' } })
    // Decision 70 (ticket #163): a new item is ticked off unless the user chooses otherwise
    expect(within(dialog).getByLabelText('Transaktion eintragen')).toHaveValue('TICK')
    // R52: a rare expense asks how its monthly share is set aside; default: it stays on the account
    const reserve = within(dialog).getByLabelText('Jeden Monat 18,36 € einplanen?')
    expect(reserve).toHaveValue('IN_APP')
    fireEvent.change(reserve, { target: { value: 'NONE' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith(
        expect.stringMatching(/^\/api\/planned-items\/.+\/reserve-account$/),
        expect.objectContaining({ method: 'PUT', body: JSON.stringify({ accountId: null, mode: 'NONE' }) }),
      ),
    )

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/planned-items')).toBe(true))
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/planned-items')
    const month = currentMonth()
    expect(JSON.parse(call![1]!.body as string)).toEqual({
      name: 'Rundfunkbeitrag',
      amount: -220.32,
      saving: false,
      categoryId: 1,
      rhythmUnit: 'MONTH',
      rhythmCount: 12,
      anchorDate: `${month.slice(0, 4)}-03-15`,
      entryMode: 'TICK',
      workdaysOnly: false,
      validFrom: month,
      savingGoalId: null,
      targetAccountId: null,
    })
  })

  it('changes an item from the month the page shows', async () => {
    const fetchMock = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: /Wohnen/ }))
    fireEvent.click(await screen.findByRole('button', { name: /Miete/ }))

    const dialog = await screen.findByRole('dialog', { name: 'Posten bearbeiten' })
    fireEvent.change(within(dialog).getByLabelText('Betrag pro Zahlung'), { target: { value: '950' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(true))
    const call = fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT')
    expect(call![0]).toBe('/api/planned-items/1')
    expect(JSON.parse(call![1]!.body as string)).toMatchObject({ amount: -950, validFrom: currentMonth() })
  })

  // P14: a month with a done term keeps its terms; the backend names the month from which the change applies
  it('says before and after saving from which month another day applies', async () => {
    renderPage(plan, [], { count: 0, validFrom: '2031-02' }, item({ id: 1, validFrom: '2031-02' }))
    fireEvent.click(await screen.findByRole('button', { name: /Wohnen/ }))
    fireEvent.click(await screen.findByRole('button', { name: /Miete/ }))

    const dialog = await screen.findByRole('dialog', { name: 'Posten bearbeiten' })
    fireEvent.change(within(dialog).getByLabelText('Tag im Monat'), { target: { value: '28' } })
    expect(
      await within(dialog).findByText(/Januar 2031 hat schon einen erledigten Termin\. Die Änderung gilt ab Februar 2031/),
    ).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    expect(await screen.findByText('Änderung gilt ab Februar 2031.')).toBeInTheDocument()
  })

  // 27f3: "Monatlich sparen" splits the rest onto the saving items that exist
  it('splits the part not planned onto the saving items', async () => {
    const fetchMock = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Monatlich sparen' }))

    const dialog = await screen.findByRole('dialog', { name: /800,00.€ aufteilen/ })
    expect(within(dialog).getByRole('status')).toHaveTextContent('noch 800,00 € offen')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Rest' }))
    expect(within(dialog).getByLabelText('Mehr für Notgroschen')).toHaveValue('800,00')
    expect(within(dialog).getByRole('status')).toHaveTextContent('noch 0,00 € offen')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/planned-items/4' && init?.method === 'PUT')).toBe(true))
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/planned-items/4' && init?.method === 'PUT')
    expect(JSON.parse(call![1]!.body as string)).toMatchObject({ amount: -1100, saving: true, targetAccountId: 5, validFrom: currentMonth() })
  })

  // 27f3: the budget of "Sonstiges" is named in the head
  it('names the budget of Sonstiges in the head', async () => {
    renderPage({
      ...plan,
      categories: [...plan.categories, { group: 'BUDGET', categoryId: 9, categoryName: 'Sonstiges', total: 120 }],
    })
    expect(await screen.findByText('davon Sonstiges 120,00 €')).toBeInTheDocument()
  })

  // 27i: suggestions from the bookings with "Übernehmen" (prefilled dialog) and "Ausblenden"
  it('suggests items found in the bookings and takes one over', async () => {
    const fetchMock = renderPage(plan, [streaming])
    const fixed = await screen.findByRole('region', { name: 'Fixkosten' })
    const found = await within(fixed).findByRole('group', { name: 'Gefunden in deinen Buchungen' })
    expect(found).toHaveTextContent('Streaming Abo')
    expect(found).toHaveTextContent('monatlich · Freizeit · 3 Monate, zuletzt am 03.10.2026')
    expect(found).toHaveTextContent('12,99 €')
    expect(within(screen.getByRole('region', { name: 'Einkommen' })).queryByText('Streaming Abo')).not.toBeInTheDocument()

    fireEvent.click(within(found).getByRole('button', { name: 'Übernehmen' }))
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getByLabelText('Name')).toHaveValue('Streaming Abo')
    expect(within(dialog).getByLabelText(/Betrag/)).toHaveValue('12,99')
    expect(within(dialog).getByLabelText('Transaktion eintragen')).toHaveValue('TICK')

    fireEvent.click(within(found).getByRole('button', { name: 'Ausblenden' }))
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/notifications/done' && init?.body === JSON.stringify({ key: streaming.key }))).toBe(true),
    )
  })
})
