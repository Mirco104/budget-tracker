import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { SavingGoal, SavingGoalPreview } from '../api/types'
import { SavingGoalDialog } from './SavingGoalDialog'

// Fictional values, shaped like the backend responses.
const accounts = [
  { id: 1, name: 'Girokonto', role: 'EVERYDAY', defaultAccount: true, archived: false },
  { id: 3, name: 'Depot A', role: 'DEPOT', defaultAccount: false, archived: false },
  { id: 4, name: 'Tagesgeld', role: 'SAVINGS', defaultAccount: false, archived: false },
]
const holiday: SavingGoal = {
  id: 7, name: 'Urlaub', targetAmount: 1800, targetDate: '2027-07-15', accountId: 4, accountName: 'Tagesgeld', reserved: 680,
}
const fits: SavingGoalPreview = { free: 700, most: 1380, neededMonthly: 160, reached: false }

function renderDialog({ goal = null, preview = fits, answer = [200, holiday] }: {
  goal?: SavingGoal | null
  preview?: SavingGoalPreview
  answer?: [number, unknown]
} = {}) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const [status, body] =
      url === '/api/saving-goals/preview' ? [200, preview] : init?.method ? answer : [200, url === '/api/bank-accounts' ? accounts : []]
    return Promise.resolve(new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }))
  })
  vi.stubGlobal('fetch', fetchMock)
  const onDone = vi.fn()
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <SavingGoalDialog goal={goal} onClose={() => {}} onDone={onDone} />
    </QueryClientProvider>,
  )
  const bodies = (path: string) =>
    fetchMock.mock.calls.filter(([url, init]) => url === path && init?.method).map(([, init]) => ({
      method: init?.method, body: JSON.parse(String(init?.body ?? 'null')) as unknown,
    }))
  return { bodies, onDone }
}

const type = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })
const save = () => fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
/** Amounts have a no-break space before the euro sign. */
const textOf = (element: Element) => element.textContent.replace(/\u00a0/g, ' ')

afterEach(() => vi.unstubAllGlobals())

describe('SavingGoalDialog (R98)', () => {
  it('creates a goal on the savings account and says what stays free', async () => {
    const { bodies, onDone } = renderDialog()
    await waitFor(() => expect(screen.getByLabelText('Konto')).toHaveValue('4'))
    // Money lies on no depot
    expect(screen.queryByRole('option', { name: 'Depot A' })).not.toBeInTheDocument()
    type('Name', 'Urlaub')
    type('Heute reserviert', '680')
    type('Zielbetrag (optional)', '1.800')
    type('Zieldatum (optional)', '2027-02')
    expect(textOf(await screen.findByText(/^Danach frei/))).toBe('Danach frei auf Tagesgeld: 700,00 €')
    expect(textOf(await screen.findByText(/erforderlich/))).toBe('160,00 € monatlich erforderlich bis Februar 2027')
    save()

    await waitFor(() => expect(onDone).toHaveBeenCalledWith('Sparziel gespeichert.'))
    const input = { accountId: 4, reserved: 680, targetAmount: 1800, targetDate: '2027-02-28' }
    expect(bodies('/api/saving-goals')).toEqual([{ method: 'POST', body: { name: 'Urlaub', ...input } }])
    expect(bodies('/api/saving-goals/preview').at(-1)?.body).toEqual({ id: null, ...input })
  })

  // R102: no more than what is there
  it('names what is free at most and does not save more', async () => {
    renderDialog({ goal: holiday, preview: { free: -120, most: 560, neededMonthly: null, reached: true } })
    expect(textOf(await screen.findByText(/^Höchstens/))).toBe('Höchstens 560,00 € auf Tagesgeld frei')
    expect(screen.getByRole('button', { name: 'Speichern' })).toBeDisabled()
    expect(screen.queryByText(/erforderlich/)).not.toBeInTheDocument()
  })

  it('changes a goal and keeps the day of its date', async () => {
    const { bodies } = renderDialog({ goal: holiday, preview: { free: null, most: null, neededMonthly: null, reached: false } })
    await screen.findByRole('option', { name: 'Tagesgeld' })
    expect(screen.getByRole('dialog', { name: 'Urlaub' })).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Konto'), { target: { value: '' } })
    type('Zielbetrag (optional)', '')
    save()

    await waitFor(() => expect(bodies('/api/saving-goals/7')).toHaveLength(1))
    expect(bodies('/api/saving-goals/7')[0]).toEqual({
      method: 'PUT', body: { name: 'Urlaub', accountId: null, reserved: 680, targetAmount: null, targetDate: '2027-07-15' },
    })
    // Money outside the app has no limit
    expect(screen.queryByText(/^Danach frei/)).not.toBeInTheDocument()
  })

  it('says what is wrong and saves nothing', async () => {
    const { bodies } = renderDialog()
    await screen.findByRole('option', { name: 'Tagesgeld' })
    save()
    expect(screen.getByRole('alert')).toHaveTextContent('Der Name ist Pflicht.')
    type('Name', 'Urlaub')
    type('Heute reserviert', '-5')
    save()
    expect(screen.getByRole('alert')).toHaveTextContent('Bitte einen Betrag wie 1.234,56 eingeben.')
    expect(bodies('/api/saving-goals')).toEqual([])
  })

  it('deletes a goal after asking once more and says what is free again', async () => {
    const { bodies, onDone } = renderDialog({ goal: holiday, answer: [200, { freed: 680, accountName: 'Tagesgeld' }] })
    fireEvent.click(await screen.findByRole('button', { name: 'Löschen' }))
    expect(bodies('/api/saving-goals/7')).toEqual([])
    fireEvent.click(screen.getByRole('button', { name: 'Endgültig löschen' }))

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(String(onDone.mock.calls[0][0]).replace(/\u00a0/g, ' ')).toBe('680,00 € sind wieder frei.')
    expect(bodies('/api/saving-goals/7')).toEqual([{ method: 'DELETE', body: null }])
  })
})
