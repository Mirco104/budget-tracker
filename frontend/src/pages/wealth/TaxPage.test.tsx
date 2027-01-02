import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { TaxPage } from './TaxPage'

const data = {
  year: 2026,
  allowance: 1000,
  banks: [
    { bankId: 1, bank: 'Bank A', order: 400, income: 120, gains: 80, estimate: 200, broker: 450, brokerDate: '2026-11-30', used: 450, fromBroker: true, aboveOrder: true },
    { bankId: 2, bank: 'Bank B', order: 700, income: 0, gains: 0, estimate: 0, broker: null, brokerDate: null, used: 0, fromBroker: false, aboveOrder: false },
  ],
  orders: 1100,
  aboveAllowance: true,
  accountsWithoutBank: false,
}

// The page opens with the current year, the data is from 2026
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 11, 15) })
})

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('TaxPage', () => {
  it('shows the orders with their use and both hints, and saves', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(new Response(JSON.stringify(data), { status: 200, headers: { 'Content-Type': 'application/json' } })),
    )
    vi.stubGlobal('fetch', fetchMock)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <TaxPage />
      </QueryClientProvider>,
    )

    expect((await screen.findAllByText('Bank A')).length).toBeGreaterThan(0)
    expect(screen.getByText('Die Aufträge sind höher als der Sparerpauschbetrag.')).toBeInTheDocument()
    expect(screen.getByText(/laut Broker, 30\.11\.2026/)).toBeInTheDocument()
    expect(screen.getByText('Genutzt ist höher als der Auftrag.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Wert aus Broker' }))
    fireEvent.change(screen.getByLabelText('Auftrag'), { target: { value: '600' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock.mock.calls.some((c) => (c as unknown as [string, RequestInit])[1]?.method === 'PUT')).toBe(true))
    const put = fetchMock.mock.calls.find((c) => (c as unknown as [string, RequestInit])[1]?.method === 'PUT') as unknown as [string, RequestInit]
    expect(JSON.parse(String(put[1].body)).orders[1]).toEqual({ bankId: 2, amount: 600, brokerUsed: null, brokerDate: null })
  })
  it('renames a bank before it saves the order', async () => {
    const fetchMock = vi.fn((url: string) =>
      Promise.resolve(
        new Response(JSON.stringify(url.startsWith('/api/banks/') ? { id: 2, name: 'Bank C', used: true } : data), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        }),
      ),
    )
    vi.stubGlobal('fetch', fetchMock)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <TaxPage />
      </QueryClientProvider>,
    )

    await screen.findAllByText('Bank B')
    fireEvent.click(screen.getByRole('button', { name: 'Wert aus Broker' }))
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: ' Bank C ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock.mock.calls.some((c) => (c as unknown as [string, RequestInit])[1]?.method === 'PUT' && c[0] === '/api/tax/2026')).toBe(true))
    const rename = fetchMock.mock.calls.find((c) => c[0] === '/api/banks/2') as unknown as [string, RequestInit]
    expect(JSON.parse(String(rename[1].body))).toEqual({ name: 'Bank C' })
  })
})
