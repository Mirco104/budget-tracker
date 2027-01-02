import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { currentMonth } from '../../format'
import { SavingPage } from './SavingPage'

const share = { assetId: 7, assetName: 'Welt-ETF', sri: 4, amount: 200, aboutUnits: 2.04 }
const run = { shares: [share], shortfall: null, transferred: null, inDepot: false, depotName: 'Depot A' }

const plan = {
  itemKey: 'k-1',
  name: 'Sparplan Welt',
  accountId: 1,
  accountName: 'Girokonto',
  rate: 250,
  monthly: 250,
  rhythmUnit: 'MONTH',
  rhythmCount: 1,
  anchorDate: '2026-10-02',
  split: [share],
  open: 50,
  depotAccountId: 3,
  depotName: 'Depot A',
  nextDate: '2027-01-02',
  changesFrom: null,
  next: null,
  startsFrom: null,
  until: null,
  runs: [
    { ...run, date: '2026-12-02', state: 'OPEN', transferred: 250, inDepot: true },
    { ...run, date: '2026-11-02', state: 'DONE' },
    { ...run, date: '2026-10-02', state: 'SKIPPED' },
    { ...run, date: '2026-09-02', state: 'OPEN', shortfall: 120 },
  ],
}

/** The Sparraten that stay on an account, as items of the plan. */
const cash = {
  itemKey: 'k-2', name: 'Tagesgeld', group: 'SAVING', accountId: 1, accountName: 'Girokonto', amount: 150, monthlyShare: 150,
  rhythmUnit: 'MONTH', rhythmCount: 1, anchorDate: '2026-10-05', validFrom: '2026-10',
}
const holiday = { ...cash, itemKey: 'k-3', name: 'Urlaub', amount: 60, monthlyShare: 60 }

/** How a savings plan of 400 goes on from January. */
const january = {
  from: '2027-01',
  name: 'Sparplan Welt',
  accountId: 1,
  accountName: 'Girokonto',
  rate: 400,
  rhythmUnit: 'MONTH',
  rhythmCount: 1,
  anchorDate: '2027-01-15',
  depotAccountId: 3,
  depotName: 'Depot A',
  split: [{ ...share, amount: 400 }],
  open: 0,
}

const flow = {
  rate: 460,
  plans: 250,
  accounts: 210,
  reserves: 40,
  planList: [{ itemKey: 'k-1', name: 'Sparplan Welt', monthly: 250, parts: [{ assetId: 7, name: 'Welt-ETF', monthly: 200 }], open: 50 }],
  accountList: [
    { itemKey: 'k-2', itemId: 2, name: 'Tagesgeld', monthly: 150, goalName: null, fromAccount: 'Girokonto', toAccount: 'Sparkonto A' },
    { itemKey: 'k-3', itemId: 3, name: 'Urlaub', monthly: 60, goalName: 'Sommer', fromAccount: 'Girokonto', toAccount: null },
  ],
  reserveList: [
    { itemKey: 'r-1', name: 'Kfz-Versicherung', amount: 480, monthly: 40, saved: 300, nextDue: '2027-05-01', rhythmUnit: 'MONTH', rhythmCount: 12 },
  ],
}

const accounts = [
  { id: 1, name: 'Girokonto', role: 'EVERYDAY', defaultAccount: true, archived: false },
  { id: 3, name: 'Depot A', role: 'DEPOT', defaultAccount: false, archived: false },
]

const asset = { id: 7, name: 'Welt-ETF', assetClass: 'ETF', sri: 4, depots: [], price: 98 }
const newAsset = { ...asset, id: 8, name: 'Anleihe-ETF', assetClass: 'BOND', sri: 2 }

const depotState = {
  accountId: 3, name: 'Depot A', cash: 120.5, stateDate: '2026-11-30', total: 5200, totalDate: '2026-11-30',
  holdings: [{ assetId: 7, name: 'Welt-ETF', assetClass: 'ETF', priceMode: 'MANUAL', units: 12.5, averagePrice: 81.712346, price: 98 }],
}

type Handler = (url: string, init?: RequestInit) => [number, unknown] | undefined

const due = { due: true, lastDate: '2026-11-30' }

function renderPage({ level = 'TRADES', states = { due: false, lastDate: null }, assets = [asset], plans = [plan], items = [cash, holiday], ownAccounts = accounts, later, handler }: {
  level?: 'TOTAL' | 'HOLDINGS' | 'TRADES'
  states?: { due: boolean; lastDate: string | null }
  assets?: unknown[]
  plans?: unknown[]
  items?: unknown[]
  ownAccounts?: unknown[]
  /** The items of every month after the current one; items when it is missing. */
  later?: unknown[]
  handler?: Handler
} = {}) {
  const known = [...assets]
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const own = handler?.(url, init)
    let [status, body]: [number, unknown] = own ?? [200, null]
    if (!own) {
      if (url === '/api/savings-plans/flow') body = flow
      else if (url.startsWith('/api/plan')) body = { items: later && !url.endsWith(`month=${currentMonth()}`) ? later : items }
      else if (url.startsWith('/api/savings-plans')) body = plans
      else if (url === '/api/bank-accounts') body = ownAccounts
      else if (url === '/api/auth/me') body = { id: 1, displayName: 'Person A', wealthLevel: level, wealthSetupDone: true }
      else if (url.startsWith('/api/depots/state')) body = { ...states, depots: [depotState] }
      else if (url === '/api/quote-sources') body = { crypto: false, securities: false }
      else if (url === '/api/assets' && init?.method === 'POST') {
        known.push(newAsset)
        ;[status, body] = [201, { position: newAsset }]
      } else if (url === '/api/assets') body = known
      else if (url === '/api/distribution') body = { amounts: [{ ...share, amount: 600, aboutUnits: 6.12 }], open: 400 }
    }
    return Promise.resolve(
      new Response(body === null ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }),
    )
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <SavingPage />
    </QueryClientProvider>,
  )
  const sent = (method: string, url: string) =>
    fetchMock.mock.calls.filter(([u, init]) => u === url && init?.method === method).map(([, init]) => JSON.parse(String(init?.body ?? 'null')) as unknown)
  return { sent }
}

/** Amounts and percents have a no-break space before the unit. */
const textOf = (element: Element | null | undefined) => element?.textContent.replace(/\u00a0/g, ' ')

const type = (element: HTMLElement, value: string) => fireEvent.change(element, { target: { value } })

beforeEach(() => localStorage.clear())
afterEach(() => vi.unstubAllGlobals())

describe('SavingPage', () => {
  it('shows what is invested and what is set aside', async () => {
    renderPage()

    expect(await screen.findByText('460,00 €')).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: /^Investieren\s*250,00\s€ im Monat$/ })).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: /^Auf Konten\s*210,00\s€ im Monat$/ })).toBeInTheDocument()
    // R106: reserves are not saved, and the goals stand on Konten
    expect(screen.getByText('40,00 € für Rücklagen eingeplant')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Konten ansehen' })).toHaveAttribute('href', '#/konten')
    expect(screen.getByRole('heading', { name: 'Sparplan Welt' })).toBeInTheDocument()
    expect(screen.getByText('250,00 € monatlich · Girokonto → Depot A')).toBeInTheDocument()
    expect(screen.getByText('offen')).toBeInTheDocument()
    expect(screen.getByText('Nächste Ausführung 02.01.2027')).toBeInTheDocument()
    expect(screen.getByText('Girokonto → Sparkonto A').closest('li')).toHaveTextContent('Tagesgeld')
  })

  it('lists what is open, oldest first, and remembers when it is folded', async () => {
    renderPage()

    const tasks = (await screen.findByRole('heading', { name: 'Noch offen 3' })).closest('details') as HTMLDetailsElement
    const rows = within(tasks).getAllByRole('listitem')
    expect(rows[0]).toHaveTextContent('Sparplan Welt vom 02.09.2026')
    // R69: the depot cash is not enough
    expect(rows[0]).toHaveTextContent('Im Depot fehlen 120,00 €')
    expect(rows[1]).toHaveTextContent('Sparplan Welt vom 02.12.2026✓ 250,00 € umgebucht → Kauf bestätigen')
    expect(rows[2]).toHaveTextContent('50,00 € sind keiner Anlage zugeteilt')
    expect(tasks.open).toBe(true)

    tasks.open = false
    fireEvent(tasks, new Event('toggle'))
    expect(JSON.parse(localStorage.getItem('budget.saving') ?? '{}')).toMatchObject({ tasksOpen: false })
  })

  it('confirms a run with the units of the statement', async () => {
    const { sent } = renderPage()

    fireEvent.click((await screen.findAllByRole('button', { name: 'Kauf bestätigen' }))[1])
    const dialog = screen.getByRole('dialog', { name: 'Sparplan Welt vom 02.12.2026' })
    // R65: the estimate is a hint, never a value
    expect(within(dialog).getByLabelText('Stück Welt-ETF')).toHaveValue('')
    expect(within(dialog).getByText('ca. 2,04')).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Kauf eintragen' }))
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Bitte die Stück von Welt-ETF eintragen')
    type(within(dialog).getByLabelText('Stück Welt-ETF'), '2,051')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Kauf eintragen' }))

    expect(await screen.findByText('Kauf eingetragen.')).toBeInTheDocument()
    expect(sent('POST', '/api/savings-plans/k-1/runs')).toEqual([
      { date: '2026-12-02', state: 'DONE', buys: [{ assetId: 7, units: 2.051 }] },
    ])
  })

  it('skips a run and opens a skipped one again', async () => {
    const { sent } = renderPage()

    fireEvent.click((await screen.findAllByRole('button', { name: 'Ausgesetzt' }))[1])
    expect(await screen.findByText('Ausgesetzt. Das Geld bleibt als Guthaben im Depot.')).toBeInTheDocument()
    expect(sent('POST', '/api/savings-plans/k-1/runs')).toEqual([{ date: '2026-12-02', state: 'SKIPPED', buys: [] }])

    fireEvent.click(screen.getByRole('button', { name: 'Ausgesetzt am 02.10.2026 rückgängig machen' }))
    await waitFor(() => expect(sent('DELETE', '/api/savings-plans/k-1/runs/2026-10-02')).toHaveLength(1))
  })

  it('remembers the view of the summary', async () => {
    renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Fluss' }))

    expect(screen.getByRole('button', { name: 'Fluss' })).toHaveAttribute('aria-pressed', 'true')
    expect(JSON.parse(localStorage.getItem('budget.saving') ?? '{}')).toMatchObject({ summary: 'flow' })
  })

  it('shows the saving of the month as a pie without the reserves', async () => {
    renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Kuchen' }))

    const ring = screen.getByRole('group', { name: 'Aufteilung Gespart' })
    // The same sum as in the heading
    expect(screen.getByText('460,00 €')).toHaveClass('w-saving-sum')
    expect(ring).toHaveTextContent('460 €')
    expect(within(ring).getAllByRole('button').map((b) => b.getAttribute('aria-label'))).toEqual([
      'Sparplan Welt 54,3 %', 'Tagesgeld 32,6 %', 'Urlaub · Sommer 13 %',
    ])
    expect(JSON.parse(localStorage.getItem('budget.saving') ?? '{}')).toMatchObject({ summary: 'pie' })
  })

  it('shows the evaluation of the split and what is in it already', async () => {
    renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    const dialog = screen.getByRole('dialog', { name: 'Sparplan ändern' })
    expect(await within(dialog).findByRole('option', { name: 'Welt-ETF · schon dabei' })).toBeDisabled()
    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '100')

    const evaluation = within(dialog).getByRole('region', { name: 'Auswertung' })
    expect(within(evaluation).getAllByRole('listitem').map(textOf)).toEqual(['ETF40 % 100,00 €', 'offen60 % 150,00 €'])
    expect(within(evaluation).getByRole('group', { name: 'Aufteilung Sparplan' })).toBeInTheDocument()
  })

  it('changes a savings plan and keeps its first term', async () => {
    const { sent } = renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    const dialog = screen.getByRole('dialog', { name: 'Sparplan ändern' })
    await within(dialog).findByLabelText('In Depot')
    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '250 Euro')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    // An unreadable amount does not take the asset out
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Bitte den Betrag von Welt-ETF eintragen')
    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '300')
    expect(within(dialog).getByText('50,00 € zu viel verteilt')).toBeInTheDocument()
    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '250')
    expect(within(dialog).getByText('Ganz verteilt')).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    expect(await screen.findByText('Sparplan gespeichert.')).toBeInTheDocument()
    expect(sent('PUT', '/api/savings-plans/k-1')).toEqual([
      {
        name: 'Sparplan Welt',
        amount: 250,
        rhythmUnit: 'MONTH',
        rhythmCount: 1,
        anchorDate: '2026-10-02',
        accountId: 1,
        depotAccountId: 3,
        shares: [{ assetId: 7, amount: 250 }],
      },
    ])
  })

  it('puts a savings plan back to setting aside', async () => {
    const { sent } = renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Nicht mehr investieren' }))

    expect(await screen.findByText('Die Sparrate wird nicht mehr investiert.')).toBeInTheDocument()
    expect(sent('DELETE', '/api/savings-plans/k-1')).toHaveLength(1)
  })

  it('puts it back to the savings account, and asks which one with several', async () => {
    const savings = { id: 4, name: 'Tagesgeld A', role: 'SAVINGS', defaultAccount: false, archived: false }
    const one = renderPage({ ownAccounts: [...accounts, savings] })
    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    await screen.findByLabelText('In Depot')
    fireEvent.click(screen.getByRole('button', { name: 'Nicht mehr investieren' }))
    await waitFor(() => expect(one.sent('DELETE', '/api/savings-plans/k-1?targetAccountId=4')).toHaveLength(1))
    cleanup()

    const several = renderPage({ ownAccounts: [...accounts, savings, { ...savings, id: 5, name: 'Festgeld' }] })
    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    await screen.findByLabelText('In Depot')
    const amount = (screen.getByLabelText('Betrag') as HTMLInputElement).value
    fireEvent.change(screen.getByLabelText('Betrag'), { target: { value: '999' } })
    fireEvent.click(screen.getByRole('button', { name: 'Nicht mehr investieren' }))
    expect(screen.getByLabelText('Betrag')).toHaveValue(amount)
    const question = screen.getByRole('group', { name: 'Nicht mehr investieren' })
    // It acts on the saved savings plan, so no other change can get lost while it asks
    expect(screen.getByLabelText('Name')).toBeDisabled()
    expect(screen.getByLabelText('In Depot')).toBeDisabled()
    fireEvent.click(within(question).getByRole('button', { name: 'Zurück' }))
    expect(screen.getByLabelText('Name')).toBeEnabled()
    fireEvent.click(screen.getByRole('button', { name: 'Nicht mehr investieren' }))
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '5' } })
    fireEvent.click(screen.getByRole('button', { name: 'Nicht mehr investieren' }))
    await waitFor(() => expect(several.sent('DELETE', '/api/savings-plans/k-1?targetAccountId=5')).toHaveLength(1))
  })

  it('shows a savings plan that starts later', async () => {
    renderPage({ plans: [{ ...plan, startsFrom: '2027-01', runs: [] }] })

    expect(await screen.findByText('ab Januar 2027')).toBeInTheDocument()
    expect(screen.queryByText('Noch kein Sparplan')).not.toBeInTheDocument()
  })

  it('offers the Sparraten on accounts first and then a new one', async () => {
    const { sent } = renderPage()

    await screen.findByText('Girokonto → nicht in der App · Sommer')
    fireEvent.click(screen.getByRole('button', { name: '+ Sparplan' }))
    const dialog = await screen.findByRole('dialog', { name: 'Sparplan anlegen' })
    expect(within(dialog).getAllByRole('radio').map((r) => textOf(r.closest('label')))).toEqual([
      'Tagesgeldschon im Plan150,00 €',
      'Urlaubschon im Plan60,00 €',
      'Neue Sparratekommt zum Plan dazu',
    ])
    // R80: with more than one Sparrate none is chosen, and the dialog starts at the choice
    expect(within(dialog).getAllByRole('radio')[0]).toHaveFocus()
    within(dialog).getAllByRole('radio').forEach((r) => expect(r).not.toBeChecked())
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Bitte eine Sparrate wählen.')
    fireEvent.click(within(dialog).getByRole('radio', { name: /^Tagesgeld/ }))
    expect(within(dialog).queryByRole('alert')).not.toBeInTheDocument()
    expect(within(dialog).getByLabelText('Name')).toHaveValue('Tagesgeld')
    await within(dialog).findByLabelText('In Depot')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('POST', '/api/savings-plans')).toHaveLength(1))
    expect(sent('POST', '/api/savings-plans')[0]).toMatchObject({
      itemKey: 'k-2',
      name: 'Tagesgeld',
      anchorDate: '2026-10-05',
      depotAccountId: 3,
      shares: [],
    })
  })

  it('offers the Sparraten of this month, none of the next one and none that is invested later (R80, #358)', async () => {
    const next = { ...holiday, amount: 80, monthlyShare: 80, validFrom: '2099-01' }
    renderPage({
      plans: [{ ...plan, itemKey: 'k-2', startsFrom: '2027-01', runs: [] }],
      items: [cash, holiday],
      later: [cash, next, { ...next, itemKey: 'k-9', name: 'Erst später' }],
    })

    fireEvent.click(await screen.findByRole('button', { name: '+ Sparplan' }))
    const dialog = await screen.findByRole('dialog', { name: 'Sparplan anlegen' })
    expect(within(dialog).getAllByRole('radio').map((r) => textOf(r.closest('label')))).toEqual([
      'Urlaubschon im Plan60,00 €',
      'Neue Sparratekommt zum Plan dazu',
    ])
    expect(within(dialog).getByRole('radio', { name: /^Urlaub/ })).toBeChecked()
    // What changes already next month says from when a change counts
    type(within(dialog).getByLabelText('Betrag'), '70')
    expect(within(dialog).getByText('Gilt ab Januar 2099')).toBeInTheDocument()
  })

  it('creates an asset inside the savings plan when there is none', async () => {
    const { sent } = renderPage({ assets: [], plans: [] })

    await screen.findByText('Girokonto → nicht in der App · Sommer')
    await screen.findByText('Noch kein Sparplan')
    fireEvent.click(screen.getByRole('button', { name: '+ Sparplan' }))
    const dialog = await screen.findByRole('dialog', { name: 'Sparplan anlegen' })
    fireEvent.click(within(dialog).getByRole('radio', { name: /^Tagesgeld/ }))
    const form = await within(dialog).findByRole('group', { name: 'Neue Anlage' })
    type(within(form).getByLabelText('Name'), 'Anleihe-ETF')
    // What is typed into the form is not lost
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Bitte zuerst die neue Anlage anlegen.')
    fireEvent.click(within(form).getByRole('button', { name: 'Anlage anlegen' }))

    // It takes the open rest of the rate
    await waitFor(() => expect(within(dialog).getByLabelText('Betrag Anleihe-ETF')).toHaveValue('150,00'))
    expect(sent('POST', '/api/assets')).toHaveLength(1)
    expect(within(dialog).getByLabelText('Betrag Anleihe-ETF')).toHaveFocus()
    expect(within(dialog).queryByRole('alert')).not.toBeInTheDocument()
  })
})

describe('from when a change counts (R80)', () => {
  it('says so once something else than the split or the name has changed', async () => {
    renderPage({ plans: [{ ...plan, changesFrom: '2027-01' }] })

    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    const dialog = screen.getByRole('dialog', { name: 'Sparplan ändern' })
    await within(dialog).findByLabelText('In Depot')
    type(within(dialog).getByLabelText('Name'), 'Anders')
    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '250')
    expect(within(dialog).queryByText(/^Gilt ab/)).not.toBeInTheDocument()
    type(within(dialog).getByLabelText('Tag im Monat'), '28')
    expect(within(dialog).getByText('Gilt ab Januar 2027')).toBeInTheDocument()
    type(within(dialog).getByLabelText('Tag im Monat'), '2')
    expect(within(dialog).queryByText(/^Gilt ab/)).not.toBeInTheDocument()
    type(within(dialog).getByLabelText('Betrag'), '300')
    expect(within(dialog).getByText('Gilt ab Januar 2027')).toBeInTheDocument()
  })

  it('shows what waits for the next month and changes that', async () => {
    renderPage({ plans: [{ ...plan, changesFrom: '2027-01', next: january }] })

    expect(textOf(await screen.findByText(/^ab Januar 2027/))).toBe('ab Januar 2027 400,00 € monatlich · am 15.')
    // From January on nothing is open
    expect(screen.queryByText(/keiner Anlage zugeteilt/)).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Sparplan Welt ändern' }))
    const dialog = screen.getByRole('dialog', { name: 'Sparplan ändern' })
    await within(dialog).findByLabelText('In Depot')
    expect(within(dialog).getByLabelText('Betrag')).toHaveValue('400,00')
    expect(within(dialog).getByLabelText('Tag im Monat')).toHaveValue('15')
    expect(within(dialog).getByLabelText('Betrag Welt-ETF')).toHaveValue('400,00')
    expect(within(dialog).getByText('Gilt ab Januar 2027')).toBeInTheDocument()
  })

  it('has the only Sparrate chosen already', async () => {
    renderPage({ items: [holiday] })

    await screen.findByText('Girokonto → nicht in der App · Sommer')
    fireEvent.click(await screen.findByRole('button', { name: '+ Sparplan' }))
    const dialog = await screen.findByRole('dialog', { name: 'Sparplan anlegen' })
    expect(within(dialog).getAllByRole('radio')).toHaveLength(2)
    expect(within(dialog).getByRole('radio', { name: /^Urlaub/ })).toBeChecked()
  })

  it('names the last month of a savings plan that ends', async () => {
    renderPage({ plans: [{ ...plan, changesFrom: '2027-01', until: '2026-12' }] })

    expect(await screen.findByText('bis Dezember 2026')).toBeInTheDocument()
    expect(screen.queryByText(/keiner Anlage zugeteilt/)).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Sparplan Welt ändern' }))
    expect(screen.queryByRole('button', { name: 'Nicht mehr investieren' })).not.toBeInTheDocument()
  })
})

describe('with Gesamtwert (R83)', () => {
  it('has neither assets nor purchases, and a savings plan ends in its depot', async () => {
    const width = vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(800)
    renderPage({ level: 'TOTAL', states: due })

    expect(await screen.findByText(/^Gesamtwert im /)).toBeInTheDocument()
    expect(screen.getByText('zuletzt am 30.11.2026')).toBeInTheDocument()
    expect(screen.getByText('Noch offen').parentElement).toHaveTextContent('1')
    const card = (await screen.findByRole('heading', { name: 'Sparplan Welt' })).closest('article, section, .card') as HTMLElement
    expect(card).not.toHaveTextContent('Welt-ETF')
    expect(card).not.toHaveTextContent('offen')
    expect(screen.queryByRole('button', { name: 'Einmalanlage planen' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Bestätigen' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Fluss' }))
    const chart = await screen.findByRole('img', { name: /^Fluss der Sparraten/ })
    expect(textOf(chart)).toContain('Depot A250,00 €')
    expect(chart).not.toHaveTextContent('Welt-ETF')
    width.mockRestore()
  })

  it('saves one value per depot', async () => {
    const { sent } = renderPage({ level: 'TOTAL', states: due })
    fireEvent.click(await screen.findByRole('button', { name: 'Gesamtwert eintragen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Gesamtwert eintragen' })
    const value = await within(dialog).findByLabelText('Gesamtwert mit Guthaben Depot A')
    expect(value).toHaveValue('5.200,00')

    type(value, '')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Bitte den Gesamtwert von Depot A eintragen')
    expect(value).toHaveFocus()
    type(value, '5.300,5')
    type(within(dialog).getByLabelText('Stand vom'), '2026-12-20')
    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Speichern' })).toBeEnabled())
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('PUT', '/api/depots/state/totals')).toEqual([{ date: '2026-12-20', depots: [{ accountId: 3, total: 5300.5 }] }]))
    expect(await screen.findByText('Gesamtwert gespeichert.')).toBeInTheDocument()
  })

  it('changes a savings plan without touching its split', async () => {
    const { sent } = renderPage({ level: 'TOTAL' })
    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan Welt ändern' }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).queryByText('Aufteilung')).not.toBeInTheDocument()
    type(within(dialog).getByLabelText(/Betrag/), '300')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('PUT', '/api/savings-plans/k-1')).toEqual([expect.objectContaining({ amount: 300, shares: null })]))
  })
})

describe('with Bestand (R74, R78)', () => {
  it('asks for the holdings of the month and the open rest, not for purchases', async () => {
    renderPage({ level: 'HOLDINGS', states: due })

    expect(await screen.findByText(/^Bestand im /)).toBeInTheDocument()
    expect(await screen.findByText(/keiner Anlage zugeteilt/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Bestätigen' })).not.toBeInTheDocument()
  })

  it('saves units, prices and cash; what nobody touched stays exact', async () => {
    const { sent } = renderPage({ level: 'HOLDINGS', assets: [asset, newAsset] })
    // Not due, so the way in is next to the heading
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand eintragen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Bestand eintragen' })
    const units = await within(dialog).findByLabelText('Stück Welt-ETF')
    expect(units).toHaveValue('12,5')
    expect(within(dialog).getByLabelText('Ø Kaufkurs Welt-ETF')).toHaveValue('81,7123')
    expect(within(dialog).getByLabelText('Guthaben Depot A')).toHaveValue('120,50')

    type(units, '14')
    const add = within(dialog).getByLabelText('Anlage in Depot A hinzufügen')
    await within(add).findByRole('option', { name: 'Anleihe-ETF' })
    type(add, '8')
    type(await within(dialog).findByLabelText('Stück Anleihe-ETF'), '3')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Bitte den Ø Kaufkurs von Anleihe-ETF in Depot A eintragen')
    type(within(dialog).getByLabelText('Ø Kaufkurs Anleihe-ETF'), '50')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('PUT', '/api/depots/state/holdings')).toHaveLength(1))
    expect(sent('PUT', '/api/depots/state/holdings')[0]).toMatchObject({
      depots: [{
        accountId: 3,
        cash: 120.5,
        holdings: [
          { assetId: 7, units: 14, averagePrice: 81.712346, price: 98 },
          { assetId: 8, units: 3, averagePrice: 50, price: 98 },
        ],
      }],
    })
    expect(sent('PUT', '/api/depots/state/holdings')[0]).not.toHaveProperty('level')
  })

  it('keeps the input after an error of the server', async () => {
    renderPage({ level: 'HOLDINGS', handler: (url) => (url === '/api/depots/state/holdings' ? [400, { status: 400, detail: 'Der Tag liegt in der Zukunft.' }] : undefined) })
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand eintragen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Bestand eintragen' })
    type(await within(dialog).findByLabelText('Stück Welt-ETF'), '20')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    expect(await within(dialog).findByText('Der Tag liegt in der Zukunft.')).toBeInTheDocument()
    expect(within(dialog).getByLabelText('Stück Welt-ETF')).toHaveValue('20')
  })
})

describe('the state of the chosen day (R74, R75)', () => {
  const holding = depotState.holdings[0]
  const early = { ...depotState, cash: 20, total: 900, holdings: [{ ...holding, units: 5, averagePrice: 70, price: 90 }] }
  const answer = (depots: unknown[]) => [200, { ...due, depots }] as [number, unknown]
  const onDay: Handler = (url) => (url === '/api/depots/state?date=2026-12-01' ? answer([early]) : undefined)

  it('follows the date in every field nobody has changed', async () => {
    const { sent } = renderPage({ level: 'HOLDINGS', handler: onDay })
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand eintragen' }))
    const dialog = await screen.findByRole('dialog')
    type(await within(dialog).findByLabelText('Ø Kaufkurs Welt-ETF'), '71')
    type(within(dialog).getByLabelText('Stand vom'), '2026-12-01')

    // Not while the day loads
    expect(within(dialog).getByRole('button', { name: 'Speichern' })).toBeDisabled()
    await waitFor(() => expect(within(dialog).getByLabelText('Stück Welt-ETF')).toHaveValue('5'))
    expect(within(dialog).getByLabelText('Guthaben Depot A')).toHaveValue('20,00')
    expect(within(dialog).getByLabelText('Ø Kaufkurs Welt-ETF')).toHaveValue('71')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() =>
      expect(sent('PUT', '/api/depots/state/holdings')).toEqual([
        { date: '2026-12-01', depots: [{ accountId: 3, cash: 20, holdings: [{ assetId: 7, units: 5, averagePrice: 71, price: 90 }] }] },
      ]),
    )
  })

  it('keeps what was typed for an asset the depot did not have on that day', async () => {
    renderPage({ level: 'HOLDINGS', handler: (url) => (url === '/api/depots/state?date=2026-12-01' ? answer([{ ...early, holdings: [] }]) : undefined) })
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand eintragen' }))
    const dialog = await screen.findByRole('dialog')
    type(await within(dialog).findByLabelText('Stück Welt-ETF'), '3')
    type(within(dialog).getByLabelText('Stand vom'), '2026-12-01')

    await waitFor(() => expect(within(dialog).getByLabelText('Guthaben Depot A')).toHaveValue('20,00'))
    expect(within(dialog).getByLabelText('Stück Welt-ETF')).toHaveValue('3')
    expect(within(dialog).getByLabelText('Ø Kaufkurs Welt-ETF')).toHaveValue('')
  })

  it('leaves out a depot without a value on an earlier day', async () => {
    const other = { ...early, accountId: 4, name: 'Depot B', total: null }
    const { sent } = renderPage({ level: 'TOTAL', states: due, handler: (url) => (url === '/api/depots/state?date=2026-12-01' ? answer([early, other]) : undefined) })
    fireEvent.click(await screen.findByRole('button', { name: 'Gesamtwert eintragen' }))
    const dialog = await screen.findByRole('dialog')
    await within(dialog).findByLabelText('Gesamtwert mit Guthaben Depot A')
    type(within(dialog).getByLabelText('Stand vom'), '2026-12-01')
    expect(await within(dialog).findByLabelText('Gesamtwert mit Guthaben Depot B')).toHaveValue('')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('PUT', '/api/depots/state/totals')).toEqual([{ date: '2026-12-01', depots: [{ accountId: 3, total: 900 }] }]))
  })

  it('confirms the shown value for today and leaves out a depot without one', async () => {
    const other = { ...depotState, accountId: 4, name: 'Depot B', total: null, totalDate: null }
    const { sent } = renderPage({
      level: 'TOTAL',
      states: due,
      handler: (url, init) => (url.startsWith('/api/depots/state') && !init?.method ? answer([depotState, other]) : undefined),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Gesamtwert eintragen' }))
    const dialog = await screen.findByRole('dialog')
    expect(await within(dialog).findByLabelText('Gesamtwert mit Guthaben Depot B')).toHaveValue('')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('PUT', '/api/depots/state/totals')).toEqual([expect.objectContaining({ depots: [{ accountId: 3, total: 5200 }] })]))
  })

  it('has one price for an asset in two depots', async () => {
    const { sent } = renderPage({
      level: 'HOLDINGS',
      handler: (url, init) => (url.startsWith('/api/depots/state') && !init?.method ? answer([depotState, { ...depotState, accountId: 4, name: 'Depot B' }]) : undefined),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand eintragen' }))
    const dialog = await screen.findByRole('dialog')
    const prices = await within(dialog).findAllByLabelText('Aktueller Kurs Welt-ETF (optional)')
    type(prices[0], '110')
    expect(prices[1]).toHaveValue('110')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent('PUT', '/api/depots/state/holdings')).toHaveLength(1))
    const { depots } = sent('PUT', '/api/depots/state/holdings')[0] as { depots: { holdings: { price: number }[] }[] }
    expect(depots.map((d) => d.holdings[0].price)).toEqual([110, 110])
  })

  it('refuses a decimal point and leads to the field, also after an error of the server', async () => {
    const { sent } = renderPage({
      level: 'HOLDINGS',
      handler: (url) =>
        url === '/api/depots/state/holdings'
          ? [400, { status: 400, errors: [{ field: 'depots[0].holdings[0].averagePrice', message: 'Der Kaufkurs hat höchstens 12 Nachkommastellen.' }] }]
          : undefined,
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand eintragen' }))
    const dialog = await screen.findByRole('dialog')
    const units = await within(dialog).findByLabelText('Stück Welt-ETF')
    type(units, '13.5')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Bitte die Stück von Welt-ETF in Depot A eintragen')
    expect(units).toHaveFocus()
    expect(sent('PUT', '/api/depots/state/holdings')).toHaveLength(0)

    type(units, '13,5')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    expect(await within(dialog).findByText('Depot A, Welt-ETF: Der Kaufkurs hat höchstens 12 Nachkommastellen.')).toBeInTheDocument()
    expect(within(dialog).getByLabelText('Ø Kaufkurs Welt-ETF')).toHaveFocus()
  })
})

describe('the last terms below Käufe (R83)', () => {
  it.each(['TOTAL', 'HOLDINGS'] as const)('shows them with %s and undoes a skipped one', async (level) => {
    const run = { shares: [], shortfall: null, inDepot: true, depotName: 'Depot A' }
    const { sent } = renderPage({
      level,
      plans: [{ ...plan, runs: [
        { ...run, date: '2026-12-02', state: 'OPEN', transferred: 250 },
        { ...run, date: '2026-11-02', state: 'SKIPPED', transferred: null },
      ] }],
    })
    expect(await screen.findByText(/02\.12\. umgebucht/)).toBeInTheDocument()
    expect(screen.getByText(/02\.11\. ausgesetzt/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Bestätigen' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Ausgesetzt am 02.11.2026 rückgängig machen' }))
    await waitFor(() => expect(sent('DELETE', '/api/savings-plans/k-1/runs/2026-11-02')).toHaveLength(1))
  })
})

describe('Bestand abgleichen (R77)', () => {
  it('shows how far the units and the cash are from what is recorded', async () => {
    const { sent } = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand abgleichen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Bestand abgleichen' })
    type(await within(dialog).findByLabelText('Stück Welt-ETF'), '14,5')
    type(within(dialog).getByLabelText('Guthaben Depot A'), '100')

    expect(within(dialog).getByText('+2 Stück')).toBeInTheDocument()
    expect(within(dialog).getByText(/^−20,50/)).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand übernehmen' }))

    await waitFor(() =>
      expect(sent('PUT', '/api/depots/state/reconcile')).toEqual([{ depots: [{ accountId: 3, cash: 100, holdings: [{ assetId: 7, units: 14.5 }] }] }]),
    )
  })
})

describe('a double click', () => {
  it('saves a purchase, a skip and a savings plan once', async () => {
    const { sent } = renderPage()

    fireEvent.click((await screen.findAllByRole('button', { name: 'Kauf bestätigen' }))[1])
    type(screen.getByLabelText('Stück Welt-ETF'), '2')
    const buy = screen.getByRole('button', { name: 'Kauf eintragen' })
    // Both before React has drawn anything
    act(() => {
      buy.click()
      buy.click()
    })
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(sent('POST', '/api/savings-plans/k-1/runs')).toHaveLength(1)

    const skip = screen.getAllByRole('button', { name: 'Ausgesetzt' })[0]
    act(() => {
      skip.click()
      skip.click()
    })
    expect(await screen.findByText('Ausgesetzt.')).toBeInTheDocument()
    expect(sent('POST', '/api/savings-plans/k-1/runs')).toHaveLength(2)

    fireEvent.click(screen.getByRole('button', { name: 'Sparplan Welt ändern' }))
    await screen.findByLabelText('In Depot')
    const save = screen.getByRole('button', { name: 'Speichern' })
    act(() => {
      save.click()
      save.click()
    })
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(sent('PUT', '/api/savings-plans/k-1')).toHaveLength(1)
  })
})

describe('Einmalanlage', () => {
  async function plan600(sentBuys: Handler) {
    const page = renderPage({ handler: sentBuys })
    fireEvent.click(await screen.findByRole('button', { name: 'Einmalanlage planen' }))
    const dialog = screen.getByRole('dialog', { name: 'Einmalanlage planen' })
    await within(dialog).findByRole('option', { name: 'Welt-ETF' })
    type(within(dialog).getByLabelText('Betrag'), '1000')
    type(within(dialog).getByLabelText('Anlage hinzufügen'), '7')
    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '600')
    return { ...page, dialog }
  }

  it('evaluates while typing and keeps the input on "Zurück" and after an error', async () => {
    let fail = true
    const { sent, dialog } = await plan600((url) => {
      if (url !== '/api/distribution/buys') return undefined
      return fail ? [400, { status: 400, detail: 'Das Depot ist archiviert.' }] : [204, null]
    })
    const evaluation = within(dialog).getByRole('region', { name: 'Auswertung' })
    expect(within(evaluation).getAllByRole('listitem').map(textOf)).toEqual(['ETF60 % 600,00 €', 'offen40 % 400,00 €'])
    fireEvent.click(within(evaluation).getByRole('button', { name: 'Risiko' }))
    expect(within(evaluation).getAllByRole('listitem')[0]).toHaveTextContent('SRI 4')
    expect(await within(dialog).findByText('ca. 6,12 Stück')).toBeInTheDocument()

    fireEvent.click(within(dialog).getByRole('button', { name: 'Weiter zum Kauf' }))
    let units = screen.getByRole('dialog', { name: 'Einmalanlage eintragen' })
    expect(within(units).getByText('Aus der Abrechnung · bezahlt aus Depot A')).toBeInTheDocument()
    type(within(units).getByLabelText('Stück Welt-ETF'), '6,1')
    fireEvent.click(within(units).getByRole('button', { name: 'Zurück' }))
    const back = screen.getByRole('dialog', { name: 'Einmalanlage planen' })
    expect(within(back).getByLabelText('Betrag')).toHaveValue('1000')
    expect(within(back).getByLabelText('Betrag Welt-ETF')).toHaveValue('600')

    fireEvent.click(within(back).getByRole('button', { name: 'Weiter zum Kauf' }))
    units = screen.getByRole('dialog', { name: 'Einmalanlage eintragen' })
    expect(within(units).getByLabelText('Stück Welt-ETF')).toHaveValue('6,1')
    fireEvent.click(within(units).getByRole('button', { name: 'Kauf eintragen' }))
    expect(await within(units).findByRole('alert')).toHaveTextContent('Das Depot ist archiviert.')
    expect(within(units).getByLabelText('Stück Welt-ETF')).toHaveValue('6,1')

    fail = false
    const buy = within(units).getByRole('button', { name: 'Kauf eintragen' })
    act(() => {
      buy.click()
      buy.click()
    })
    expect(await screen.findByText('Kauf eingetragen.')).toBeInTheDocument()
    expect(sent('POST', '/api/distribution/buys')).toHaveLength(2)
    expect(sent('POST', '/api/distribution/buys')[1]).toEqual({ depotAccountId: 3, buys: [{ assetId: 7, amount: 600, units: 6.1 }] })
  })

  it('does not go on with more than the amount', async () => {
    const { dialog } = await plan600(() => undefined)

    type(within(dialog).getByLabelText('Betrag Welt-ETF'), '1200')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Weiter zum Kauf' }))

    expect(within(dialog).getByRole('alert')).toHaveTextContent('Es ist mehr verteilt als der Betrag.')
  })
})
