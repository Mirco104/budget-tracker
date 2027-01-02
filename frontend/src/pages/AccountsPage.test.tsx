import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AccountForecast, AccountGroup } from '../api/types'
import { AccountsPage } from './AccountsPage'

// Fictional accounts, shaped like the backend responses.
const groups: AccountGroup[] = [
  {
    role: 'EVERYDAY',
    total: 1250,
    accounts: [
      { id: 1, name: 'Girokonto', iban: null, role: 'EVERYDAY', defaultAccount: true, archived: false, balance: 1250, statementDate: null, statementAmount: null, lowerLimitMode: 'ZERO', lowerLimit: 0, belowLimit: false, bankId: 1, bank: 'Beispielbank' },
      { id: 5, name: 'Bargeld', iban: null, role: 'EVERYDAY', defaultAccount: false, archived: false, balance: 0, statementDate: null, statementAmount: null, lowerLimitMode: 'ZERO', lowerLimit: 0, belowLimit: false },
    ],
  },
  {
    role: 'SAVINGS',
    total: 700,
    accounts: [
      { id: 2, name: 'Tagesgeld', iban: null, role: 'SAVINGS', defaultAccount: false, archived: false, balance: 700, statementDate: '2026-11-01', statementAmount: 690, lowerLimitMode: 'CUSTOM', lowerLimit: 1000, belowLimit: true, bankId: 1, bank: 'Beispielbank' },
    ],
  },
  { role: 'DEPOT', total: 0, accounts: [] },
]

const rate = { itemId: 3, date: '2026-12-15', dueDate: '2026-12-15', name: 'Sparen', amount: 150, tickable: true, booked: false }
const paid = { itemId: 3, itemKey: 'k-3', name: 'Sparen' }
const nothing = { amount: 0, terms: [] }
const forecast: AccountForecast = {
  month: '2026-12',
  total: { today: 1950, monthEnd: 3091, free: 2454.28, accounts: 2, missing: 1, incoming: 150, outgoing: 1099, budgets: 210, reserves: 36.72, goals: 600 },
  accounts: [
    {
      id: 1, name: 'Girokonto', role: 'EVERYDAY', balance: 1250, goals: [],
      forecast: {
        incoming: nothing,
        outgoing: {
          amount: 1099,
          terms: [
            { ...rate, otherAccount: 'Tagesgeld' },
            { itemId: 5, date: '2026-12-20', dueDate: '2026-12-20', name: 'Handy', amount: 15, otherAccount: null, tickable: false, booked: false },
          ],
        },
        budgets: { amount: 210, list: [{ name: 'Lebensmittel', planned: 380, open: 210, itemIds: [7] }] },
        monthEnd: 2541,
        reserves: { amount: 36.72, list: [{ itemKey: 'r-1', name: 'Rundfunkbeitrag', amount: 36.72, payment: 55.08, nextDue: '2027-02-15' }] },
        goals: 0,
        free: 2504.28,
        shortage: null,
      },
    },
    { id: 5, name: 'Bargeld', role: 'EVERYDAY', balance: null, forecast: null, goals: [] },
    {
      id: 2, name: 'Tagesgeld', role: 'SAVINGS', balance: 700,
      goals: [{ id: 4, name: 'Urlaub', amount: 600, targetAmount: 1800, targetDate: '2027-07-31', neededMonthly: 172, reached: false }],
      forecast: {
        incoming: { amount: 150, terms: [{ ...rate, otherAccount: 'Girokonto' }] },
        outgoing: nothing,
        budgets: { amount: 0, list: [] },
        monthEnd: 550,
        reserves: { amount: 0, list: [] },
        goals: 600,
        free: -50,
        shortage: { from: '2026-12-15', lowest: 550, limit: 1000 },
      },
    },
  ],
  outside: [{ id: 9, name: 'Küche', amount: 1200, targetAmount: null, targetDate: null, neededMonthly: null, reached: false }],
}
/** The same once the Sparrate is booked. */
const withoutRate: AccountForecast = {
  ...forecast,
  accounts: forecast.accounts.map((a) => ({
    ...a,
    forecast: a.forecast && {
      ...a.forecast,
      incoming: nothing,
      outgoing: { ...a.forecast.outgoing, terms: a.forecast.outgoing.terms.filter((t) => t.itemId !== 3) },
    },
  })),
}

/** Amounts have a no-break space before the euro sign. */
const textOf = (element: Element) => element.textContent.replace(/\u00a0/g, ' ')

function sentTo(fetchMock: ReturnType<typeof renderPage>, path: string): unknown {
  return JSON.parse(String(fetchMock.mock.calls.find(([url]) => url === path)?.[1]?.body))
}

function renderPage(start = false, handler?: (url: string, init?: RequestInit) => unknown) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    void init
    const method = init?.method ?? 'GET'
    const own = handler?.(url, init)
    if (own !== undefined) {
      return Promise.resolve(new Response(JSON.stringify(own), { status: 200 }))
    }
    if (url.startsWith('/api/bank-accounts/1/balances/') && method === 'DELETE') {
      return Promise.resolve(new Response(null, { status: 204 }))
    }
    if (url === '/api/bank-accounts' && method === 'POST') {
      const created = { id: 4, name: 'Neu', iban: null, defaultAccount: false, archived: false, used: false, role: 'EVERYDAY' }
      return Promise.resolve(new Response(JSON.stringify(created), { status: 200 }))
    }
    const body = url === '/api/accounts'
      ? groups
      : url === '/api/bank-accounts/1/balances' && method === 'GET'
        ? [
            { id: 8, date: '2026-11-10', amount: 1200, appBalance: 1250, difference: -50 },
            { id: 7, date: '2026-11-01', amount: 1000, appBalance: 1000, difference: 0 },
          ]
      : url.startsWith('/api/bank-accounts/1/balances')
        ? { appBalance: 1250, bankBalance: 1200, difference: -50, start }
        : url === '/api/wealth'
          ? { depotList: [] }
        : url === '/api/banks'
          ? [{ id: 1, name: 'Beispielbank', shortName: 'BB', color: 0, used: true }]
        : url === '/api/accounts/forecast'
          ? forecast
          : url === '/api/saving-goals'
            ? [{ id: 4, name: 'Urlaub', targetAmount: 1800, targetDate: '2027-07-31', accountId: 2, accountName: 'Tagesgeld', reserved: 600 }]
          : url === '/api/bank-accounts'
            ? [
                { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true, role: 'EVERYDAY' },
                { id: 2, name: 'Tagesgeld', iban: null, defaultAccount: false, archived: false, used: true, role: 'SAVINGS' },
                { id: 3, name: 'Altes Konto', iban: null, defaultAccount: false, archived: true, used: true, role: 'EVERYDAY' },
              ]
          : url === '/api/bank-accounts/1/merge'
            ? { account: { id: 2, name: 'Tagesgeld' }, movedTransactions: 3, deletedTransfers: 1 }
          : []
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <AccountsPage />
    </QueryClientProvider>,
  )
  return fetchMock
}

/** The line of the account, opened to its calculation. */
async function openAccount(name: string) {
  const item = await screen.findByRole('listitem', { name })
  fireEvent.click(within(item).getByRole('button', { name }))
  return item
}

async function editAccount(name: string) {
  fireEvent.click(within(await openAccount(name)).getByRole('button', { name: `Konto ${name} bearbeiten` }))
}

beforeEach(() => vi.useFakeTimers({ now: new Date('2026-12-10T12:00:00'), toFake: ['Date'] }))

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  localStorage.clear()
  window.location.hash = ''
})

describe('AccountsPage', () => {
  // R112, R114: by bank, one amount per account; the switch is kept in this browser
  it('lists the accounts by bank and switches the amount', async () => {
    renderPage()

    const bank = await screen.findByRole('region', { name: 'Beispielbank' })
    expect(textOf(bank)).toBe('BBBeispielbankBearbeitenGirokonto1.250,00 €heuteTagesgeld!700,00 €heute')
    expect(textOf(screen.getByRole('region', { name: 'Ohne Bank' }))).toBe('–Ohne BankBargeldKontostand fehlt')
    expect(screen.getAllByRole('region').map((region) => region.getAttribute('aria-label'))).toEqual([
      'Alle Konten', 'Beispielbank', 'Ohne Bank', 'Nicht in der App',
    ])

    fireEvent.click(screen.getByRole('button', { name: 'Ende Dezember frei' }))
    expect(textOf(bank)).toContain('Girokonto2.504,28 €frei')
    expect(textOf(bank)).toContain('Tagesgeld!50,00 €Fehlbetrag')
    expect(localStorage.getItem('budget.accounts')).toBe('free')
  })

  // R112: what is not changed is not sent, so a short name of its own stays with a new name
  it('changes a bank', async () => {
    const fetchMock = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Bank Beispielbank bearbeiten' }))
    const dialog = screen.getByRole('dialog', { name: 'Bank bearbeiten' })
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Neue Bank' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Grün' }))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(sentTo(fetchMock, '/api/banks/1')).toEqual({ name: 'Neue Bank', color: 2 })
  })

  // R115: today, what is planned, the end of the month and how it is divided
  it('shows per account the way to the end of the month and what of it is free', async () => {
    renderPage()

    const giro = await openAccount('Girokonto')
    expect(within(giro).getAllByRole('listitem').map(textOf)).toEqual([
      'Kontostand heute1.250,00 €', 'Erwartete Einnahmen0,00 €', 'Geplante Ausgaben− 1.099,00 €', 'Offene Budgets− 210,00 €',
      'Ende Dezember2.541,00 €', 'Rücklagen− 36,72 €', 'Sparziele0,00 €', 'Davon frei2.504,28 €',
    ])
    expect(within(giro).getByRole('link', { name: /Kontostand heute/ })).toHaveAttribute('href', '#/transaktionen?konto=1')

    fireEvent.click(within(giro).getByRole('button', { name: /Rücklagen/ }))
    expect(textOf(giro)).toContain('Rundfunkbeitrag fällig 15.02.202736,72 € von 55,08 €− 36,72 €')
    fireEvent.click(within(giro).getByRole('button', { name: /Offene Budgets/ }))
    expect(textOf(giro)).toContain('Lebensmittel 170,00 € von 380,00 € ausgegeben− 210,00 €')
    fireEvent.click(within(giro).getByRole('button', { name: /Geplante Ausgaben/ }))
    // Entered by the app itself, so there is nothing to tick
    expect(within(giro).queryByRole('button', { name: 'Handy abhaken' })).not.toBeInTheDocument()
    expect(textOf(giro)).toContain('Handy 20. Dezember · automatisch− 15,00 €')
  })

  // R115: the same rows for all accounts, every entry with its account
  it('shows the way for all accounts together', async () => {
    renderPage()

    const total = await screen.findByRole('region', { name: 'Alle Konten' })
    expect(within(total).getAllByRole('listitem').map(textOf)).toEqual([
      'Heute1.950,00 €', 'Erwartete Einnahmen+ 150,00 €', 'Geplante Ausgaben− 1.099,00 €', 'Offene Budgets− 210,00 €',
      'Ende Dezember3.091,00 €', 'Rücklagen− 36,72 €', 'Sparziele− 600,00 €', 'Davon frei2.454,28 €',
    ])
    fireEvent.click(within(total).getByRole('button', { name: /Sparziele/ }))
    fireEvent.click(within(total).getByRole('button', { name: /Offene Budgets/ }))
    expect(textOf(total)).toContain('Urlaub Tagesgeld600,00 € von 1.800,00 €')
    expect(textOf(total)).toContain('Lebensmittel Girokonto170,00 €')
    // The planned item of the budget is not there: the Planung opens
    fireEvent.click(within(total).getByRole('button', { name: /^Lebensmittel/ }))
    expect(window.location.hash).toBe('#/planung')
  })

  it('shows a shortage, missing money and the goals of an account', async () => {
    renderPage()

    const saving = await openAccount('Tagesgeld')
    fireEvent.click(within(saving).getByRole('button', { name: 'Hinweis zum Kontostand' }))
    expect(textOf(screen.getByRole('tooltip'))).toBe('Ab 15. Dezember voraussichtlich unter 1.000,00 €, bis zu 550,00 €')
    expect(textOf(saving)).toContain('Fehlbetrag50,00 €')
    fireEvent.click(within(saving).getByRole('button', { name: /^Sparziele/ }))
    expect(textOf(within(saving).getByRole('button', { name: /^Urlaub/ }))).toBe(
      'Urlaub 600,00 € von 1.800,00 € · 172,00 € monatlich erforderlich bis Juli 2027− 600,00 €',
    )
    fireEvent.click(within(saving).getByRole('button', { name: /^Urlaub/ }))
    expect(screen.getByRole('dialog', { name: 'Urlaub' })).toBeInTheDocument()
  })

  // R110: no amount and no forecast without a balance; it leads to the window of the account
  it('says which account has no balance and lists the goals outside the app', async () => {
    renderPage()

    expect(await screen.findByText('1 Kontostand fehlt')).toBeInTheDocument()
    const cash = screen.getByRole('listitem', { name: 'Bargeld' })
    fireEvent.click(within(cash).getByRole('button', { name: 'Kontostand fehlt' }))
    expect(screen.getByRole('dialog', { name: 'Konto Bargeld' })).toBeInTheDocument()
    expect(textOf(screen.getByRole('region', { name: 'Nicht in der App' }))).toContain('Küche 1.200,00 €')
  })

  // R104: ticked on this page it stays struck through on both accounts and can be taken back
  it('ticks a Sparrate and takes it back', async () => {
    let open = true
    const fetchMock = renderPage(false, (url, init) => {
      if (url === '/api/terms/paid' || url.startsWith('/api/terms/paid?')) {
        open = init?.method === 'DELETE'
        return { ...paid, date: '2026-12-15' }
      }
      return url === '/api/accounts/forecast' && !init?.method && !open ? withoutRate : undefined
    })

    const giro = await openAccount('Girokonto')
    const saving = await openAccount('Tagesgeld')
    fireEvent.click(within(giro).getByRole('button', { name: /Geplante Ausgaben/ }))
    fireEvent.click(within(saving).getByRole('button', { name: /Erwartete Einnahmen/ }))
    expect(textOf(saving)).toContain('Sparen 15. Dezember · vom Girokonto+ 150,00 €')
    fireEvent.click(within(giro).getByRole('button', { name: 'Sparen abhaken' }))

    expect(await screen.findByText('Sparen am 15.12.2026 gebucht.')).toBeInTheDocument()
    expect(sentTo(fetchMock, '/api/terms/paid')).toEqual({ itemId: 3, date: '2026-12-15' })
    const undo = 'Abhaken von Sparen rückgängig machen'
    await waitFor(() => expect(within(saving).getByRole('button', { name: undo })).toHaveAttribute('aria-pressed', 'true'))
    fireEvent.click(within(giro).getByRole('button', { name: undo }))
    expect(await screen.findByText('Sparen ist wieder offen.')).toBeInTheDocument()
    expect(await within(giro).findByRole('button', { name: 'Sparen abhaken' })).toHaveAttribute('aria-pressed', 'false')
  })

  // R104: booked for a later day, the forecast still has it as a planned outflow
  it('keeps a ticked term one row and the focus on its tick', async () => {
    let open = true
    const booked: AccountForecast = {
      ...forecast,
      accounts: forecast.accounts.map((a) => ({
        ...a,
        forecast: a.forecast && {
          ...a.forecast,
          outgoing: {
            ...a.forecast.outgoing,
            terms: a.forecast.outgoing.terms.map((t) => (t.itemId === 3 ? { ...t, dueDate: '2026-12-20', tickable: false, booked: true } : t)),
          },
        },
      })),
    }
    renderPage(false, (url, init) => {
      if (url.startsWith('/api/terms/paid')) {
        open = init?.method === 'DELETE'
        return { ...paid, date: '2026-12-20' }
      }
      return url === '/api/accounts/forecast' && !open ? booked : undefined
    })
    const giro = await openAccount('Girokonto')
    fireEvent.click(within(giro).getByRole('button', { name: /Geplante Ausgaben/ }))
    const rows = () => within(giro).getAllByText('Sparen').length
    const tick = within(giro).getByRole('button', { name: 'Sparen abhaken' })
    tick.focus()
    fireEvent.click(tick)

    expect(await screen.findByText('Sparen am 20.12.2026 gebucht.')).toBeInTheDocument()
    expect(rows()).toBe(1)
    expect(tick).toHaveAccessibleName('Abhaken von Sparen rückgängig machen')
    expect(tick).toHaveFocus()
    fireEvent.click(tick)
    expect(await screen.findByText('Sparen ist wieder offen.')).toBeInTheDocument()
    expect(rows()).toBe(1)
    expect(tick).toHaveAccessibleName('Sparen abhaken')
    expect(tick).toHaveFocus()
  })

  it('leaves a term open when it could not be booked', async () => {
    const fetchMock = renderPage()
    const giro = await openAccount('Girokonto')
    fireEvent.click(within(giro).getByRole('button', { name: /Geplante Ausgaben/ }))
    fetchMock.mockImplementationOnce(() =>
      Promise.resolve(new Response(JSON.stringify({ detail: 'Dieser Termin ist schon erledigt.' }), { status: 400 })),
    )
    fireEvent.click(within(giro).getByRole('button', { name: 'Sparen abhaken' }))

    expect(await screen.findByText('Dieser Termin ist schon erledigt.')).toBeInTheDocument()
    expect(within(giro).getByRole('button', { name: 'Sparen abhaken' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('enters a bank balance in the window of the account and shows the difference without booking it', async () => {
    const fetchMock = renderPage()
    await editAccount('Girokonto')
    const dialog = screen.getByRole('dialog', { name: 'Konto Girokonto' })
    fireEvent.change(within(dialog).getByLabelText('Kontostand laut Bank (optional)'), { target: { value: '1.200,00' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    expect(await within(dialog).findByRole('status')).toHaveTextContent('Differenz −50,00 €: fehlt eine Buchung?')
    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url === '/api/bank-accounts/1/balances')).toBe(true))
    expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/bank-accounts/1' && init?.method === 'PUT')).toBe(false)
  })

  // Review 23.11.2026: the first balance of an account is its start, without a difference
  it('calls the first balance of an account its start', async () => {
    renderPage(true)
    await editAccount('Girokonto')
    const dialog = screen.getByRole('dialog', { name: 'Konto Girokonto' })
    fireEvent.change(within(dialog).getByLabelText('Kontostand laut Bank (optional)'), { target: { value: '1.200,00' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    const status = await within(dialog).findByRole('status')
    expect(status).toHaveTextContent('Kontostand gespeichert. Er ist der Startwert dieses Kontos.')
    expect(status).not.toHaveTextContent('fehlt eine Buchung')
  })

  // Ticket #135: the history opens in its own window above the account; a wrong balance can be deleted
  it('shows the history of the bank balances and deletes a wrong one after confirming', async () => {
    const fetchMock = renderPage()
    await editAccount('Girokonto')
    const account = screen.getByRole('dialog', { name: 'Konto Girokonto' })
    fireEvent.click(await within(account).findByRole('button', { name: 'Verlauf ansehen' }))

    const history = await screen.findByRole('dialog', { name: /Kontostände von Girokonto/ })
    const rows = within(await within(history).findByRole('list', { name: 'Kontostände' })).getAllByRole('listitem')
    expect(rows).toHaveLength(2)
    expect(rows[0]).toHaveTextContent('10.11.2026')
    expect(rows[0]).toHaveTextContent('1.200,00 €')
    expect(rows[0]).toHaveTextContent('App 1.250,00 € · Differenz −50,00 €')
    expect(rows[1]).toHaveTextContent('✓ stimmte mit der App überein')

    fireEvent.click(within(history).getByRole('button', { name: 'Kontostand vom 10.11.2026 löschen' }))
    const confirm = within(history).getByRole('group', { name: 'Löschen bestätigen' })
    fireEvent.click(within(confirm).getByRole('button', { name: 'Löschen' }))

    await waitFor(() =>
      expect(
        fetchMock.mock.calls.some(([url, init]) => url === '/api/bank-accounts/1/balances/8' && init?.method === 'DELETE'),
      ).toBe(true),
    )
  })

  it('offers the history only for an account with bank balances', async () => {
    const fetchMock = renderPage()
    await editAccount('Tagesgeld')
    const account = screen.getByRole('dialog', { name: 'Konto Tagesgeld' })

    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([url]) => url === '/api/bank-accounts/2/balances')).toBe(true),
    )
    expect(within(account).queryByRole('button', { name: 'Verlauf ansehen' })).not.toBeInTheDocument()
  })

  // Ticket #139: an account goes into another one; an archived account is no target
  it('merges an account into another one after confirming', async () => {
    const fetchMock = renderPage()
    await editAccount('Girokonto')
    const dialog = screen.getByRole('dialog', { name: 'Konto Girokonto' })

    fireEvent.click(await within(dialog).findByRole('button', { name: 'Zusammenführen …' }))
    const confirm = within(dialog).getByRole('group', { name: 'Zusammenführen' })
    const target = within(confirm).getByLabelText('In Konto')
    expect(Array.from((target as HTMLSelectElement).options).map((o) => o.text)).toEqual(['Konto wählen …', 'Tagesgeld'])
    expect(within(confirm).getByRole('button', { name: 'Zusammenführen' })).toBeDisabled()
    fireEvent.change(target, { target: { value: '2' } })
    expect(confirm).toHaveTextContent('gehen auf „Tagesgeld“ über')
    expect(confirm).toHaveTextContent('und das Zielkonto wird Standardkonto')
    fireEvent.click(within(confirm).getByRole('button', { name: 'Zusammenführen' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/bank-accounts/1/merge')
    expect(call?.[1]?.method).toBe('POST')
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ targetId: 2 })
  })

  it('changes the Kontoart in the window of the account', async () => {
    const fetchMock = renderPage()
    await editAccount('Tagesgeld')
    const dialog = screen.getByRole('dialog', { name: 'Konto Tagesgeld' })
    fireEvent.change(within(dialog).getByLabelText('Kontoart'), { target: { value: 'DEPOT' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/bank-accounts/2' && init?.method === 'PUT')
    expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({ name: 'Tagesgeld', role: 'DEPOT' })
  })

  // The same value as on Vermögen, whatever its cash is; no balance is asked for
  it('shows a depot with its value', async () => {
    const depot = { ...groups[1].accounts[0], id: 7, name: 'Depot A', role: 'DEPOT', balance: 500, statementDate: null, statementAmount: null, lowerLimit: null, lowerLimitMode: 'OFF', belowLimit: false }
    const depots = [
      { accountId: 7, name: 'Depot A', cash: 0, value: 10500, positions: [], whole: true },
      { accountId: 8, name: 'Depot B', cash: 50, value: 900, positions: [{}], whole: false },
    ]
    renderPage(false, (url) =>
      url === '/api/accounts'
        ? [...groups.slice(0, 2), { role: 'DEPOT', total: 500, accounts: [depot, { ...depot, id: 8, name: 'Depot B' }] }]
        : url === '/api/wealth'
          ? { depotList: depots }
          : url === '/api/accounts/forecast'
            ? { ...forecast, accounts: [...forecast.accounts, ...depots.map((d) => ({ id: d.accountId, name: d.name, role: 'DEPOT', balance: d.cash, forecast: null, goals: [] }))] }
            : undefined,
    )
    // Without money for a goal on it a depot has nothing to open; its line leads to its window
    const card = await screen.findByRole('listitem', { name: 'Depot A' })
    await waitFor(() => expect(textOf(card)).toBe('Depot A10.500,00 €heute'))
    expect(textOf(screen.getByRole('listitem', { name: 'Depot B' }))).toBe('Depot B900,00 €heute')
    fireEvent.click(within(card).getByRole('button', { name: 'Konto Depot A bearbeiten' }))
    expect(screen.getByRole('dialog', { name: 'Konto Depot A' })).toBeInTheDocument()
  })

  // P12 (27h): the lower limit replaces the comfort amount
  it('marks a balance below the lower limit and changes the lower limit', async () => {
    const fetchMock = renderPage()
    const saving = await openAccount('Tagesgeld')
    expect(within(saving).getAllByText('700,00 €')[0]).toHaveClass('neg')

    fireEvent.click(within(saving).getByRole('button', { name: 'Konto Tagesgeld bearbeiten' }))
    const dialog = screen.getByRole('dialog', { name: 'Konto Tagesgeld' })
    expect(within(dialog).getByRole('combobox', { name: /Untergrenze/ })).toHaveValue('CUSTOM')
    expect(within(dialog).getByLabelText('Eigene Untergrenze')).toHaveValue('1000,00')
    expect(within(dialog).getByRole('button', { name: 'Erklärung: Was löst die Untergrenze aus?' })).toBeInTheDocument()
    fireEvent.change(within(dialog).getByLabelText('Eigene Untergrenze'), { target: { value: '500' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/bank-accounts/2/lower-limit')
    expect(call?.[1]?.body).toBe(JSON.stringify({ mode: 'CUSTOM', amount: 500 }))
    // No bank balance was entered (the history is only read)
    expect(
      fetchMock.mock.calls.some(([url, init]) => String(url).includes('/balances') && init?.method === 'POST'),
    ).toBe(false)
  })

  it('switches the lower limit off', async () => {
    const fetchMock = renderPage()
    await editAccount('Girokonto')
    const dialog = screen.getByRole('dialog', { name: 'Konto Girokonto' })
    expect(within(dialog).getByRole('combobox', { name: /Untergrenze/ })).toHaveValue('ZERO')
    fireEvent.change(within(dialog).getByRole('combobox', { name: /Untergrenze/ }), { target: { value: 'OFF' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/bank-accounts/1/lower-limit')
    expect(call?.[1]?.body).toBe(JSON.stringify({ mode: 'OFF', amount: null }))
  })

  // R113: the icon goes by the Kontoart until one is chosen
  it('chooses an icon for an account', async () => {
    const fetchMock = renderPage()
    await editAccount('Tagesgeld')
    const dialog = screen.getByRole('dialog', { name: 'Konto Tagesgeld' })
    expect(within(dialog).getByRole('button', { name: 'Tresor' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Haus' }))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/bank-accounts/2' && init?.method === 'PUT')
    expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({ icon: 'HOME', bankId: 1 })
  })

  it('creates a new account with its Kontoart', async () => {
    const fetchMock = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: '+ Neues Konto' }))
    const dialog = screen.getByRole('dialog', { name: 'Neues Konto' })
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Depot B' } })
    fireEvent.change(within(dialog).getByLabelText('Kontoart'), { target: { value: 'DEPOT' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/bank-accounts' && init?.method === 'POST')
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ name: 'Depot B', iban: null, role: 'DEPOT' })
  })

  // Field test after 0.3.0: a new account takes its first balance right away, with the day next to the amount
  it('saves the first balance of a new account and explains the Kontoart', async () => {
    const fetchMock = renderPage()
    fireEvent.click(await screen.findByRole('button', { name: '+ Neues Konto' }))
    const dialog = screen.getByRole('dialog', { name: 'Neues Konto' })
    expect(dialog).toHaveTextContent('Girokonto für laufende Zahlungen')
    fireEvent.change(within(dialog).getByLabelText('Kontoart'), { target: { value: 'SAVINGS' } })
    expect(dialog).toHaveTextContent('zählt als gespart')
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Tagesgeld B' } })
    fireEvent.change(within(dialog).getByLabelText('Kontostand laut Bank (optional)'), { target: { value: '500,00' } })
    fireEvent.change(within(dialog).getByLabelText('Stichtag des Kontostands'), { target: { value: '2026-11-01' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    const call = fetchMock.mock.calls.find(([url]) => url === '/api/bank-accounts/4/balances')
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ date: '2026-11-01', amount: 500 })
  })

  it('shows the last balance next to the field', async () => {
    renderPage()
    await editAccount('Girokonto')
    const dialog = screen.getByRole('dialog', { name: 'Konto Girokonto' })
    await waitFor(() => expect(dialog).toHaveTextContent('Zuletzt: 1.200,00 € am 10.11.2026.'))
  })
})
