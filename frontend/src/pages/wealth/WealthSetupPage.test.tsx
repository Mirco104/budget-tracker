import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../../App'

const holding = { assetId: 7, name: 'Welt-ETF', assetClass: 'ETF', priceMode: 'MANUAL', units: 12.5, averagePrice: 80, price: 98 }
const depot = { accountId: 3, name: 'Depot A', cash: 120, stateDate: null, total: 1345, totalDate: null, holdings: [holding] }
const account = { id: 3, name: 'Depot A', role: 'DEPOT', bank: 'Musterbank', archived: false, balance: 120 }
const share = { assetId: 7, assetName: 'Welt-ETF', sri: 4, amount: 250, aboutUnits: null }
const rate = { itemKey: 'k-2', name: 'Notgroschen', accountId: 1, accountName: 'Girokonto', rate: 150, monthly: 150, rhythmUnit: 'MONTH', rhythmCount: 1, anchorDate: '2026-01-01', changesFrom: null, next: null }
const plan = { ...rate, itemKey: 'k-1', name: 'Sparplan Welt', rate: 250, monthly: 250, split: [share], open: 0, runs: [], depotAccountId: 3, depotName: 'Depot A', nextDate: null, startsFrom: null, until: null }
const bank = { bankId: 5, bank: 'Musterbank', order: 400, broker: 12, brokerDate: '2026-12-01' }

type Handler = (url: string, init?: RequestInit) => [number, unknown] | undefined

/** The whole app with a user whose setup of the wealth part is open; empty has nothing yet. */
function renderSetup(hash: string, { level = 'HOLDINGS', empty = false, handler }: { level?: string; empty?: boolean; handler?: Handler } = {}) {
  window.location.hash = hash
  const me = { id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage: 4, setupDone: true, wealthLevel: level, wealthSetupDone: false }
  const wealth = {
    date: '2026-12-28', netWorth: 6345, accounts: 5000, depots: 1225, realAssets: 0, debts: 0, accountList: [], realAssetList: [], debtList: [],
    depotList: empty ? [] : [{ accountId: 3, name: 'Depot A', cash: 120, value: 1225, positions: [{ position: { id: 7, value: 1225, sri: 4 }, share: 100 }] }],
  }
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const own = handler?.(url, init)
    const status = own?.[0] ?? 200
    let body: unknown = own ? own[1] : []
    if (!own) {
      if (url === '/api/account/wealth-setup') body = Object.assign(me, { wealthSetupDone: (JSON.parse(String(init?.body)) as { done: boolean }).done })
      else if (url === '/api/account/wealth-level') body = Object.assign(me, { wealthLevel: (JSON.parse(String(init?.body)) as { level: string }).level })
      else if (url === '/api/auth/me') body = me
      else if (url === '/api/wealth') body = wealth
      else if (url.startsWith('/api/depots/state')) body = { due: true, lastDate: null, depots: empty ? [] : [depot] }
      else if (url.startsWith('/api/tax')) body = { year: 2026, allowance: 1000, banks: empty ? [] : [bank], orders: empty ? 0 : 400, aboveAllowance: false, accountsWithoutBank: false }
      else if (url === '/api/accounts') body = empty ? [] : [{ role: 'DEPOT', total: 120, accounts: [account] }]
      else if (url === '/api/savings-plans/flow') body = { rate: 400, plans: 250, accounts: 150, reserves: 0, planList: empty ? [] : [{}], accountList: empty ? [] : [{ itemKey: 'k-2', itemId: 2, name: 'Notgroschen', monthly: 150, goalName: null, fromAccount: 'Girokonto', toAccount: 'Tagesgeld A' }], reserveList: [] }
      else if (url.startsWith('/api/plan?')) body = { items: [rate] }
      else if (url === '/api/savings-plans') body = empty ? [] : [plan]
      else if (url === '/api/quote-sources') body = { crypto: false, securities: false }
    }
    return Promise.resolve(new Response(JSON.stringify(body), { status }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <App />
    </QueryClientProvider>,
  )
  const sent = (url: string) =>
    fetchMock.mock.calls.filter(([u, init]) => u === url && init?.method === 'PUT').map(([, init]) => JSON.parse(String(init?.body)) as unknown)
  return { sent }
}

const type = (element: HTMLElement, value: string) => fireEvent.change(element, { target: { value } })
const next = (name = 'Weiter') => fireEvent.click(screen.getByRole('button', { name }))
const title = (name: string) => screen.findByRole('heading', { level: 1, name })

beforeEach(() => window.sessionStorage.clear())
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

describe('WealthSetupPage (R85, US50)', () => {
  it('stands in for every page of the wealth part until it is done, the budget stays', async () => {
    renderSetup('#/vermoegen/depots')
    expect(await title('Dein Vermögen einrichten')).toBeInTheDocument()
    expect(window.location.hash).toBe('#/vermoegen/einrichtung')
    expect(screen.queryByRole('navigation', { name: 'Hauptnavigation' })).not.toBeInTheDocument()

    window.location.hash = '#/uebersicht'
    expect(await title('Übersicht')).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Hauptnavigation' })).toBeInTheDocument()
  })

  it('goes through all steps with what is there already and ends on the overview', async () => {
    const { sent } = renderSetup('#/vermoegen')
    await title('Dein Vermögen einrichten')
    next()
    await title('Wie genau willst du dein Vermögen verfolgen?')
    next()
    await title('Wo liegen deine Anlagen?')
    expect(screen.getByText(/Guthaben 120,00/)).toBeInTheDocument()
    next()
    await title('Was liegt heute im Depot?')
    expect(screen.getByText('12,5 Stück · Ø 80,00 €', { normalizer: (t) => t.replace(/\u00a0/g, ' ') })).toBeInTheDocument()
    next()
    await title('Sachwerte und Schulden')
    next('Weiter ohne')
    await title('Was investierst du regelmäßig?')
    expect(await screen.findByRole('button', { name: 'Sparplan Welt ändern' })).toBeInTheDocument()
    // R118: only savings plans, no Sparrate that stays on an account
    expect(screen.queryByText('Notgroschen')).not.toBeInTheDocument()
    next()
    await title(`Freistellungsaufträge ${new Date().getFullYear()}`)
    next()
    await title('Fertig')
    next('Einrichtung abschließen')

    expect(await title('Vermögen')).toBeInTheDocument()
    expect(screen.getByText('Einrichtung abgeschlossen.')).toBeInTheDocument()
    expect(sent('/api/account/wealth-setup')).toEqual([{ done: true }])
    // Nothing was touched, so nothing was saved
    expect(sent(`/api/tax/${new Date().getFullYear()}`)).toEqual([])
  })

  // R118: a Sparrate keeps its rhythm, day and account; only the amount and the split are asked for
  it('creates a savings plan from a Sparrate and from a new one', async () => {
    const item = { ...rate, id: 2, group: 'SAVING', amount: -150, monthlyShare: 150, anchorDate: '2026-01-05', validFrom: '2026-01-01' }
    const posted: unknown[] = []
    renderSetup('#/vermoegen/einrichtung/sparplaene', {
      handler: (url, init) => {
        if (url === '/api/savings-plans' && init?.method === 'POST') {
          posted.push(JSON.parse(String(init.body)))
          return [200, [plan]]
        }
        return url.startsWith('/api/plan?')
          ? [200, { items: [item] }]
          : url === '/api/bank-accounts'
            ? [200, [{ id: 1, name: 'Girokonto', role: 'EVERYDAY', defaultAccount: true, archived: false }, { ...account, defaultAccount: false }]]
            : undefined
      },
    })
    fireEvent.click(await screen.findByRole('button', { name: '+ Sparplan' }))
    let dialog = await screen.findByRole('dialog', { name: 'Sparplan anlegen' })
    expect(within(dialog).getByRole('group', { name: 'Welche Sparrate investierst du?' })).toBeInTheDocument()
    expect(await within(dialog).findByText('monatlich am 5. · Girokonto → Depot A')).toBeInTheDocument()
    for (const label of ['Wie oft', 'Tag im Monat', 'Von Konto', 'In Depot']) {
      expect(within(dialog).queryByLabelText(label)).not.toBeInTheDocument()
    }
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(posted).toHaveLength(1))
    expect(posted[0]).toMatchObject({ itemKey: 'k-2', name: 'Notgroschen', amount: 150, anchorDate: '2026-01-05', accountId: 1, depotAccountId: 3 })

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '+ Sparplan' }))
    dialog = await screen.findByRole('dialog', { name: 'Sparplan anlegen' })
    fireEvent.click(within(dialog).getByRole('radio', { name: /^Neue Sparrate/ }))
    type(within(dialog).getByLabelText('Betrag'), '80')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(posted).toHaveLength(2))
    expect(posted[1]).toMatchObject({ itemKey: null, name: 'Sparplan', amount: 80, rhythmUnit: 'MONTH', rhythmCount: 1, accountId: 1 })
  })

  it('has no step for the assets with Gesamtwert and asks for the value of each depot', async () => {
    let refused = true
    const { sent } = renderSetup('#/vermoegen/einrichtung/genauigkeit', {
      handler: (url) => (url === '/api/depots/state/totals' && refused ? [400, { status: 400, errors: [{ field: 'depots[0].total', message: 'Zu groß.' }] }] : undefined),
    })
    fireEvent.click(await screen.findByRole('radio', { name: 'Gesamtwert' }))
    await waitFor(() => expect(screen.queryByText('Anlagen')).not.toBeInTheDocument())
    expect(sent('/api/account/wealth-level')).toEqual([{ level: 'TOTAL' }])
    next()
    const value = await screen.findByLabelText('Gesamtwert mit Guthaben Depot A')
    expect(value).toHaveValue('1.345,00')

    type(value, '1400.50')
    next()
    expect(await screen.findByRole('alert')).toHaveTextContent('Bitte den Gesamtwert von Depot A eintragen')
    type(value, '1.400,50')
    next()
    expect(await screen.findByText('Depot A: Zu groß.')).toBeInTheDocument()
    expect(value).toHaveValue('1.400,50')

    refused = false
    // Also going back saves
    next('Zurück')
    await title('Wie genau willst du dein Vermögen verfolgen?')
    expect(sent('/api/depots/state/totals').at(-1)).toMatchObject({ depots: [{ accountId: 3, total: 1400.5 }] })
  })

  it('confirms the shown value of each depot once with Weiter, not with Zurück', async () => {
    const shown = { ...depot, totalDate: null as string | null }
    const { sent } = renderSetup('#/vermoegen/einrichtung/depots', {
      level: 'TOTAL',
      handler: (url, init) => {
        if (!url.startsWith('/api/depots/state')) return undefined
        if (init?.method === 'PUT') shown.totalDate = (JSON.parse(String(init.body)) as { date: string }).date
        return [200, { due: shown.totalDate === null, lastDate: shown.totalDate, depots: [{ ...shown }, { ...depot, accountId: 4, name: 'Depot B', total: null }] }]
      },
    })
    await screen.findByLabelText('Gesamtwert mit Guthaben Depot A')
    next('Zurück')
    await title('Wie genau willst du dein Vermögen verfolgen?')
    expect(sent('/api/depots/state/totals')).toEqual([])

    for (let round = 0; round < 2; round++) {
      next()
      await title('Wo liegen deine Anlagen?')
      next()
      await title('Sachwerte und Schulden')
      next('Zurück')
      await title('Wo liegen deine Anlagen?')
      next('Zurück')
      await title('Wie genau willst du dein Vermögen verfolgen?')
    }
    // Depot B has no value yet and stays without one
    expect(sent('/api/depots/state/totals')).toEqual([expect.objectContaining({ depots: [{ accountId: 3, total: 1345 }] })])
  })

  it('names the cash of the depots once and leaves out archived depots on the last page', async () => {
    const giro = { id: 1, name: 'Girokonto', role: 'EVERYDAY', balance: 5000 }
    const old = { accountId: 9, name: 'Altes Depot', cash: 0, value: 0, positions: [] }
    renderSetup('#/vermoegen/einrichtung/fertig', {
      handler: (url) =>
        url === '/api/wealth'
          ? [200, {
              date: '2026-12-28', netWorth: 6345, accounts: 5120, depots: 1225, realAssets: 0, debts: 0, realAssetList: [], debtList: [],
              accountList: [giro, { id: 3, name: 'Depot A', role: 'DEPOT', balance: 120 }, { id: 9, name: 'Altes Depot', role: 'DEPOT', balance: 0 }],
              depotList: [{ accountId: 3, name: 'Depot A', cash: 120, value: 1225, positions: [{ position: { id: 7, value: 1225, sri: 4 }, share: 100 }] }, old],
            }]
          : undefined,
    })
    await title('Fertig')
    const text = document.body.textContent.replace(/\u00a0/g, ' ')
    expect(text).toContain('mit 5.000,00 € auf deinen Konten')
    expect(text).toContain('Depots1 · Guthaben120,00 €')
  })

  // Decision 141
  it('names the button of a depot with holdings and its dialog "Bestand ändern"', async () => {
    renderSetup('#/vermoegen/einrichtung/anlagen')
    fireEvent.click(await screen.findByRole('button', { name: 'Bestand ändern: Depot A' }))
    expect(await screen.findByRole('dialog', { name: 'Bestand ändern' })).toBeInTheDocument()
  })

  it('opens the account of a depot without a bank at the bank', async () => {
    renderSetup('#/vermoegen/einrichtung/freistellungsauftrag', {
      handler: (url) => (url === '/api/bank-accounts' ? [200, [{ id: 3, name: 'Depot A', bankId: null, archived: false, used: true }]] : undefined),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Depot A bank wählen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Konto Depot A' })
    expect(within(dialog).getByLabelText('Bank')).toHaveFocus()
  })

  it.each([
    ['anlagen', 'Ø Kaufkurs'],
    ['sachwerte', 'Sachwerte'],
    ['sparplaene', 'Auf Konten'],
    ['freistellungsauftrag', 'Pauschbetrag'],
  ])('explains the words of the step %s', async (step, term) => {
    renderSetup(`#/vermoegen/einrichtung/${step}`)
    const more = (await screen.findByText('Mehr dazu')).closest('details')
    expect(within(more as HTMLElement).getByText(term)).toBeInTheDocument()
  })

  it('shows the average price of a cheap coin', async () => {
    const coin = { ...depot, holdings: [{ ...holding, averagePrice: 0.0000123 }] }
    renderSetup('#/vermoegen/einrichtung/anlagen', {
      handler: (url) => (url.startsWith('/api/depots/state') ? [200, { due: true, lastDate: null, depots: [coin] }] : undefined),
    })
    expect(await screen.findByText(/Ø 0,000012/)).toBeInTheDocument()
  })

  it('shows a failed end only where it was tried', async () => {
    renderSetup('#/vermoegen/einrichtung/fertig', { handler: (url) => (url === '/api/account/wealth-setup' ? [500, { status: 500 }] : undefined) })
    await title('Fertig')
    next('Einrichtung abschließen')
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    next('Zurück')
    await title(`Freistellungsaufträge ${new Date().getFullYear()}`)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('leads the focus to the heading of the new step', async () => {
    renderSetup('#/vermoegen/einrichtung')
    expect(await title('Dein Vermögen einrichten')).not.toHaveFocus()
    next()
    const heading = await title('Wie genau willst du dein Vermögen verfolgen?')
    await waitFor(() => expect(heading).toHaveFocus())
  })

  it('saves the orders and keeps what the broker said', async () => {
    const { sent } = renderSetup('#/vermoegen/einrichtung/freistellungsauftrag')
    type(await screen.findByLabelText('Auftrag Musterbank'), '1.100')
    expect(screen.getByRole('status')).toHaveTextContent('zu viel verteilt')
    type(screen.getByLabelText('Pauschbetrag'), '2000')
    expect(screen.getByRole('status')).toHaveTextContent(/1\.100,00.€ von 2\.000,00.€ verteilt/)
    next()
    await title('Fertig')
    expect(sent(`/api/tax/${new Date().getFullYear()}`)).toEqual([
      { allowance: 2000, orders: [{ bankId: 5, amount: 1100, brokerUsed: 12, brokerDate: '2026-12-01' }] },
    ])
  })

  it('opens the step of the address again and keeps the steps so far reachable', async () => {
    renderSetup('#/vermoegen/einrichtung/sachwerte')
    await title('Sachwerte und Schulden')
    next('Weiter ohne')
    await title('Was investierst du regelmäßig?')
    cleanup()

    renderSetup('#/vermoegen/einrichtung/depots')
    await title('Wo liegen deine Anlagen?')
    fireEvent.click(screen.getByRole('link', { name: 'Sparpläne' }))
    expect(await title('Was investierst du regelmäßig?')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Fertig' })).not.toBeInTheDocument()
  })

  it('starts empty and can wait', async () => {
    const { sent } = renderSetup('#/vermoegen/einrichtung/anlagen', { empty: true })
    await title('Was liegt heute im Depot?')
    expect(screen.queryByRole('button', { name: /^Bestand eintragen/ })).not.toBeInTheDocument()
    window.location.hash = '#/vermoegen/einrichtung'
    await title('Dein Vermögen einrichten')
    fireEvent.click(within(document.body).getByRole('button', { name: 'Später einrichten' }))

    expect(await title('Vermögen')).toBeInTheDocument()
    expect(screen.getByText('Die Einrichtung findest du in den Einstellungen.')).toBeInTheDocument()
    expect(sent('/api/account/wealth-setup')).toEqual([{ done: true }])
  })

  // R110: accounts and the cash of depots without a balance, asked in their rows
  it('asks for missing balances in the step Depots', async () => {
    const posted: unknown[] = []
    renderSetup('#/vermoegen/einrichtung/depots', {
      handler: (url, init) => {
        if (url === '/api/accounts') {
          return [200, [{ role: 'EVERYDAY', total: 0, accounts: [{ ...account, id: 1, name: 'Girokonto', role: 'EVERYDAY', statementDate: null, balanceMissing: true }] },
            { role: 'DEPOT', total: 120, accounts: [{ ...account, statementDate: null }] }]]
        }
        if (url.endsWith('/balances')) {
          posted.push([url, (JSON.parse(String(init?.body)) as { amount: number }).amount])
          return [200, { appBalance: 0, bankBalance: 0, difference: 0, start: true }]
        }
        return undefined
      },
    })
    type(await screen.findByLabelText('Kontostand heute Girokonto'), 'abc')
    next()
    expect(await screen.findByText('Bitte den Kontostand von Girokonto eintragen, z. B. 1.250,00.')).toBeInTheDocument()
    type(screen.getByLabelText('Kontostand heute Girokonto'), '900')
    type(screen.getByLabelText('Guthaben heute Depot A'), 'abc')
    next()
    expect(await screen.findByText('Bitte das Guthaben von Depot A eintragen, z. B. 1.250,00.')).toBeInTheDocument()
    type(screen.getByLabelText('Guthaben heute Depot A'), '35')
    next()
    await title('Was liegt heute im Depot?')
    expect(posted).toEqual([['/api/bank-accounts/1/balances', 900], ['/api/bank-accounts/3/balances', 35]])
  })
})
