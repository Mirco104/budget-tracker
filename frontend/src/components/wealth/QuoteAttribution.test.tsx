import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { QuoteAttribution } from './QuoteAttribution'

function renderWith(sources: string[], history: string[] = []) {
  vi.stubGlobal('fetch', vi.fn(() =>
    Promise.resolve(new Response(JSON.stringify({ sources, crypto: sources.length > 0, securities: false, history }), {
      status: 200, headers: { 'Content-Type': 'application/json' },
    })),
  ))
  return render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <QuoteAttribution />
    </QueryClientProvider>,
  )
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('QuoteAttribution', () => {
  it('links CoinGecko as its terms ask', async () => {
    renderWith(['CoinGecko'])

    const link = await screen.findByRole('link', { name: 'Data provided by CoinGecko' })
    expect(link).toHaveAttribute('href', 'https://www.coingecko.com/en/api')
    expect(link).toHaveAttribute('rel', 'noopener noreferrer')
  })

  it('names the source of past prices next to it', async () => {
    renderWith(['CoinGecko'], ['Kraken'])

    expect(await screen.findByText('Kurse: Kraken')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Data provided by CoinGecko' })).toBeInTheDocument()
  })

  it('shows nothing without a source', async () => {
    const { container } = renderWith([])

    await new Promise((r) => setTimeout(r, 50))
    expect(container).toBeEmptyDOMElement()
  })
})
