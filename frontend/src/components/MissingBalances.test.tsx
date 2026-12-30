import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { MissingBalances } from './MissingBalances'

afterEach(() => vi.unstubAllGlobals())

const account = (id: number, name: string, balanceMissing: boolean) => ({
  id, name, iban: null, role: 'EVERYDAY', defaultAccount: id === 1, archived: false, balance: 0, statementDate: null,
  statementAmount: null, lowerLimitMode: 'OFF', lowerLimit: null, belowLimit: false, balanceMissing,
})

function renderFor(accounts: unknown[]) {
  vi.stubGlobal('fetch', vi.fn((url: string) =>
    Promise.resolve(new Response(JSON.stringify(url === '/api/accounts' ? [{ role: 'EVERYDAY', total: 0, accounts }] : []), { status: 200 })),
  ))
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MissingBalances />
    </QueryClientProvider>,
  )
}

// R110
it('leads to the balance of the first account without one', async () => {
  renderFor([account(1, 'Girokonto', false), account(2, 'Konto B', true), account(3, 'Konto C', true)])
  fireEvent.click(await screen.findByRole('button', { name: '2 Kontostände fehlen' }))
  const dialog = await screen.findByRole('dialog', { name: 'Konto Konto B' })
  expect(within(dialog).getByLabelText('Kontostand laut Bank (optional)')).toHaveFocus()
})

it('says one account in the singular', async () => {
  renderFor([account(2, 'Konto B', true)])
  expect(await screen.findByRole('button', { name: '1 Kontostand fehlt' })).toBeInTheDocument()
})
