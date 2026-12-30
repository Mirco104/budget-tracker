import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AppNotification } from '../api/notifications'
import { Bell } from './Bell'
import { ClosedMonthCard } from './ClosedMonthCard'

// Fictional values, shaped like the backend responses.
const empty = {
  month: null, amount: null, accountId: null, accountName: null, from: null, lowest: null, limit: null,
  itemId: null, itemName: null, oldAmount: null, newAmount: null,
}
const notifications: AppNotification[] = [
  { ...empty, key: 'limit:1', kind: 'LOWER_LIMIT', accountId: 1, accountName: 'Girokonto', from: '2026-12-15', lowest: -399, limit: 0 },
  { ...empty, key: 'price:k', kind: 'PRICE_CHANGE', itemId: 9, itemName: 'Streaming', oldAmount: -12.99, newAmount: -14.99 },
  { ...empty, key: 'overplanned', kind: 'OVERPLANNED', month: '2026-11', amount: 189.93 },
]

function renderWith(ui: React.ReactNode, items: AppNotification[] = notifications, leftover = -40, savingGoalName: string | null = null) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const body = init?.method
      ? null
      : url === '/api/notifications'
        ? items
        : url.startsWith('/api/month-closings')
          ? {
              month: '2026-10', leftover, savingGoalName,
              accounts: [{ accountId: 1, name: 'Girokonto', change: -40 }, { accountId: 2, name: 'Tagesgeld', change: 300 }],
            }
          : []
    return Promise.resolve(new Response(body === null ? null : JSON.stringify(body), { status: body === null ? 204 : 200 }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>{ui}</QueryClientProvider>,
  )
  return fetchMock
}

function sent(fetchMock: ReturnType<typeof vi.fn>, url: string) {
  const call = fetchMock.mock.calls.find(([u, init]) => u === url && (init as RequestInit | undefined)?.method === 'POST')
  return call ? JSON.parse(String((call[1] as RequestInit).body ?? 'null')) : undefined
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('Bell', () => {
  it('counts the notifications and lists them in words', async () => {
    renderWith(<Bell />)
    const bell = await screen.findByRole('button', { name: 'Benachrichtigungen (3)' })
    fireEvent.click(bell)
    const panel = screen.getByRole('region', { name: 'Benachrichtigungen' })
    // Each notification is a card with its heading
    expect(within(panel).getByRole('heading', { name: 'Untergrenze: Girokonto' })).toBeInTheDocument()
    expect(within(panel).getByRole('heading', { name: 'Preisänderung' })).toBeInTheDocument()
    expect(within(panel).getByRole('heading', { name: 'Planung überplant' })).toBeInTheDocument()
    // R103: the first shortage
    expect(panel).toHaveTextContent('Ab 15. Dezember voraussichtlich im Minus, bis zu −399,00 €')
    expect(panel).toHaveTextContent('„Streaming“ kostet jetzt 14,99 € statt 12,99 €.')
    expect(panel).toHaveTextContent('Deine Planung für November 2026 ist um 189,93 € überplant.')
  })

  it('marks a notification as done and takes over a price change', async () => {
    const fetchMock = renderWith(<Bell />)
    fireEvent.click(await screen.findByRole('button', { name: 'Benachrichtigungen (3)' }))
    const panel = screen.getByRole('region', { name: 'Benachrichtigungen' })
    fireEvent.click(within(panel).getAllByRole('button', { name: 'Erledigt' })[0])
    await waitFor(() => expect(sent(fetchMock, '/api/notifications/done')).toEqual({ key: 'limit:1' }))

    fireEvent.click(within(panel).getByRole('button', { name: 'Übernehmen' }))
    await waitFor(() =>
      expect(sent(fetchMock, '/api/notifications/price-change')).toEqual({ itemId: 9, amount: -14.99 }),
    )
  })

  it('says so when there is nothing', async () => {
    renderWith(<Bell />, [])
    fireEvent.click(await screen.findByRole('button', { name: 'Benachrichtigungen' }))
    expect(screen.getByText('Keine Benachrichtigungen.')).toBeInTheDocument()
  })
})

// Decision 59: a past month with its shortfall and the change of each account
describe('ClosedMonthCard', () => {
  it('shows the shortfall and per account the change of the balance', async () => {
    renderWith(<ClosedMonthCard month="2026-10" />)
    const head = await screen.findByRole('button', { name: /Fehlbetrag im Oktober/ })
    expect(head).toHaveTextContent('−40,00 €')
    fireEvent.click(head)
    const card = screen.getByRole('region', { name: 'Fehlbetrag' })
    expect(card).toHaveTextContent('Girokonto−40,00 €')
    expect(card).toHaveTextContent('Tagesgeld+300,00 €')
  })

  // R99: nothing is assigned any more, an old one is still named
  it('names the saving goal a leftover once went to', async () => {
    renderWith(<ClosedMonthCard month="2026-10" />, notifications, 180, 'Urlaub')
    const head = await screen.findByRole('button', { name: /Überschuss im Oktober/ })
    expect(head).toHaveTextContent('dem Sparziel „Urlaub“ zugeordnet')
    fireEvent.click(head)
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument()
  })
})
