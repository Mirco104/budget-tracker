import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { SavingsPlansPage } from './SavingsPlansPage'

const plan = {
  itemKey: 'k-1',
  name: 'Sparplan Welt',
  accountName: 'Girokonto',
  rate: 250,
  monthly: 250,
  splitFrom: '2026-10',
  split: [{ assetId: 7, assetName: 'Welt-ETF', sri: 4, amount: 200, aboutUnits: 2.04 }],
  open: 50,
  depotAccountId: 3,
  depotName: 'Depot A',
  runs: [
    { month: '2026-12', date: '2026-12-01', state: 'OPEN', shares: [{ assetId: 7, assetName: 'Welt-ETF', sri: 4, amount: 200, aboutUnits: 2.04 }], shortfall: 120 },
    { month: '2026-11', date: '2026-11-02', state: 'DONE', shares: [], shortfall: null },
    { month: '2026-10', date: '2026-10-01', state: 'SKIPPED', shares: [], shortfall: null },
  ],
}

const flow = {
  rate: 390,
  plans: 250,
  pots: 60,
  free: 80,
  planList: [{ itemKey: 'k-1', name: 'Sparplan Welt', monthly: 250, parts: [{ assetId: 7, name: 'Welt-ETF', monthly: 200 }], open: 50 }],
  potList: [
    { key: 'G:1', name: 'Notgroschen', kind: 'GOAL', monthly: 60, balance: 1500, goal: 3000 },
    { key: 'R:2', name: 'Auto-Rücklage', kind: 'RESERVE', monthly: 0, balance: 400, goal: null },
  ],
}

function renderPage() {
  const fetchMock = vi.fn((url: string) => {
    const body =
      url === '/api/savings-plans/flow'
        ? flow
        : url === '/api/savings-plans' || url.startsWith('/api/savings-plans/')
          ? [plan]
          : url === '/api/assets'
            ? []
            : null
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } }))
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <SavingsPlansPage />
    </QueryClientProvider>,
  )
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('SavingsPlansPage', () => {
  it('shows the split with its open rest and the runs', async () => {
    renderPage()

    expect(await screen.findByText('Sparplan Welt')).toBeInTheDocument()
    expect(screen.getAllByText('Welt-ETF').length).toBeGreaterThan(0)
    expect(screen.getByText('50,00 €')).toBeInTheDocument()
    // Decision 134: one word for the rest of a savings plan
    expect(screen.getAllByText('offen').length).toBeGreaterThan(0)
    expect(screen.queryByText('noch frei')).not.toBeInTheDocument()
    expect(screen.getByText(/: ausgeführt$/)).toBeInTheDocument()
    expect(screen.getByText('Sparplan Welt am 01.12.2026 ausgeführt?')).toBeInTheDocument()
    // R69: the depot cash is not enough for the open run
    expect(screen.getByText('Im Depot fehlen 120,00 €')).toBeInTheDocument()
  })

  it('does not take an asset out of the plan for an unreadable amount', async () => {
    const fetchMock = renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Sparplan ändern' }))
    const dialog = await screen.findByRole('dialog', { name: 'Sparplan ändern' })
    fireEvent.change(within(dialog).getByPlaceholderText('0,00'), { target: { value: '150 Euro' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Bitte Beträge wie 1.234,56 eingeben.')
    expect(fetchMock.mock.calls.some(([url]) => url.startsWith('/api/savings-plans/k-1'))).toBe(false)
  })

  it('confirms a run with the units of the statement', async () => {
    const fetchMock = renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Bestätigen' }))
    // R65: the estimate is a hint, never a value
    expect(screen.getByLabelText('Stück Welt-ETF')).toHaveValue('')
    expect(screen.getByText('ca. 2,04 im Tagesschnitt')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Käufe anlegen' }))
    expect(screen.getByText('Bitte für jede Anlage die Stück eintragen.')).toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url]) => url === '/api/savings-plans/k-1/runs')).toBe(false)
    expect(screen.getByText('Im Depot fehlen 120,00 €. Fehlt die Umbuchung ins Depot?')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Stück Welt-ETF'), { target: { value: '2,051' } })
    fireEvent.click(screen.getByRole('button', { name: 'Käufe anlegen' }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/savings-plans/k-1/runs')).toBe(true))
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/savings-plans/k-1/runs') as unknown as [string, RequestInit]
    expect(JSON.parse(String(call[1].body))).toEqual({ month: '2026-12', state: 'DONE', buys: [{ assetId: 7, units: 2.051 }] })
  })

  it('opens a skipped month again', async () => {
    const fetchMock = renderPage()

    fireEvent.click(await screen.findByRole('button', { name: 'Ausgesetzt im Oktober 2026 rückgängig machen' }))

    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/savings-plans/k-1/runs/2026-10-01',
        expect.objectContaining({ method: 'DELETE' }),
      ),
    )
  })

  it('shows the Sparrate of the plan and the Spartöpfe with their goal', async () => {
    renderPage()

    expect(await screen.findByText(/Sparen im Plan:/)).toBeInTheDocument()
    expect(screen.getByText('390,00 €')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Spartöpfe' })).toBeInTheDocument()
    expect(screen.getByText('Sparziel')).toBeInTheDocument()
    expect(screen.getByText('Rücklage')).toBeInTheDocument()
    expect(screen.getByText('50 % von 3.000,00 €')).toBeInTheDocument()
    // R69: the depot of the saving item
    expect(screen.getByText(/in Depot A/)).toBeInTheDocument()
  })
})
