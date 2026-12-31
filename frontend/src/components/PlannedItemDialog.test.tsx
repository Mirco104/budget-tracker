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

describe('PlannedItemDialog when a newer version exists already', () => {
  it('says why the change is refused instead of a month', async () => {
    const message = 'Ab Januar 2027 gilt schon ein neuer Stand. Ändere den Posten dort.'
    vi.stubGlobal('fetch', vi.fn((url: string) =>
      Promise.resolve(url.includes('past-terms')
        ? new Response(JSON.stringify({ status: 400, errors: [{ field: 'validFrom', message }] }), { status: 400 })
        : new Response(JSON.stringify(url === '/api/me' ? {} : []), { status: 200 })),
    ))
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <PlannedItemDialog categories={categories} item={item({ validFrom: '2026-11', validTo: '2026-12' })} month="2026-12" onClose={() => {}} onDone={() => {}} />
      </QueryClientProvider>,
    )
    fireEvent.change(screen.getByLabelText('Tag im Monat'), { target: { value: '15' } })

    expect(await screen.findByText(message)).toBeInTheDocument()
    expect(screen.queryByText(/Die Änderung gilt ab/)).not.toBeInTheDocument()
  })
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

// #322: the booking is not changed, the message says so and leads to it
describe('PlannedItemDialog with a booking in the month a change applies from', () => {
  const rate = item({ name: 'Sparen', amount: -150, group: 'SAVING', saving: true, categoryId: null, validFrom: '2026-12', targetAccountId: null })

  async function change(saved: PlannedItem, transactionId: number | null) {
    const terms = [{ itemKey: 'k1', transactionId }]
    vi.stubGlobal('fetch', vi.fn((url: string, init?: RequestInit) =>
      Promise.resolve(new Response(JSON.stringify(init?.method === 'PUT' ? saved : url.startsWith('/api/terms?') ? terms : url === '/api/me' ? {} : []), { status: 200 })),
    ))
    const onDone = vi.fn()
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <PlannedItemDialog categories={categories} item={rate} month="2026-12" onClose={() => {}} onDone={onDone} />
      </QueryClientProvider>,
    )
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(onDone).toHaveBeenCalled())
    return onDone.mock.calls[0][0] as unknown
  }

  it('names it after another account and has the way to it', async () => {
    expect(await change({ ...rate, accountId: 2 }, 9)).toEqual({
      text: 'Gespeichert. Die Buchung im Dezember 2026 bleibt unverändert.',
      link: { label: 'Buchung ansehen', href: '#/transaktionen?von=2026-12-01&bis=2026-12-31&konto=1' },
    })
  })

  it.each([
    ['without a booking', { ...rate, accountId: 2 }, null],
    ['when only the name is new', { ...rate, name: 'Rate' }, 9],
  ])('says nothing about it %s', async (_, saved, transactionId) => {
    expect(await change(saved, transactionId)).toBe('Posten gespeichert.')
  })
})

// Decision 144: a Sparrate moves money from one account to another
describe('PlannedItemDialog of a Sparrate', () => {
  const giro = { id: 1, name: 'Girokonto', role: 'EVERYDAY', defaultAccount: true, archived: false }
  const savings = { id: 2, name: 'Tagesgeld', role: 'SAVINGS', defaultAccount: false, archived: false }
  const depot = { id: 3, name: 'Depot A', role: 'DEPOT', defaultAccount: false, archived: false }
  const old = { ...savings, id: 4, name: 'Altes Sparbuch', archived: true }

  function open(accounts: unknown[], edited: PlannedItem | null = null, preset = {}, goals: unknown[] = []) {
    const fetchMock = vi.fn((url: string, init?: RequestInit) =>
      Promise.resolve(
        new Response(JSON.stringify(init?.method === 'POST' || init?.method === 'PUT' ? item({}) : url === '/api/bank-accounts' ? accounts : url === '/api/saving-goals' ? goals : url === '/api/me' ? {} : []), { status: 200 }),
      ),
    )
    vi.stubGlobal('fetch', fetchMock)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <PlannedItemDialog categories={categories} item={edited} month="2026-12" group="SAVING" preset={{ name: 'Notgroschen', amount: 100, ...preset }} onClose={() => {}} onDone={() => {}} />
      </QueryClientProvider>,
    )
    return async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
      const sent = () => fetchMock.mock.calls.find(([url, init]) => !url.includes('past-terms') && (init?.method === 'POST' || init?.method === 'PUT'))
      await waitFor(() => expect(sent()).toBeDefined())
      return JSON.parse(sent()![1]!.body as string)
    }
  }

  it('goes from the default account to the only savings or depot account', async () => {
    const submit = open([giro, savings, old])

    const target = await screen.findByLabelText('Auf Konto')
    await waitFor(() => expect(target).toHaveValue('2'))
    expect(screen.getByLabelText('Von Konto')).toHaveValue('1')
    expect([...target.querySelectorAll('option')].map((o) => o.textContent)).toEqual(['nicht in der App', 'Tagesgeld', '+ Neues Konto …'])
    expect(await submit()).toMatchObject({ saving: true, targetAccountId: 2 })
  })

  it.each([
    ['the first savings account', [depot, savings, { ...savings, id: 5 }], {}, '2'],
    ['a single depot without a savings account', [depot], {}, '3'],
    ['none with several depots', [depot, { ...depot, id: 6 }], {}, ''],
    ['the first depot when it invests', [savings, depot, { ...depot, id: 6 }], { depot: true }, '3'],
    ['the savings account when it invests without a depot', [savings], { depot: true }, '2'],
  ])('suggests %s', async (_, others, preset, expected) => {
    open([giro, ...others], null, preset)

    const target = await screen.findByLabelText('Auf Konto')
    await waitFor(() => expect(target.querySelectorAll('option')).toHaveLength(others.length + 2))
    expect(target).toHaveValue(expected)
  })

  // R98: a goal is optional and lies on the account the Sparrate goes to
  it('names a saving goal on its target account, without one by default', async () => {
    const other = { ...savings, id: 5, name: 'Festgeld' }
    const goals = [{ id: 7, name: 'Urlaub', accountId: 5 }, { id: 8, name: 'Auto', accountId: 2 }]
    const submit = open([giro, savings, other, depot], null, {}, goals)

    const goal = await screen.findByLabelText('Sparziel (optional)')
    expect(goal).toHaveDisplayValue('Ohne')
    expect(goal).not.toHaveTextContent('Urlaub')
    fireEvent.change(goal, { target: { value: '8' } })
    // Another account has other goals
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '5' } })
    expect(screen.getByLabelText('Sparziel (optional)')).toHaveDisplayValue('Ohne')
    fireEvent.change(screen.getByLabelText('Sparziel (optional)'), { target: { value: '7' } })
    expect(await submit()).toMatchObject({ savingGoalId: 7, targetAccountId: 5 })
  })

  it('has no goal when it is invested', async () => {
    const submit = open([giro, savings, depot], null, { depot: true }, [{ id: 7, name: 'Urlaub', accountId: 3 }])

    await waitFor(() => expect(screen.getByLabelText('Auf Konto')).toHaveValue('3'))
    expect(screen.queryByLabelText('Sparziel (optional)')).not.toBeInTheDocument()
    expect(await submit()).toMatchObject({ savingGoalId: null, targetAccountId: 3 })
  })

  it('never offers the source', async () => {
    const submit = open([giro, savings, depot, { ...depot, id: 6 }])

    const target = await screen.findByLabelText('Auf Konto')
    await waitFor(() => expect(target).toHaveValue('2'))
    fireEvent.change(target, { target: { value: '2' } })
    fireEvent.change(screen.getByLabelText('Von Konto'), { target: { value: '2' } })
    expect(target).toHaveValue('')
    expect(target).not.toHaveTextContent('Tagesgeld')
    fireEvent.change(target, { target: { value: '3' } })
    expect(await submit()).toMatchObject({ accountId: 2, targetAccountId: 3 })
  })

  it('shows a saved Sparrate without target as it is', async () => {
    const submit = open([giro, savings], item({ group: 'SAVING', saving: true, categoryId: null, targetAccountId: null }))

    const target = await screen.findByLabelText('Auf Konto')
    await waitFor(() => expect(target).toHaveTextContent('Tagesgeld'))
    expect(target).toHaveValue('')
    expect(target).toHaveDisplayValue('nicht in der App')
    expect(await submit()).toMatchObject({ targetAccountId: null })
  })

  // The setup entered the savings account as the source before
  it('takes the savings account as the target when it stops being the source', async () => {
    const wrong = item({ group: 'SAVING', saving: true, categoryId: null, accountId: 2, targetAccountId: null })
    const submit = open([giro, savings, depot], wrong)

    const target = await screen.findByLabelText('Auf Konto')
    await waitFor(() => expect(target).toHaveTextContent('Depot A'))
    expect(target).toHaveValue('')
    fireEvent.change(screen.getByLabelText('Von Konto'), { target: { value: '3' } })
    expect(target).toHaveValue('')
    fireEvent.change(screen.getByLabelText('Von Konto'), { target: { value: '1' } })
    expect(target).toHaveValue('2')
    expect(await submit()).toMatchObject({ accountId: 1, targetAccountId: 2 })
  })

  it.each(['3', ''])('keeps the target the user chose (%s) when the source changes', async (chosen) => {
    const wrong = item({ group: 'SAVING', saving: true, categoryId: null, accountId: 2, targetAccountId: null })
    open([giro, savings, depot], wrong)

    const target = await screen.findByLabelText('Auf Konto')
    await waitFor(() => expect(target).toHaveTextContent('Depot A'))
    fireEvent.change(target, { target: { value: '3' } })
    fireEvent.change(target, { target: { value: chosen } })
    fireEvent.change(screen.getByLabelText('Von Konto'), { target: { value: '1' } })
    expect(target).toHaveValue(chosen)
  })
})
