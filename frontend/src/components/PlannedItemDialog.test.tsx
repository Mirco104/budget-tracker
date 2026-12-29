import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Category, PlannedItem } from '../api/types'
import { PlannedItemDialog } from './PlannedItemDialog'

// Fictional values, shaped like the backend responses.
const categories: Category[] = [
  { id: 1, name: 'Wohnen', icon: 'home', archived: false, incomeOnly: false, parentId: null, path: 'Wohnen' },
]

function item(overrides: Partial<PlannedItem>): PlannedItem {
  return {
    id: 1, itemKey: 'k1', name: 'Miete', amount: -900, saving: false, categoryId: 1, categoryName: 'Wohnen',
    planCategoryId: 1, accountId: 1, accountName: 'Girokonto', rhythmUnit: 'MONTH', rhythmCount: 1,
    anchorDate: '2026-01-31', entryMode: 'TICK', workdaysOnly: false, validFrom: '2026-01', validTo: null,
    group: 'FIXED', monthlyShare: 900, ...overrides,
  }
}

/** Opens the item in the month, changes the labelled fields, saves and returns the body of the request. */
async function save(edited: PlannedItem, month: string, changes: Record<string, string>) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) =>
    Promise.resolve(new Response(JSON.stringify(init?.method === 'PUT' ? edited : url === '/api/me' ? {} : []), { status: 200 })),
  )
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <PlannedItemDialog categories={categories} item={edited} month={month} onClose={() => {}} onDone={() => {}} />
    </QueryClientProvider>,
  )
  for (const [label, value] of Object.entries(changes)) {
    fireEvent.change(screen.getByLabelText(label), { target: { value } })
  }
  fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
  const put = () => fetchMock.mock.calls.find(([, init]) => init?.method === 'PUT')
  await waitFor(() => expect(put()).toBeDefined())
  return JSON.parse(put()![1]!.body as string)
}

afterEach(() => {
  vi.unstubAllGlobals()
})

// R12, P5: all terms follow from the first one, so a shorter month must not shorten its day
describe('PlannedItemDialog in a month without the day', () => {
  it.each([29, 30, 31])('keeps day %i when only the amount changes from February on', async (day) => {
    const body = await save(item({ anchorDate: `2026-01-${day}` }), '2026-02', { 'Betrag pro Zahlung': '950' })

    expect(body).toMatchObject({ amount: -950, validFrom: '2026-02', anchorDate: `2026-01-${day}` })
  })

  it.each([29, 30, 31])('takes the new day %i from February on', async (day) => {
    const body = await save(item({ anchorDate: '2026-01-15' }), '2026-02', { 'Tag im Monat': String(day) })

    expect(body).toMatchObject({ validFrom: '2026-02', anchorDate: `2026-01-${day}` })
  })

  // Ticket #298
  it('keeps the due month of a rare item and asks for one when a monthly item becomes rare', async () => {
    const yearly = await save(item({ rhythmCount: 12, anchorDate: '2026-03-10' }), '2026-04', { Name: 'Beitrag' })
    expect(yearly).toMatchObject({ anchorDate: '2026-03-10' })
    cleanup()

    const body = await save(item({ anchorDate: '2026-01-15' }), '2026-02', {
      'Wie oft': 'MONTH:12',
      'Fällig im': '6',
    })
    expect(body).toMatchObject({ rhythmCount: 12, anchorDate: '2026-06-15' })
  })

  it('keeps the terms of a quarterly item when only the amount changes', async () => {
    const quarterly = item({ rhythmCount: 3, anchorDate: '2025-08-31', validFrom: '2025-08' })

    const body = await save(quarterly, '2026-02', { 'Betrag pro Zahlung': '950' })

    expect(body).toMatchObject({ validFrom: '2026-02', anchorDate: '2025-08-31' })
  })

  it('moves the first term along when the item applies from an earlier month', async () => {
    const body = await save(item({ anchorDate: '2026-03-31', validFrom: '2026-03' }), '2026-03', { 'Gilt ab': '2026-02' })

    expect(body).toMatchObject({ validFrom: '2026-02', anchorDate: '2026-01-31' })
  })
})
