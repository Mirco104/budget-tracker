import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { HomePage } from './HomePage'

afterEach(() => vi.unstubAllGlobals())

// R92: the same sum as "Gesamt" on the Übersicht, so what a saving goal paid is not in it
it('shows what is left of the budget without what saving goals paid', async () => {
  const dashboard = {
    surplus: 100, surplusLabel: 'Noch frei', saving: null,
    expenses: { target: 400, actual: 1140, difference: -740 },
    budget: { target: 400, actual: 80, difference: 320 },
  }
  vi.stubGlobal('fetch', vi.fn((url: string) =>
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
})
