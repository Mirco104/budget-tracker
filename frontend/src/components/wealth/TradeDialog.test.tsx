import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Position } from '../../api/wealth'
import { TradeDialog } from './TradeDialog'

// Fictional asset and accounts (section 28).
const etf: Position = {
  id: 7, name: 'Welt-ETF', isin: 'IE00B4L5Y983', symbol: null, assetClass: 'ETF', sri: 4, kidSri: 4,
  sriSource: 'KID', priceMode: 'MANUAL', depotAccountId: 3, depotName: 'Depot A', units: 10, cost: 1000,
  averagePrice: 100, price: 120, priceDate: '2026-12-14', value: 1200, priceMissing: false, performance: 200,
  returnRate: 20, realized: 0, income: 0,
}

function renderDialog() {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    if (url === '/api/security-trades' && init?.method === 'POST') {
      return Promise.resolve(new Response('{}', { status: 201 }))
    }
    const body = url === '/api/assets'
      ? [etf]
      : url === '/api/bank-accounts'
        ? [
            { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true, role: 'EVERYDAY' },
            { id: 3, name: 'Depot A', iban: null, defaultAccount: false, archived: false, used: true, role: 'DEPOT' },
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
      <TradeDialog assetId={7} onClose={() => {}} />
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
      assetId: 7, kind: 'BUY', units: 4, price: 100, fee: 0, accountId: null, transactionId: 55,
    })
  })
})
