import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Position, TradeLine } from '../../api/wealth'
import { TradeDialog } from './TradeDialog'

// Fictional asset and accounts (section 28); the asset list has each asset once over its depots (decision 127).
const etf: Position = {
  id: 7, name: 'Welt-ETF', isin: 'IE00B4L5Y983', symbol: null, assetClass: 'ETF', sri: 4, kidSri: 4,
  sriSource: 'KID', priceMode: 'MANUAL', depotAccountId: null, depotName: null, units: 12, cost: 1200,
  averagePrice: 100, price: 120, priceDate: '2026-12-14', value: 1440, priceMissing: false, performance: 240,
  returnRate: 20, realized: 0, income: 0,
  depots: [
    { depotAccountId: 3, depotName: 'Depot A', units: 10 },
    { depotAccountId: 4, depotName: 'Depot B', units: 2 },
  ],
}

const buy: TradeLine = {
  id: 21, date: '2026-12-10', kind: 'BUY', units: 2, price: 100, amount: 200, fee: 1, transactionId: 31,
  depotAccountId: 4, depotName: 'Depot B', accountId: 1, moneyCreated: true,
}

function renderDialog(withAsset = true, trade: TradeLine | null = null) {
  const assets: Position[] = [etf, { ...etf, id: 9, name: 'Fonds B', units: 0, depots: [] }]
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    if (url.startsWith('/api/security-trades/') && init?.method === 'PUT') {
      return Promise.resolve(new Response(JSON.stringify({ id: 21, amountMismatch: false }), { status: 200 }))
    }
    if (url === '/api/security-trades' && init?.method === 'POST') {
      return Promise.resolve(new Response(JSON.stringify({ id: 22, amountMismatch: false }), { status: 201 }))
    }
    if (url === '/api/assets' && init?.method === 'POST') {
      const created: Position = { ...etf, id: 8, name: 'Fonds A', isin: null, units: 0, depots: [] }
      assets.push(created)
      return Promise.resolve(new Response(JSON.stringify({ position: created, prices: [], quotes: [], trades: [] }), { status: 201 }))
    }
    const body = url === '/api/assets'
      ? assets
      : url === '/api/bank-accounts'
        ? [
            { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true, role: 'EVERYDAY' },
            { id: 3, name: 'Depot A', iban: null, defaultAccount: false, archived: false, used: true, role: 'DEPOT' },
            { id: 4, name: 'Depot B', iban: null, defaultAccount: false, archived: false, used: true, role: 'DEPOT' },
          ]
        : url.startsWith('/api/security-trades/matches')
          ? {
              cash: -400, effect: url.includes('accountId=1') ? 'SAVING' : 'NEUTRAL', saving: 0,
              matches: [{ id: 55, date: '2026-12-15', amount: -400.5, description: 'Wertpapierkauf', accountId: 3, accountName: 'Depot A' }],
            }
          : null
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } }))
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <TradeDialog assetId={withAsset ? 7 : undefined} trade={trade} onClose={() => {}} />
    </QueryClientProvider>,
  )
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('TradeDialog', () => {
  it('shows the effect and uses a matching saved booking', async () => {
    const fetchMock = renderDialog()
    const dialog = await screen.findByRole('dialog', { name: 'Kauf oder Verkauf' })
    await within(dialog).findByText('Welt-ETF')

    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '4' } })
    fireEvent.change(within(dialog).getByLabelText('Kurs'), { target: { value: '100' } })
    expect(await within(dialog).findByText(/^Neutral/)).toBeInTheDocument()

    fireEvent.change(within(dialog).getByLabelText('Geld kommt von'), { target: { value: '1' } })
    expect(await within(dialog).findByText(/^Zählt als Sparen/)).toBeInTheDocument()

    const match = await within(dialog).findByRole('group', { name: 'Passende Buchung gefunden' })
    fireEvent.click(within(match).getByRole('button', { name: 'Diese verwenden' }))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Kauf eintragen' }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/security-trades', expect.objectContaining({ method: 'POST' })))
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/security-trades' && init?.method === 'POST')
    expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({
      assetId: 7, kind: 'BUY', units: 4, price: 100, fee: 0, depotAccountId: 3, accountId: null, transactionId: 55,
    })
  })

  it('proposes the depot with the most units and lets the user pick another', async () => {
    const fetchMock = renderDialog()
    const dialog = await screen.findByRole('dialog', { name: 'Kauf oder Verkauf' })
    await within(dialog).findByText('Welt-ETF')

    expect(await within(dialog).findByLabelText('Depot')).toHaveValue('3')
    fireEvent.change(within(dialog).getByLabelText('Depot'), { target: { value: '4' } })
    expect(within(dialog).getByLabelText('Geld kommt von')).toHaveTextContent('Guthaben Depot B')
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '1' } })
    fireEvent.change(within(dialog).getByLabelText('Kurs'), { target: { value: '100' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Kauf eintragen' }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/security-trades', expect.objectContaining({ method: 'POST' })))
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/security-trades' && init?.method === 'POST')
    expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({ depotAccountId: 4, accountId: 4 })
  })

  it('edits a trade with its values and saves it in place', async () => {
    const fetchMock = renderDialog(true, buy)
    const dialog = await screen.findByRole('dialog', { name: 'Buchung bearbeiten' })

    expect(within(dialog).getByLabelText('Stück')).toHaveValue('2')
    expect(within(dialog).getByLabelText('Gebühr')).toHaveValue('1')
    expect(await within(dialog).findByLabelText('Depot')).toHaveValue('4')
    expect(within(dialog).getByLabelText('Geld kommt von')).toHaveValue('1')
    expect(within(dialog).queryByRole('button', { name: 'ändern' })).not.toBeInTheDocument()

    fireEvent.click(within(dialog).getByRole('button', { name: 'Verkauf' }))
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '1,5' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/security-trades/21', expect.objectContaining({ method: 'PUT' })))
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/security-trades/21' && init?.method === 'PUT')
    expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({
      assetId: 7, kind: 'SELL', units: 1.5, price: 100, fee: 1, depotAccountId: 4, accountId: 1, transactionId: null,
    })
  })

  it('turns a trade into a holding without money', async () => {
    const fetchMock = renderDialog(true, buy)
    const dialog = await screen.findByRole('dialog', { name: 'Buchung bearbeiten' })

    fireEvent.click(within(dialog).getByRole('button', { name: 'Bestand' }))
    expect(within(dialog).getByLabelText('Ø Kaufkurs')).toHaveValue('100')
    expect(within(dialog).queryByLabelText('Gebühr')).not.toBeInTheDocument()
    expect(within(dialog).queryByLabelText('Geld kommt von')).not.toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/security-trades/21', expect.objectContaining({ method: 'PUT' })))
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/security-trades/21' && init?.method === 'PUT')
    expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({ kind: 'OPENING', fee: 0, accountId: null, transactionId: null })
  })

  it('picks from a list and sells only assets with units', async () => {
    renderDialog(false)
    const dialog = await screen.findByRole('dialog', { name: 'Kauf oder Verkauf' })

    const list = await within(dialog).findByRole('list', { name: 'Anlage' })
    expect(await within(list).findByRole('button', { name: /Welt-ETF/ })).toHaveTextContent('2 Depots · 12 Stück')
    expect(within(list).getByRole('button', { name: /Fonds B/ })).toHaveTextContent('Noch kein Bestand')
    expect(within(dialog).getByRole('button', { name: '+ Neue Anlage' })).toBeInTheDocument()

    // Decision 127: a sale lists the positions, an asset in each depot with units
    fireEvent.click(within(dialog).getByRole('button', { name: 'Verkauf' }))
    expect(within(list).queryByRole('button', { name: /Fonds B/ })).not.toBeInTheDocument()
    expect(within(dialog).queryByRole('button', { name: '+ Neue Anlage' })).not.toBeInTheDocument()
    const rows = within(list).getAllByRole('button', { name: /Welt-ETF/ })
    expect(rows.map((r) => r.textContent)).toEqual(['Welt-ETFDepot A · 10 Stück', 'Welt-ETFDepot B · 2 Stück'])
    fireEvent.click(rows[1])
    expect(within(dialog).getByRole('button', { name: 'ändern' })).toBeInTheDocument()
    expect(within(dialog).getByLabelText('Depot')).toHaveValue('4')
  })

  it('saves a new asset with "Kauf eintragen" and buys it', async () => {
    const fetchMock = renderDialog(false)
    const dialog = await screen.findByRole('dialog', { name: 'Kauf oder Verkauf' })

    fireEvent.click(await within(dialog).findByRole('button', { name: '+ Neue Anlage' }))
    const card = within(dialog).getByRole('group', { name: 'Neue Anlage' })
    fireEvent.change(within(card).getByLabelText('Klasse'), { target: { value: 'FUND' } })
    fireEvent.change(within(card).getByLabelText('Name'), { target: { value: 'Fonds A' } })
    fireEvent.change(within(dialog).getByLabelText('Depot'), { target: { value: '3' } })
    fireEvent.change(within(dialog).getByLabelText('Stück'), { target: { value: '2' } })
    fireEvent.change(within(dialog).getByLabelText('Kurs'), { target: { value: '50' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Kauf eintragen' }))

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/security-trades', expect.objectContaining({ method: 'POST' })))
    const posts = fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST').map(([url]) => url)
    expect(posts).toEqual(['/api/assets', '/api/security-trades'])
    const asset = fetchMock.mock.calls.find(([url, init]) => url === '/api/assets' && init?.method === 'POST')
    expect(JSON.parse(String(asset?.[1]?.body))).toMatchObject({ name: 'Fonds A', assetClass: 'FUND', priceMode: 'MANUAL', depotAccountId: null })
    const trade = fetchMock.mock.calls.find(([url, init]) => url === '/api/security-trades' && init?.method === 'POST')
    expect(JSON.parse(String(trade?.[1]?.body))).toMatchObject({ assetId: 8, kind: 'BUY', units: 2, price: 50, depotAccountId: 3, accountId: 3 })
  })
})
