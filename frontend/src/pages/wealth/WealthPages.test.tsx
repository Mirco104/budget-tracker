import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AllocationData, Position, Wealth } from '../../api/wealth'
import { todayIso } from '../../format'
import { AssetEditDialog } from '../../components/wealth/AssetDialog'
import { Ring } from '../../components/wealth/WealthUi'
import { DepotsPage } from './DepotsPage'
import { WealthOverviewPage } from './WealthOverviewPage'

// Fictional wealth, shaped like the backend responses (section 28).
const etf: Position = {
  id: 7, name: 'Welt-ETF', isin: 'IE00B4L5Y983', symbol: null, assetClass: 'ETF', sri: 4, kidSri: 4,
  sriSource: 'KID', priceMode: 'MANUAL', depotAccountId: 3, depotName: 'Depot A', units: 10, cost: 1000,
  averagePrice: 100, price: 120, priceDate: '2026-12-14', value: 1200, priceMissing: false, performance: 200,
  returnRate: 20, realized: 0, income: 0, depots: [{ depotAccountId: 3, depotName: 'Depot A', units: 10 }],
}

const wealth: Wealth = {
  date: '2026-12-16', netWorth: 51700, accounts: 500, depots: 1200, realAssets: 200000, debts: 150000,
  depotsCost: 1000, depotsPerformance: 200, depotsReturnRate: 20, depotsIncome: 0,
  accountList: [
    { id: 1, name: 'Girokonto', role: 'EVERYDAY', balance: 500 },
    { id: 3, name: 'Depot A', role: 'DEPOT', balance: 0 },
  ],
  depotList: [
    { accountId: 3, name: 'Depot A', cash: 0, value: 1200, cost: 1000, performance: 200, returnRate: 20,
      priceMissing: false, income: 0, positions: [{ position: etf, share: 100 }], whole: false },
  ],
  realAssetList: [
    { id: 11, kind: 'REAL', name: 'Wohnung', itemClass: 'PROPERTY', linkedItemId: null, linkedItemName: null,
      value: 200000, valueDate: '2026-12-01', values: [{ id: 21, date: '2026-12-01', amount: 200000 }] },
  ],
  debtList: [
    { id: 12, kind: 'DEBT', name: 'Kredit', itemClass: 'LOAN', linkedItemId: 11, linkedItemName: 'Wohnung',
      value: 150000, valueDate: '2026-12-01', values: [{ id: 22, date: '2026-12-01', amount: 150000 }] },
  ],
}

const accounts = [
  { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true, role: 'EVERYDAY' },
  { id: 3, name: 'Depot A', iban: null, defaultAccount: false, archived: false, used: true, role: 'DEPOT' },
]

let allocation: AllocationData = {
  by: 'CLASS',
  total: 1000,
  excluded: ['R:3'],
  hasDebts: true,
  notIncluded: [{ key: 'K:4', label: 'Konto B', value: -120.5 }],
  sold: [{ key: 'A:9', label: 'Verkaufte Aktie', date: '2026-04-15' }],
  groups: [
    { key: 'C:ETF', label: 'ETF', value: 1000, share: 100, selected: true,
      items: [{ key: 'A:7', label: 'Welt-ETF', value: 1000, share: 100, selected: true, role: null }] },
    { key: 'K', label: 'Konten', value: 0, share: 0, selected: true,
      items: [
        { key: 'K:1', label: 'Girokonto', value: 0, share: null, selected: true, role: 'EVERYDAY' },
        { key: 'K:4', label: 'Konto B', value: -120.5, share: null, selected: true, role: 'EVERYDAY' },
        { key: 'K:3', label: 'Depot A', value: 0, share: null, selected: true, role: 'DEPOT' },
      ] },
    { key: 'I:PROPERTY', label: 'Immobilie', value: 200000, share: null, selected: false,
      items: [{ key: 'R:3', label: 'Wohnung', value: 200000, share: null, selected: false, role: null }] },
  ],
}

let history: Record<string, unknown> = {
  period: 'Y1',
  subtractDebts: false,
  points: [
    { date: '2025-12-16', value: 900, paidIn: 1000 },
    { date: '2026-12-16', value: 1200, paidIn: 1000 },
  ],
  performance: 200,
  returnRate: 20,
  perYear: 20,
}

// Decision 126: a fictional quote source for the automatic prices; off unless a test turns it on
let quoteSources: unknown = null
let assetQuotes: unknown[] = [{ date: '2026-12-14', price: 120, history: null }]
let lookupFound = true
let level = 'TRADES'
/** What the search in OpenFIGI answers (R108): the assets by typed text, else none. */
const found = { name: 'ANLAGE A', assetClass: 'STOCK' }
let assetSearch: 'on' | 'off' | 'down' = 'on'

function renderWith(ui: React.ReactElement, data: Wealth = wealth) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const method = init?.method ?? 'GET'
    if (url.startsWith('/api/quotes/lookup') && !lookupFound) {
      return Promise.resolve(new Response(JSON.stringify({ status: 404, detail: 'Kein Kurs gefunden.' }), { status: 404 }))
    }
    if (url === '/api/assets' && method === 'POST') {
      return Promise.resolve(new Response(JSON.stringify({ position: etf, prices: [], quotes: [], trades: [] }), { status: 201 }))
    }
    if (url.startsWith('/api/identifiers/search')) {
      const hits = url.endsWith('?code=A0RPWH')
        ? [{ ...found, code: 'A0RPWH' }]
        : url.endsWith('?name=Anlage')
          ? [{ ...found, code: 'AAA' }, { name: 'ANLAGE B', assetClass: 'FUND', code: 'BBB' }]
          : []
      return Promise.resolve(
        assetSearch === 'off'
          ? new Response(null, { status: 204 })
          : assetSearch === 'down'
            ? new Response(JSON.stringify({ status: 503, detail: 'Die Suche ist gerade nicht möglich.' }), { status: 503 })
            : new Response(JSON.stringify(hits), { status: 200 }),
      )
    }
    const body = url === '/api/quote-sources'
      ? quoteSources
      : url.startsWith('/api/quotes/search')
        ? [{ key: 'FAKE:coin-a', name: 'Coin A', symbol: 'COINA', price: 50 }]
        : url.startsWith('/api/quotes/lookup')
          ? { source: 'Testquelle', price: 50, date: todayIso() }
          : url === '/api/auth/me'
      ? { id: 1, displayName: 'Person A', wealthLevel: level, wealthSetupDone: true }
          : url === '/api/wealth'
      ? data
      : url.startsWith('/api/wealth/allocation') || url === '/api/settings/allocation'
        ? allocation
        : url.startsWith('/api/wealth/history')
          ? history
      : url === '/api/bank-accounts'
        ? accounts
        : url === '/api/assets/7'
          ? { position: etf, prices: [{ id: 1, date: '2026-12-14', price: 120 }], quotes: assetQuotes,
              trades: [{ id: 2, date: '2026-01-02', kind: 'HOLDING', units: 10, price: 100, amount: 1000, fee: 0, transactionId: null,
              depotAccountId: 3, depotName: 'Depot A', accountId: null, moneyCreated: false }] }
          : null
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } }))
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}>{ui}</QueryClientProvider>)
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
  quoteSources = null
  assetQuotes = [{ date: '2026-12-14', price: 120, history: null }]
  lookupFound = true
  level = 'TRADES'
  assetSearch = 'on'
})

function postedAsset(fetchMock: ReturnType<typeof renderWith>) {
  const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/assets' && init?.method === 'POST')
  return call ? (JSON.parse(String(call[1]?.body)) as Record<string, unknown>) : null
}

async function openHolding() {
  fireEvent.click(await screen.findByRole('button', { name: '+ Bestehende Vermögenswerte' }))
  return screen.findByRole('dialog', { name: 'Bestehende Vermögenswerte' })
}

describe('with Gesamtwert (R83)', () => {
  const whole: Wealth = { ...wealth, depotList: [{ ...wealth.depotList[0], whole: true, positions: [] }] }

  it('groups the overview only by place and has no purchase', async () => {
    level = 'TOTAL'
    const fetchMock = renderWith(<WealthOverviewPage />, whole)

    expect(await screen.findByText('Ort')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Klasse' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ Kauf oder Verkauf' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Gesamtwert eintragen' })).toBeInTheDocument()
    expect(screen.queryByText(/seit Kauf/)).not.toBeInTheDocument()
    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url.startsWith('/api/wealth/allocation') && url.includes('PLACE'))).toBe(true))
  })

  it('shows a depot as one value', async () => {
    level = 'TOTAL'
    renderWith(<DepotsPage />, whole)

    expect(await screen.findByRole('button', { name: 'Gesamtwert eintragen' })).toBeInTheDocument()
    expect(screen.getByText('Eingezahlt')).toBeInTheDocument()
    expect(screen.queryByText(/Position/)).not.toBeInTheDocument()
    expect(screen.queryByText('Noch keine Anlage.')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Einmalanlage planen' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ Kauf oder Verkauf' })).not.toBeInTheDocument()
  })
})

describe('WealthOverviewPage', () => {
  it('shows the net worth and its parts', async () => {
    renderWith(<WealthOverviewPage />)

    const tiles = await screen.findByText('Nettovermögen · Stand heute')
    expect(tiles.nextElementSibling).toHaveTextContent('51.700,00 €')
    expect(screen.getByRole('button', { name: /^Wohnung/ })).toBeInTheDocument()
    // A debt shows the real asset it belongs to
    expect(screen.getByRole('button', { name: /^Kredit/ })).toHaveTextContent('Wohnung')
  })

  it('opens a real asset to enter a new value', async () => {
    renderWith(<WealthOverviewPage />)

    fireEvent.click(await screen.findByRole('button', { name: /^Wohnung/ }))

    const dialog = await screen.findByRole('dialog', { name: 'Sachwert bearbeiten' })
    expect(within(dialog).getByRole('button', { name: 'Wert eintragen' })).toBeInTheDocument()
  })
})

describe('WealthChartCard', () => {
  it('shows the allocation and saves a changed selection', async () => {
    const fetchMock = renderWith(<WealthOverviewPage />)

    await screen.findByText('Auswahl · gilt für Verlauf und Aufteilung')
    expect(screen.getByRole('checkbox', { name: 'Immobilie einbeziehen' })).not.toBeChecked()
    fireEvent.click(screen.getByRole('button', { name: 'Alles' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/settings/allocation')).toBe(true))
    const put = fetchMock.mock.calls.find(([url]) => url === '/api/settings/allocation')
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ excluded: [] })
  })

  // Decision 133: an account below zero is no slice, but the overview names it
  it('names an account below zero as not included', async () => {
    renderWith(<WealthOverviewPage />)

    expect(await screen.findByText(/^Nicht enthalten/)).toHaveTextContent('Nicht enthalten: Konto B −120,50 €')
  })

  // R86: accounts by role, each part folded on its own, also without money
  it('lists the accounts by role and unselects a whole part', async () => {
    const fetchMock = renderWith(<WealthOverviewPage />)

    fireEvent.click(await screen.findByRole('button', { name: /^Konten/ }))
    expect(screen.getByRole('button', { name: /^Depotguthaben/ })).toBeInTheDocument()
    expect(screen.queryByRole('checkbox', { name: 'Konto B einbeziehen' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /^Alltag/ }))
    expect(screen.getByRole('checkbox', { name: 'Konto B einbeziehen' }).closest('li')).toHaveTextContent('Konto B −121 €')
    fireEvent.click(screen.getByRole('button', { name: /^Alltag/ }))
    expect(screen.queryByRole('checkbox', { name: 'Konto B einbeziehen' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('checkbox', { name: 'Alltag einbeziehen' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/settings/allocation')).toBe(true))
    const put = fetchMock.mock.calls.find(([url]) => url === '/api/settings/allocation')
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ excluded: ['R:3', 'K:1', 'K:4'] })
  })

  it('says in the allocation that a sold asset is unselected', async () => {
    const before = allocation
    allocation = { ...before, excluded: ['A:9'] }
    renderWith(<WealthOverviewPage />)

    expect(await screen.findByText('im Verlauf 1 abgewählt')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Alles' })).toHaveAttribute('aria-pressed', 'false')
    allocation = before
  })

  // Decision 155: no percent on a negative start, the euros stay
  it('shows a dash as return when there is none', async () => {
    const before = history
    history = { ...before, performance: 230, returnRate: null, perYear: null }
    renderWith(<WealthOverviewPage />)

    fireEvent.click(await screen.findByRole('button', { name: 'Verlauf' }))
    expect((await screen.findByText('Rendite')).parentElement).toHaveTextContent('Wertentwicklung +230,00 € · Rendite –')
    history = before
  })

  // R86: sold assets only count in the history
  it('lists sold assets only with the history', async () => {
    const fetchMock = renderWith(<WealthOverviewPage />)

    await screen.findByText('Auswahl · gilt für Verlauf und Aufteilung')
    expect(screen.queryByRole('button', { name: /^Verkaufte Anlagen/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Verlauf' }))
    fireEvent.click(screen.getByRole('button', { name: /^Verkaufte Anlagen/ }))
    expect(screen.getByText('verkauft Apr. 2026')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('checkbox', { name: 'Verkaufte Aktie einbeziehen' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/settings/allocation')).toBe(true))
    const put = fetchMock.mock.calls.find(([url]) => url === '/api/settings/allocation')
    expect(JSON.parse(String(put?.[1]?.body))).toEqual({ excluded: ['R:3', 'A:9'] })
  })

  it('shows neither ring nor line when nothing is selected', async () => {
    const before = allocation
    allocation = { ...before, total: 0, excluded: ['A:7', 'R:3', 'K:1', 'K:3', 'K:4', 'A:9'], notIncluded: [],
      groups: before.groups.map((g) => ({ ...g, selected: false, items: g.items.map((i) => ({ ...i, selected: false })) })) }
    renderWith(<WealthOverviewPage />)

    expect(await screen.findByText('Nichts ausgewählt')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Verlauf' }))
    expect(screen.getByText('Nichts ausgewählt')).toBeInTheDocument()
    expect(screen.queryByRole('img', { name: 'Verlauf der Auswahl' })).not.toBeInTheDocument()
    expect(screen.queryByRole('checkbox', { name: 'Schulden abziehen' })).not.toBeInTheDocument()
    allocation = before
  })

  it('shows a long name in full in the middle of the ring', async () => {
    renderWith(<Ring slices={[{ label: 'ISHARES CORE MSCI WORLD', value: 100, color: 'red' }]} total={100} label="Depotwert" sub="1 Position" shareOf="des Depots" />)

    fireEvent.focus(await screen.findByRole('button', { name: 'ISHARES CORE MSCI WORLD 100 %' }))
    expect(screen.getByText('ISHARES CORE MSCI WORLD', { selector: '.w-ring-name' })).toBeInTheDocument()
  })

  it('shows the history with its return', async () => {
    renderWith(<WealthOverviewPage />)

    fireEvent.click(await screen.findByRole('button', { name: 'Verlauf' }))
    expect(await screen.findByText('pro Jahr', { exact: false })).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Schulden abziehen' })).toBeInTheDocument()
  })
})

describe('DepotsPage', () => {
  it('shows each position with risk, price, value and performance', async () => {
    renderWith(<DepotsPage />)

    const row = (await screen.findAllByText('Welt-ETF'))[0].closest('tr') as HTMLElement
    expect(row).toHaveTextContent('ETF')
    expect(row).toHaveTextContent('SRI 4')
    expect(row).toHaveTextContent('10 Stück · von Hand 14.12.')
    expect(row).toHaveTextContent('1.200,00 €')
    expect(row).toHaveTextContent('+200,00 €')
    expect(row).toHaveTextContent('20 %')
    expect(screen.getByText('Eingesetzt').nextElementSibling).toHaveTextContent('1.000 €')
  })

  // #300 (R60, R61)
  it('names the day of the oldest price', async () => {
    const second: Position = { ...etf, id: 8, name: 'Fonds A', priceDate: '2026-12-16' }
    const depot = { ...wealth.depotList[0], positions: [{ position: second, share: 50 }, { position: etf, share: 50 }] }
    renderWith(<DepotsPage />, { ...wealth, depotList: [depot] })

    expect(await screen.findByText('Kurse vom 14.12.2026')).toBeInTheDocument()
  })

  it('names the quote sources with the day, and today when every price is of today', async () => {
    quoteSources = { sources: ['Testquelle'], crypto: true, securities: false, history: [] }
    const depot = { ...wealth.depotList[0], positions: [{ position: { ...etf, priceDate: '2026-12-16' }, share: 100 }] }
    renderWith(<DepotsPage />, { ...wealth, depotList: [depot] })

    expect(await screen.findByText('Kurse von heute · Testquelle')).toBeInTheDocument()
    quoteSources = null
  })

  it('shows no performance without a price and leads to the price entry', async () => {
    const missing: Position = {
      ...etf, price: null, priceDate: null, priceMissing: true, value: 1000, performance: 0, returnRate: 0,
    }
    const depot = { ...wealth.depotList[0], value: 1000, performance: 0, returnRate: 0, priceMissing: true, positions: [{ position: missing, share: 100 }] }
    renderWith(<DepotsPage />, { ...wealth, depots: 1000, depotsPerformance: 0, depotsReturnRate: 0, depotList: [depot] })

    const row = (await screen.findAllByText('Welt-ETF'))[0].closest('tr') as HTMLElement
    expect(row).toHaveTextContent('1.000,00 €Einstand · 100 %')
    expect(within(row).getAllByRole('cell')[4]).toHaveTextContent(/^–$/)
    expect(screen.queryByText(/\+0/)).not.toBeInTheDocument()
    expect(screen.queryByText(/^Kurse v/)).not.toBeInTheDocument()

    fireEvent.click(within(row).getByRole('button', { name: 'Kurs fehlt' }))
    expect(await screen.findByRole('dialog', { name: 'Kurs eintragen' })).toBeInTheDocument()
  })

  it('opens an asset with its prices and bookings', async () => {
    renderWith(<DepotsPage />)

    fireEvent.click((await screen.findAllByText('Welt-ETF'))[0].closest('tr') as HTMLElement)

    const dialog = await screen.findByRole('dialog', { name: 'Welt-ETF' })
    expect(await within(dialog).findByText(/Bestand übernommen/)).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bearbeiten' }))
    expect(await screen.findByRole('dialog', { name: 'Anlage bearbeiten' })).toBeInTheDocument()
    // R56: with holding the asset cannot go; it has no depot (decision 127)
    expect(screen.getByRole('button', { name: 'Anlage entfernen' })).toBeDisabled()
    expect(screen.queryByLabelText('Depot')).not.toBeInTheDocument()
  })

  it('names the source of past prices under the price chart', async () => {
    assetQuotes = [
      { date: '2026-12-12', price: 110, history: 'Kraken' },
      { date: '2026-12-13', price: 112, history: 'Kraken' },
      { date: '2026-12-14', price: 120, history: null },
    ]
    renderWith(<DepotsPage />)

    fireEvent.click((await screen.findAllByText('Welt-ETF'))[0].closest('tr') as HTMLElement)

    const dialog = await screen.findByRole('dialog', { name: 'Welt-ETF' })
    expect(await within(dialog).findByRole('img', { name: 'Kursverlauf' })).toBeInTheDocument()
    expect(within(dialog).getByText('Kurse bis 13.12.2026: Kraken')).toBeInTheDocument()
  })

  it('shows no source of past prices without one', async () => {
    renderWith(<DepotsPage />)

    fireEvent.click((await screen.findAllByText('Welt-ETF'))[0].closest('tr') as HTMLElement)

    const dialog = await screen.findByRole('dialog', { name: 'Welt-ETF' })
    expect(await within(dialog).findByText(/Bestand übernommen/)).toBeInTheDocument()
    expect(within(dialog).queryByText(/Kurse bis/)).not.toBeInTheDocument()
  })

  it('opens a booking of an asset to edit it', async () => {
    renderWith(<DepotsPage />)

    fireEvent.click((await screen.findAllByText('Welt-ETF'))[0].closest('tr') as HTMLElement)
    const dialog = await screen.findByRole('dialog', { name: 'Welt-ETF' })
    fireEvent.click(await within(dialog).findByRole('button', { name: /bearbeiten$/ }))

    const edit = await screen.findByRole('dialog', { name: 'Buchung bearbeiten' })
    expect(within(edit).getByRole('button', { name: 'Bestand' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(edit).getByLabelText('Ø Kaufkurs')).toHaveValue('100')
  })

  it('adds a holding with prices by hand and without ISIN question', async () => {
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    // Decision 126: no source for ETFs, so prices by hand only
    // Decision 126: without a source a click on "Automatisch" says why and keeps "Von Hand"
    fireEvent.click(await within(dialog).findByRole('button', { name: 'Automatisch' }))
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Aktuell ist für ETF kein Abruf von Kursen möglich.')
    expect(within(dialog).getByRole('button', { name: 'Von Hand' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(dialog).queryByText(/Hast du davon schon Anteile/)).not.toBeInTheDocument()
    fireEvent.change(within(dialog).getByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'IE00B4L5Y983' } })
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Welt-ETF' } })
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '12,5' } })
    fireEvent.change(within(dialog).getByLabelText('Ø Kaufkurs'), { target: { value: '81,71' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand eintragen' }))

    await waitFor(() => expect(postedAsset(fetchMock)).not.toBeNull())
    expect(postedAsset(fetchMock)).toMatchObject({
      isin: 'IE00B4L5Y983', symbol: null, assetClass: 'ETF', sri: null, sriSource: 'OWN', priceMode: 'MANUAL',
      sourceKey: null, depotAccountId: 3, openingUnits: 12.5, openingPrice: 81.71,
    })
  })

  // R108
  it('offers the hits for a WKN and takes name, class and code, also over a typed name', async () => {
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Name'), { target: { value: 'Welt' } })
    fireEvent.change(within(dialog).getByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'A0RPWH' } })
    fireEvent.click(await within(dialog).findByRole('button', { name: /ANLAGE A/ }))

    expect(within(dialog).getByLabelText('Name')).toHaveValue('ANLAGE A')
    expect(within(dialog).getByLabelText('Klasse')).toHaveValue('STOCK')
    expect(within(dialog).queryByRole('list', { name: 'Treffer' })).not.toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Von Hand' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '2' } })
    fireEvent.change(within(dialog).getByLabelText('Ø Kaufkurs'), { target: { value: '50' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand eintragen' }))

    await waitFor(() => expect(postedAsset(fetchMock)).not.toBeNull())
    expect(postedAsset(fetchMock)).toMatchObject({ name: 'ANLAGE A', isin: null, symbol: 'A0RPWH', assetClass: 'STOCK' })
  })

  it('offers the hits for a name and takes their symbol', async () => {
    renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Name'), { target: { value: 'Anlage' } })
    fireEvent.click(await within(dialog).findByRole('button', { name: /ANLAGE B.*Fonds · BBB/ }, { timeout: 3000 }))

    expect(within(dialog).getByLabelText('Name')).toHaveValue('ANLAGE B')
    // The button with the focus is gone, and the list stays closed
    expect(within(dialog).getByLabelText('Name')).toHaveFocus()
    expect(within(dialog).queryByRole('list', { name: 'Treffer' })).not.toBeInTheDocument()
    expect(within(dialog).getByLabelText('Klasse')).toHaveValue('FUND')
    expect(within(dialog).getByLabelText('ISIN, WKN oder Symbol (optional)')).toHaveValue('BBB')
  })

  // Decision 221
  it('keeps the WKN of an asset when a hit for the name is chosen', async () => {
    renderWith(<AssetEditDialog position={{ ...etf, isin: null, symbol: 'A0RPWH' }} onClose={() => {}} />)

    fireEvent.change(await screen.findByLabelText('Name'), { target: { value: 'Anlage' } })
    fireEvent.click(await screen.findByRole('button', { name: /ANLAGE B/ }, { timeout: 3000 }))

    expect(screen.getByLabelText('Name')).toHaveValue('ANLAGE B')
    expect(screen.getByLabelText('ISIN, WKN oder Symbol (optional)')).toHaveValue('A0RPWH')
  })

  it('asks nothing for a name of two letters', async () => {
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Name'), { target: { value: 'We' } })

    await new Promise((resolve) => setTimeout(resolve, 900))
    expect(fetchMock.mock.calls.some(([url]) => url.startsWith('/api/identifiers/'))).toBe(false)
    expect(within(dialog).queryByText('Kein Treffer.')).not.toBeInTheDocument()
  })

  it('keeps the input when nothing is chosen, and says when the search does not work', async () => {
    assetSearch = 'down'
    renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'A0RPWH' } })

    expect(await within(dialog).findByText('Suche gerade nicht möglich.')).toBeInTheDocument()
    expect(within(dialog).queryByRole('alert')).not.toBeInTheDocument()
    expect(within(dialog).getByLabelText('ISIN, WKN oder Symbol (optional)')).toHaveValue('A0RPWH')

    // Later the same text can be asked again
    assetSearch = 'on'
    fireEvent.click(within(dialog).getByRole('button', { name: 'Erneut suchen' }))
    expect(await within(dialog).findByRole('button', { name: /ANLAGE A/ })).toBeInTheDocument()
  })

  it('says nothing when the search is switched off', async () => {
    assetSearch = 'off'
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'A0RPWH' } })

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/identifiers/search?code=A0RPWH')).toBe(true))
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(within(dialog).queryByText('Kein Treffer.')).not.toBeInTheDocument()
    expect(within(dialog).queryByText('Suche gerade nicht möglich.')).not.toBeInTheDocument()
  })

  it('offers the hits also when an asset is edited', async () => {
    const fetchMock = renderWith(<AssetEditDialog position={etf} onClose={() => {}} />)

    // Nothing is asked until the user types
    fireEvent.change(await screen.findByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'A0RPWH' } })
    fireEvent.click(await screen.findByRole('button', { name: /ANLAGE A/ }))

    expect(screen.getByLabelText('Name')).toHaveValue('ANLAGE A')
    expect(screen.getByLabelText('Klasse')).toHaveValue('STOCK')
    expect(fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/identifiers/'))).toHaveLength(1)
  })

  it('asks OpenFIGI nothing for crypto', async () => {
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Klasse'), { target: { value: 'CRYPTO' } })
    fireEvent.change(within(dialog).getByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'A0RPWH' } })

    await new Promise((resolve) => setTimeout(resolve, 500))
    expect(fetchMock.mock.calls.some(([url]) => url.startsWith('/api/identifiers/'))).toBe(false)
  })

  it('needs the average price of a holding', async () => {
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Name'), { target: { value: 'Fonds A' } })
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '3' } })
    expect(within(dialog).getByLabelText('Ø Kaufkurs')).toHaveAttribute('placeholder', 'z. B. 81,71')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand eintragen' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Bitte den Ø Kaufkurs eintragen')
    expect(postedAsset(fetchMock)).toBeNull()
  })

  it('confirms the price of a hit before an automatic asset is saved', async () => {
    quoteSources = { sources: ['Testquelle'], crypto: true, securities: false, history: [] }
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Klasse'), { target: { value: 'CRYPTO' } })
    expect(within(dialog).getByRole('button', { name: 'Automatisch' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.change(within(dialog).getByLabelText('Anlage suchen'), { target: { value: 'coin' } })
    const hit = await within(dialog).findByRole('button', { name: /Coin A/ }, { timeout: 2000 })
    expect(hit).toHaveTextContent('Coin ACOINA · 50,00 €')
    fireEvent.click(hit)

    expect(await within(dialog).findByText('Kurs gefunden: Coin A (COINA)')).toBeInTheDocument()
    expect(within(dialog).getByRole('status')).toHaveTextContent('50,00 € · Testquelle, heute')
    expect(within(dialog).getByLabelText('Name')).toHaveValue('Coin A')
    expect(within(dialog).getByRole('button', { name: 'Andere Anlage' })).toHaveFocus()
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '2' } })
    fireEvent.change(within(dialog).getByLabelText('Ø Kaufkurs'), { target: { value: '40' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand eintragen' }))

    await waitFor(() => expect(postedAsset(fetchMock)).not.toBeNull())
    expect(postedAsset(fetchMock)).toMatchObject({
      assetClass: 'CRYPTO', priceMode: 'AUTO', sourceKey: 'FAKE:coin-a', symbol: 'COINA', isin: null, sriSource: 'OWN',
    })
  })

  it('replaces the name of a chosen asset with the name of the chosen coin', async () => {
    quoteSources = { sources: ['Testquelle'], crypto: true, securities: false, history: [] }
    renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('ISIN, WKN oder Symbol (optional)'), { target: { value: 'A0RPWH' } })
    fireEvent.click(await within(dialog).findByRole('button', { name: /ANLAGE A/ }))
    fireEvent.change(within(dialog).getByLabelText('Klasse'), { target: { value: 'CRYPTO' } })
    fireEvent.change(within(dialog).getByLabelText('Anlage suchen'), { target: { value: 'coin' } })
    fireEvent.click(await within(dialog).findByRole('button', { name: /Coin A/ }, { timeout: 2000 }))

    expect(within(dialog).getByLabelText('Name')).toHaveValue('Coin A')
  })

  it('saves no automatic asset without a price', async () => {
    quoteSources = { sources: ['Testquelle'], crypto: true, securities: false, history: [] }
    lookupFound = false
    const fetchMock = renderWith(<DepotsPage />)

    const dialog = await openHolding()
    fireEvent.change(await within(dialog).findByLabelText('Klasse'), { target: { value: 'CRYPTO' } })
    fireEvent.change(within(dialog).getByLabelText('Anlage suchen'), { target: { value: 'coin' } })
    fireEvent.click(await within(dialog).findByRole('button', { name: /Coin A/ }, { timeout: 2000 }))

    expect(await within(dialog).findByText('Kein Kurs gefunden.')).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Erneut prüfen' })).toBeInTheDocument()
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '2' } })
    fireEvent.change(within(dialog).getByLabelText('Ø Kaufkurs'), { target: { value: '40' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand eintragen' }))

    expect(await within(dialog).findByText(/für die ein Kurs gefunden wurde/)).toBeInTheDocument()
    expect(postedAsset(fetchMock)).toBeNull()
  })

  it('creates a depot in place with the Kontoart Depot', async () => {
    const fetchMock = renderWith(<DepotsPage />)

    fireEvent.click(await screen.findByRole('button', { name: '+ Depot anlegen' }))

    const dialog = await screen.findByRole('dialog', { name: 'Neues Konto' })
    expect(within(dialog).getByLabelText('Kontoart')).toHaveValue('DEPOT')
    expect(within(dialog).getByRole('combobox', { name: 'Bank' })).toBeInTheDocument()

    // The depot page shows the new depot right away
    const wealthCalls = () => fetchMock.mock.calls.filter(([url]) => url === '/api/wealth').length
    const before = wealthCalls()
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Depot B' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(wealthCalls()).toBeGreaterThan(before))
  })
})

// B3: a failed request is said, the page does not stay empty
it('says that the wealth could not be loaded', async () => {
  vi.stubGlobal('fetch', vi.fn((url: string) =>
    Promise.resolve(new Response(url === '/api/auth/me' ? '{"id": 1, "wealthLevel": "TRADES"}' : '{}', { status: url === '/api/auth/me' ? 200 : 500 })),
  ))
  const page = (ui: React.ReactElement) => render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>{ui}</QueryClientProvider>,
  )
  page(<WealthOverviewPage />)
  expect(await screen.findByText(/Etwas ist schiefgelaufen/)).toBeInTheDocument()
  cleanup()
  page(<DepotsPage />)
  expect(await screen.findByText(/Etwas ist schiefgelaufen/)).toBeInTheDocument()
})
