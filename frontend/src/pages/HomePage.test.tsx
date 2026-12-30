import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { HomePage } from './HomePage'

afterEach(() => vi.unstubAllGlobals())

// R92: the same sum as "Gesamt" on the Übersicht, so what a saving goal paid is not in it
it('shows the accounts, what is left of the budget without what saving goals paid, and what is saved', async () => {
  const dashboard = {
    surplus: 100, saving: { actual: 200, reserves: 53.36, planned: 0, rate: null, lines: [] },
    expenses: { target: 400, actual: 1140, difference: -740 },
    budget: { target: 400, actual: 80, difference: 320 },
  }
  const forecast = { month: '2026-12', total: { today: 13120, monthEnd: 14406.5, free: 10719.78, accounts: 2, missing: 1 }, accounts: [], outside: [] }
  vi.stubGlobal('fetch', vi.fn((url: string) =>
    url === '/api/accounts/forecast' ? Promise.resolve(new Response(JSON.stringify(forecast), { status: 200 })) :
    url.startsWith('/api/dashboard')
      ? Promise.resolve(new Response(JSON.stringify(dashboard), { status: 200 }))
      : new Promise<Response>(() => {}),
  ))
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <HomePage />
    </QueryClientProvider>,
  )

  expect(await screen.findByText('Noch im Budget')).toBeInTheDocument()
  expect(screen.getByText('320,00 €')).toBeInTheDocument()
  expect(screen.getByText('80,00 € von 400,00 €')).toBeInTheDocument()
  // R100: the same three numbers as on Konten
  const accounts = await screen.findByRole('link', { name: 'Konten' })
  expect(accounts).toHaveAttribute('href', '#/konten')
  expect(accounts).toHaveTextContent('Alle Konten heute13.120,00 €Ende Dezember, voraussichtlich14.406,50 €Davon frei10.719,78 €1 Kontostand fehlt')
  expect(screen.getByText('53,36 € für Rücklagen eingeplant')).toBeInTheDocument()
})

it('says what could not be loaded', async () => {
  vi.stubGlobal('fetch', vi.fn(() => Promise.resolve(new Response('{}', { status: 500 }))))
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <HomePage />
    </QueryClientProvider>,
  )
  // Accounts, budget and wealth, each in its card
  await waitFor(() => expect(screen.getAllByText(/Etwas ist schiefgelaufen/)).toHaveLength(3))
  expect(screen.queryByText(/Lade/)).not.toBeInTheDocument()
})
