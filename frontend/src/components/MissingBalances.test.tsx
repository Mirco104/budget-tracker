import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { MissingBalances } from './MissingBalances'

afterEach(() => vi.unstubAllGlobals())

const account = (id: number, name: string, balanceMissing: boolean) => ({
  id, name, iban: null, role: 'EVERYDAY', defaultAccount: id === 1, archived: false, balance: 0, statementDate: null,
  statementAmount: null, lowerLimitMode: 'OFF', lowerLimit: null, belowLimit: false, balanceMissing,
})

function renderFor(accounts: { balanceMissing: boolean }[]) {
  vi.stubGlobal('fetch', vi.fn((url: string, init?: RequestInit) => {
    if (url.endsWith('/balances') && init?.method !== 'POST') {
      return Promise.resolve(new Response('[]', { status: 200 }))
    }
    if (url.endsWith('/balances')) {
      accounts[0].balanceMissing = false
      return Promise.resolve(new Response(JSON.stringify({ appBalance: 0, bankBalance: 900, difference: 0, start: true }), { status: 200 }))
    }
    return Promise.resolve(new Response(JSON.stringify(url === '/api/accounts' ? [{ role: 'EVERYDAY', total: 0, accounts }] : []), { status: 200 }))
  }))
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

it('keeps the focus in place after the last balance was entered', async () => {
  renderFor([account(2, 'Konto B', true)])
  fireEvent.click(await screen.findByRole('button', { name: '1 Kontostand fehlt' }))
  const dialog = await screen.findByRole('dialog')
  fireEvent.change(within(dialog).getByLabelText('Kontostand laut Bank (optional)'), { target: { value: '900' } })
  fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
  await waitFor(() => expect(screen.queryByRole('button', { name: '1 Kontostand fehlt' })).not.toBeInTheDocument())
  fireEvent.click(within(dialog).getAllByRole('button', { name: 'Schließen' })[0])
  const place = await screen.findByText('Alle Kontostände sind eingetragen.')
  expect(place.parentElement).toHaveFocus()
})
