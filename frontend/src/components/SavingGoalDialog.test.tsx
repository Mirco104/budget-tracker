import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SavingGoal } from '../api/types'
import { SavingGoalDialog } from './SavingGoalDialog'

// Fictional values, shaped like the backend responses.
const accounts = [
  { id: 1, name: 'Girokonto', role: 'EVERYDAY', defaultAccount: true, archived: false },
  { id: 2, name: 'Gemeinschaftskonto', role: 'EVERYDAY', defaultAccount: false, archived: false },
  { id: 4, name: 'Tagesgeld', role: 'SAVINGS', defaultAccount: false, archived: false },
  { id: 5, name: 'Festgeld', role: 'SAVINGS', defaultAccount: false, archived: false },
]
const holiday: SavingGoal = {
  id: 7, name: 'Urlaub', targetAmount: 1800, targetDate: '2027-07-01', accountId: 4, accountName: 'Tagesgeld', saved: 680,
  rate: { itemId: 3, itemKey: 'k', amount: 100, monthly: 100, rhythmUnit: 'MONTH', rhythmCount: 1, day: 5, fromAccountId: 1, editable: true, changesFrom: null, investedFrom: null },
  neededMonthly: 160, reachedMonth: '2027-11', reached: false,
}

function renderDialog(goal: SavingGoal | null = null, answer: [number, unknown] = [200, { ...holiday, rateFrom: null }]) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const [status, body] = init?.method ? answer : [200, url === '/api/bank-accounts' ? accounts : []]
    return Promise.resolve(new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }))
  })
  vi.stubGlobal('fetch', fetchMock)
  const [onSaved, onDeleted] = [vi.fn(), vi.fn()]
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <SavingGoalDialog goal={goal} onClose={() => {}} onSaved={onSaved} onDeleted={onDeleted} />
    </QueryClientProvider>,
  )
  const sent = () => {
    const call = fetchMock.mock.calls.find(([, init]) => init?.method)
    return call && { method: call[1]?.method, url: call[0], body: JSON.parse(String(call[1]?.body ?? 'null')) as unknown }
  }
  return { sent, onSaved, onDeleted }
}

const type = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })
const save = () => fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
const accountsLoaded = () => screen.findAllByRole('option', { name: 'Tagesgeld' })

beforeEach(() => vi.useFakeTimers({ now: new Date('2026-12-29T12:00:00'), toFake: ['Date'] }))
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('SavingGoalDialog (R87)', () => {
  it('creates a goal with its Sparrate, taking over what is needed', async () => {
    const { sent, onSaved } = renderDialog()
    await accountsLoaded()
    type('Name', 'Urlaub')
    type('Zielbetrag (optional)', '1.800')
    type('Schon gespart', '680')
    expect(screen.queryByRole('button', { name: /übernehmen/ })).not.toBeInTheDocument()
    type('Bis wann (optional)', '2027-07-01')
    fireEvent.click(screen.getByRole('button', { name: /^160,00\s€ nötig, übernehmen$/ }))
    expect(screen.getByLabelText('Jeden Monat')).toHaveValue('160,00')
    expect(screen.queryByRole('button', { name: /übernehmen/ })).not.toBeInTheDocument()
    type('Tag im Monat', '5')
    save()

    await waitFor(() => expect(onSaved).toHaveBeenCalledWith(expect.anything(), 'Sparziel gespeichert.'))
    expect(sent()).toEqual({
      method: 'POST',
      url: '/api/saving-goals',
      body: {
        name: 'Urlaub', targetAmount: 1800, targetDate: '2027-07-01', accountId: 4, opening: 680,
        rate: { amount: 160, day: 5, fromAccountId: 1 },
      },
    })
  })

  it('lets a goal without a Sparrate lie on any account, one with a Sparrate only on a savings account', async () => {
    renderDialog()
    await accountsLoaded()
    const names = () => within(screen.getByLabelText('Auf Konto')).getAllByRole('option').map((o) => o.textContent)
    expect(names()).toEqual(expect.arrayContaining(['nicht in der App', 'Girokonto', 'Gemeinschaftskonto', 'Tagesgeld']))
    type('Auf Konto', '1')
    type('Jeden Monat', '50')
    expect(names()).toEqual(expect.not.arrayContaining(['Girokonto']))
    expect(names()).toEqual(expect.not.arrayContaining(['Gemeinschaftskonto']))
    expect(screen.getByLabelText('Auf Konto')).toHaveValue('4')
  })

  it('takes a Sparrate back that is invested later (R80)', async () => {
    const { sent, onSaved } = renderDialog({ ...holiday, rate: { ...holiday.rate!, editable: false, investedFrom: '2027-01' } })
    await accountsLoaded()
    expect(screen.getByText('ab Januar 2027 investiert')).toBeInTheDocument()
    expect(screen.queryByLabelText('Jeden Monat')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Nur zur Seite legen' }))

    await waitFor(() => expect(onSaved).toHaveBeenCalledWith(expect.anything(), 'Die Sparrate bleibt beim Sparziel.'))
    expect(sent()).toMatchObject({ method: 'DELETE', url: '/api/savings-plans/k?targetAccountId=4' })
  })

  it('says from when a changed Sparrate counts', async () => {
    renderDialog({ ...holiday, rate: { ...holiday.rate!, amount: 1160, changesFrom: '2027-01' } })
    await accountsLoaded()
    expect(screen.getByLabelText('Jeden Monat')).toHaveValue('1.160,00')
    expect(screen.getByText('Gilt ab Januar 2027')).toBeInTheDocument()
  })

  it('says what is wrong and saves nothing', async () => {
    const { sent } = renderDialog()
    await accountsLoaded()
    save()
    expect(screen.getByRole('alert')).toHaveTextContent('Der Name ist Pflicht.')
    type('Name', 'Urlaub')
    type('Zielbetrag (optional)', 'viel')
    save()
    expect(screen.getByRole('alert')).toHaveTextContent('Bitte einen Betrag wie 1.234,56 eingeben.')
    type('Zielbetrag (optional)', '')
    type('Jeden Monat', '50')
    type('Tag im Monat', '32')
    save()
    expect(screen.getByRole('alert')).toHaveTextContent('Bitte einen Tag von 1 bis 31 eingeben.')
    expect(sent()).toBeUndefined()
  })

  it('changes a goal and says from when the Sparrate counts', async () => {
    const { sent, onSaved } = renderDialog(holiday, [200, { ...holiday, rateFrom: '2027-01' }])
    await accountsLoaded()
    expect(screen.queryByLabelText('Schon gespart')).not.toBeInTheDocument()
    type('Jeden Monat', '')
    save()
    await waitFor(() => expect(onSaved).toHaveBeenCalledWith(expect.anything(), 'Gespeichert. Die Sparrate gilt ab Januar 2027.'))
    expect(sent()).toMatchObject({ method: 'PUT', url: '/api/saving-goals/7', body: { accountId: 4, rate: null } })
  })

  it('shows a Sparrate that is no single monthly item with a link to the Planung', async () => {
    renderDialog({ ...holiday, rate: { ...holiday.rate!, rhythmUnit: 'WEEK', editable: false } })
    await accountsLoaded()
    expect(screen.queryByLabelText('Jeden Monat')).not.toBeInTheDocument()
    expect(screen.getByRole('group', { name: 'Sparrate' })).toHaveTextContent(/100,00\s€ wöchentlich/)
    expect(screen.getByRole('link', { name: 'In der Planung ändern' })).toHaveAttribute('href', '#/planung')
  })

  it('keeps the input after an error of the server', async () => {
    renderDialog(null, [400, { status: 400, detail: 'Das Konto passt nicht.' }])
    await accountsLoaded()
    type('Name', 'Urlaub')
    save()
    expect(await screen.findByRole('alert')).toHaveTextContent('Das Konto passt nicht.')
    expect(screen.getByLabelText('Name')).toHaveValue('Urlaub')
  })
})
