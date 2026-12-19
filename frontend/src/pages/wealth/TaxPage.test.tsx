import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { TaxPage } from './TaxPage'

const data = {
  year: 2026,
  allowance: 1000,
  banks: [
    { bank: 'Bank A', order: 400, income: 120, gains: 80, estimate: 200, broker: 450, brokerDate: '2026-11-30', used: 450, fromBroker: true, aboveOrder: true },
    { bank: 'Bank B', order: 700, income: 0, gains: 0, estimate: 0, broker: null, brokerDate: null, used: 0, fromBroker: false, aboveOrder: false },
  ],
  orders: 1100,
  aboveAllowance: true,
  accountsWithoutBank: false,
}

afterEach(() => {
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
    expect(JSON.parse(String(put[1].body)).orders[1]).toEqual({ bank: 'Bank B', amount: 600, brokerUsed: null, brokerDate: null })
  })
})
