import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ForecastPage } from './ForecastPage'

const data = {
  startWithWealth: true,
  items: [
    { key: 'A:7', name: 'Welt-ETF', real: false, value: 10000, suggestion: 15, history: 60.96, capped: true, fallback: false, rate: 15, selected: true, planMonthly: 150 },
  ],
  start: 10000,
  wealthRateSuggestion: 15,
  wealthRate: 15,
  planRateSuggestion: null,
  planRate: 5,
  monthlySuggestion: 200,
  monthly: 200,
  todaysMoney: false,
  years: [
    { year: 0, wealth: 10000, plan: 0, total: 10000, paid: 10000 },
    { year: 1, wealth: 11500, plan: 2455, total: 13955, paid: 12400 },
  ],
  wish: null,
  wishYear: null,
  incomePerMonth: null,
  needed: null,
  neededYear: null,
}

afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
})

function renderPage(fetchMock = vi.fn<typeof fetch>(() =>
  Promise.resolve(new Response(JSON.stringify(data), { status: 200, headers: { 'Content-Type': 'application/json' } })),
)) {
  vi.stubGlobal('fetch', fetchMock)
  return render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <ForecastPage />
    </QueryClientProvider>,
  )
}

describe('ForecastPage', () => {
  it('shows the result, the capped suggestion and sends own assumptions', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(new Response(JSON.stringify(data), { status: 200, headers: { 'Content-Type': 'application/json' } })),
    )
    vi.stubGlobal('fetch', fetchMock)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <ForecastPage />
      </QueryClientProvider>,
    )

    expect(await screen.findByText('13.955 €')).toBeInTheDocument()
    expect(screen.getByText('12.400 €')).toBeInTheDocument()
    // R66 (mockup): what the savings plans put into the asset per month
    expect(screen.getByRole('columnheader', { name: 'Sparplan im Monat' })).toBeInTheDocument()
    expect(screen.getByText('+150,00 €')).toBeInTheDocument()
    expect(screen.getByText('+1.555 €')).toBeInTheDocument()
    expect(screen.getByText(/gekappt/)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Sparrate im Monat'), { target: { value: '300' } })

    await waitFor(() =>
      expect(fetchMock.mock.calls.some((call) => String((call as unknown as [string, RequestInit])[1]?.body).includes('"monthly":300'))).toBe(true),
    )
  })

  it('takes only a minus in front of the number', async () => {
    renderPage()
    const field = await screen.findByLabelText('Sparrate im Monat')
    const saved = () => (JSON.parse(localStorage.getItem('budget.forecast') ?? '{}') as { monthly?: number | null }).monthly
    fireEvent.change(field, { target: { value: '5-3' } })
    fireEvent.blur(field)
    expect(await screen.findByRole('alert')).toHaveTextContent('Bitte eine Zahl wie 1.250,50 eingeben.')
    expect(saved() ?? null).toBeNull()

    // The backend takes no negative amount, so it is said here and not stored
    fireEvent.change(field, { target: { value: '−5,5' } })
    fireEvent.blur(field)
    expect(screen.getByRole('alert')).toHaveTextContent('Der Betrag darf nicht negativ sein.')
    expect(saved() ?? null).toBeNull()

    const rate = screen.getByLabelText('Rendite Sparplan')
    fireEvent.change(rate, { target: { value: '−5,5' } })
    fireEvent.blur(rate)
    expect((JSON.parse(localStorage.getItem('budget.forecast')!) as { planRate: number }).planRate).toBe(-5.5)
  })

  it('does not send a negative amount stored before', async () => {
    localStorage.setItem('budget.forecast', JSON.stringify({ years: 20, monthly: -100, wish: 5000 }))
    const fetchMock = vi.fn<typeof fetch>(() => Promise.resolve(new Response(JSON.stringify(data), { status: 200 })))
    renderPage(fetchMock)
    await screen.findByText('13.955 €')
    expect(JSON.parse(String(fetchMock.mock.calls.find(([, init]) => init?.body)?.[1]?.body))).toMatchObject({ years: 20, monthly: null, wish: 5000 })
  })

  it('does not send a return or an amount beyond the limits', async () => {
    renderPage()
    const field = await screen.findByLabelText('Rendite Sparplan')
    fireEvent.change(field, { target: { value: '60' } })
    fireEvent.blur(field)
    expect(await screen.findByRole('alert')).toHaveTextContent('Die Zahl ist zu groß.')
    const saved = JSON.parse(localStorage.getItem('budget.forecast') ?? '{}') as { planRate?: number | null }
    expect(saved.planRate ?? null).toBeNull()
  })

  it('keeps its input in the browser and puts the way back next to the field', async () => {
    const first = renderPage()
    expect(await screen.findByText(/In 1 Jahr \(/)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Sparrate im Monat'), { target: { value: '300' } })
    const back = screen.getByRole('button', { name: /↺ 200,00/ })
    expect(back.parentElement).toHaveClass('forecast-input')
    first.unmount()

    renderPage()
    expect(await screen.findByLabelText('Sparrate im Monat')).toHaveValue('300')
  })
})
