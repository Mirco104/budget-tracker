import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Term } from '../api/types'
import { ExpectedSection } from './ExpectedSection'

// Fictional terms, shaped like the backend responses.
function term(overrides: Partial<Term>): Term {
  return {
    itemId: 1,
    itemKey: 'k1',
    name: 'Miete',
    date: '2026-11-01',
    dueDate: '2026-11-02',
    amount: -900,
    categoryId: 1,
    categoryName: 'Wohnen',
    accountId: 1,
    entryMode: 'AUTO',
    group: 'FIXED',
    status: 'EXPECTED',
    transactionId: null,
    linked: false,
    open: (overrides.status ?? 'EXPECTED') === 'EXPECTED' || overrides.status === 'MISSED',
    bookedAmount: null,
    targetAccountId: null,
    inDepot: false,
    run: null,
    ...overrides,
  }
}

const accounts = [
  { id: 1, name: 'Girokonto', defaultAccount: true, archived: false, role: 'EVERYDAY' },
  { id: 3, name: 'Depot A', defaultAccount: false, archived: false, role: 'DEPOT' },
]

const allTerms: Term[] = [
  term({ itemId: 1, name: 'Miete', dueDate: '2026-11-30', date: '2026-11-30' }),
  term({ itemId: 2, itemKey: 'k2', name: 'Notgroschen', entryMode: 'TICK', group: 'SAVING', amount: -150, date: '2026-11-28', dueDate: '2026-11-28' }),
  term({ itemId: 3, itemKey: 'k3', name: 'Verein', entryMode: 'TICK', status: 'FULFILLED', linked: true, transactionId: 9 }),
  term({ itemId: 4, itemKey: 'k4', name: 'Strom', entryMode: 'AUTO', status: 'FULFILLED', linked: true, transactionId: 10 }),
  term({ itemId: 5, itemKey: 'k5', name: 'Fitness', entryMode: 'TICK', status: 'SKIPPED' }),
  term({ itemId: 6, itemKey: 'k6', name: 'Abo', entryMode: 'MANUAL', status: 'MISSED', dueDate: '2026-11-03' }),
]

function renderSection(terms: Term[] = allTerms) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    void init
    if (url.startsWith('/api/terms?')) {
      return Promise.resolve(new Response(JSON.stringify(terms), { status: 200 }))
    }
    if (url === '/api/bank-accounts') {
      return Promise.resolve(new Response(JSON.stringify(accounts), { status: 200 }))
    }
    return Promise.resolve(new Response(url === '/api/terms/paid' ? '{"id": 1}' : null, { status: url === '/api/terms/paid' ? 201 : 204 }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <ExpectedSection from="2026-11-01" to="2026-11-30" categories={[]} />
    </QueryClientProvider>,
  )
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('ExpectedSection', () => {
  it('lists open, ticked-off and skipped terms, but not entered automatic ones', async () => {
    renderSection()
    const section = await screen.findByRole('region', { name: 'Erwartet' })

    expect(within(section).getByRole('heading')).toHaveTextContent('Erwartet bis 30.11.2026')
    expect(within(section).getByText('wird am 30.11.2026 eingetragen')).toBeInTheDocument()
    expect(within(section).getByRole('button', { name: 'Notgroschen abhaken' })).toBeInTheDocument()
    expect(within(section).getByRole('button', { name: 'Abhaken von Verein rückgängig machen' })).toBeInTheDocument()
    expect(within(section).getByText('fällt diesen Monat weg')).toBeInTheDocument()
    expect(within(section).getByText('Überfällig seit 03.11.')).toBeInTheDocument()
    expect(within(section).queryByText('Strom')).not.toBeInTheDocument()
    // An automatic item has no circle
    expect(within(section).queryByRole('button', { name: 'Miete abhaken' })).not.toBeInTheDocument()
  })

  it('says of a savings plan whether the money is transferred and bought with', async () => {
    const plan = (overrides: Partial<Term>) => term({ entryMode: 'TICK', group: 'SAVING', amount: -250, run: 'OPEN', ...overrides })
    const booked = { linked: true, transactionId: 9 }
    renderSection([
      plan({ itemKey: 'a', name: 'Plan A', status: 'TRANSFERRED', inDepot: true, ...booked }),
      plan({ itemKey: 'b', name: 'Plan B', status: 'TRANSFERRED', inDepot: true, entryMode: 'AUTO', ...booked }),
      plan({ itemKey: 'f', name: 'Plan F', status: 'TRANSFERRED', bookedAmount: -200, ...booked }),
      plan({ itemKey: 'g', name: 'Plan G', status: 'TRANSFERRED', run: 'SKIPPED', inDepot: true, ...booked }),
      plan({ itemKey: 'c', name: 'Plan C', status: 'FULFILLED', run: 'DONE', open: true }),
      plan({ itemKey: 'd', name: 'Plan D', status: 'FULFILLED', run: 'DONE', ...booked }),
      plan({ itemKey: 'e', name: 'Plan E', status: 'SKIPPED', run: 'SKIPPED' }),
    ])
    const section = await screen.findByRole('region', { name: 'Erwartet' })

    expect(within(section).getAllByText('im Depot')).toHaveLength(2)
    // Without a depot in the app the text does not claim one; the booked amount shows
    expect(within(section).getByText('umgebucht, noch nicht gekauft')).toBeInTheDocument()
    expect(within(section).getByText('−200,00 €')).toBeInTheDocument()
    // The money moved, so the skipped month does not strike the term through
    expect(within(section).getByText('umgebucht, Kauf ausgesetzt')).toBeInTheDocument()
    expect(within(section).getByRole('button', { name: 'Abhaken von Plan A rückgängig machen' })).not.toHaveClass('done')
    expect(within(section).getByText('ausgeführt, Umbuchung fehlt noch')).toBeInTheDocument()
    expect(within(section).getByText('ausgeführt')).toBeInTheDocument()
    expect(within(section).getByRole('button', { name: 'Abhaken von Plan A rückgängig machen' })).toBeInTheDocument()
    // Bought before the transfer: the transfer can still be ticked off
    expect(within(section).getByRole('button', { name: 'Plan C abhaken' })).toBeInTheDocument()

    // A run skipped on Sparen can be taken back here as well
    fireEvent.click(within(section).getByText('Plan E'))
    expect(screen.getByRole('button', { name: 'Rückgängig: wieder erwarten' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sparen ansehen' })).toHaveAttribute('href', '#/vermoegen/sparen')
  })

  // R69: another amount or date is the same transfer into the depot, linked to the term
  it('books another amount of a savings plan as a transfer into its depot', async () => {
    const fetchMock = renderSection([
      term({ itemId: 7, itemKey: 'p', name: 'Plan A', entryMode: 'TICK', group: 'SAVING', amount: -250, categoryId: null, targetAccountId: 3, run: 'OPEN' }),
    ])
    fireEvent.click(await screen.findByText('Plan A'))
    fireEvent.click(await screen.findByRole('button', { name: 'Anderer Betrag oder anderes Datum' }))
    await waitFor(() => expect(screen.getByLabelText('Auf Konto')).toHaveValue('3'))
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '200' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/transactions' && init?.method === 'POST')).toBe(true))
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/transactions' && init?.method === 'POST')
    expect(JSON.parse(call![1]!.body as string)).toMatchObject({
      amount: -200, accountId: 1, targetAccountId: 3, transfer: true, saving: true, withdrawal: false,
      replaces: { itemId: 7, date: '2026-11-01' },
    })
  })

  it('ticks off a term and offers to undo it', async () => {
    const fetchMock = renderSection()
    fireEvent.click(await screen.findByRole('button', { name: 'Notgroschen abhaken' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/terms/paid')).toBe(true))
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/terms/paid')
    expect(JSON.parse(call![1]!.body as string)).toEqual({ itemId: 2, date: '2026-11-28' })
    fireEvent.click(await screen.findByRole('button', { name: 'Rückgängig' }))
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/terms/paid?itemId=2&date=2026-11-28' && init?.method === 'DELETE')).toBe(true),
    )
  })

  it('skips a term from its dialog', async () => {
    const fetchMock = renderSection()
    fireEvent.click(await screen.findByText('Abo'))
    const dialog = await screen.findByRole('dialog', { name: 'Abo' })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Diesen Monat fällt es weg' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/terms/skip')).toBe(true))
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/terms/skip')
    expect(JSON.parse(call![1]!.body as string)).toEqual({ itemId: 6, date: '2026-11-01' })
  })

  // R104: paid today, before its day
  it('suggests today for another date of a payment that is not due yet', async () => {
    const today = new Date()
    const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
    const later = iso(new Date(today.getFullYear(), today.getMonth(), today.getDate() + 5))
    renderSection([term({ name: 'Verein', entryMode: 'TICK', date: later, dueDate: later })])
    fireEvent.click(await screen.findByText('Verein'))
    fireEvent.click(await screen.findByRole('button', { name: 'Anderer Betrag oder anderes Datum' }))
    expect(await screen.findByLabelText('Datum')).toHaveValue(iso(today))
  })

  it('ticks off once on a double click', async () => {
    const fetchMock = renderSection()
    const tick = await screen.findByRole('button', { name: 'Notgroschen abhaken' })
    act(() => {
      tick.click()
      tick.click()
    })
    expect(tick).toBeDisabled()
    await screen.findByText('„Notgroschen“ als bezahlt eingetragen.')
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/terms/paid')).toHaveLength(1)
  })
})
