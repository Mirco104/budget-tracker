import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { BudgetSuggestion, Category, Me, Plan, PlannedItem } from '../api/types'
import { SetupPage } from './SetupPage'

// Fictional values, shaped like the backend responses.
const categories: Category[] = [
  { id: 1, name: 'Wohnen', icon: 'home', archived: false, incomeOnly: false, parentId: null, path: 'Wohnen' },
  { id: 3, name: 'Lebensmittel', icon: 'cart', archived: false, incomeOnly: false, parentId: null, path: 'Lebensmittel' },
  { id: 4, name: 'Gehalt/Lohn (netto)', icon: 'wallet', archived: false, incomeOnly: true, parentId: null, path: 'Gehalt/Lohn (netto)' },
]

const newUser: Me = { id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage: 2, setupDone: false, wealthLevel: 'HOLDINGS', wealthSetupDone: true }

const emptyPlan: Plan = {
  month: '2026-11', income: 0, fixed: 0, budgets: 0, saving: 0, unplanned: 0, savingRate: null, planTotal: 0,
  averageIncome: null, minimumIncome: null, averageMonths: 0, categories: [], items: [],
}

function item(overrides: Partial<PlannedItem>): PlannedItem {
  return {
    id: 1, itemKey: 'k1', name: 'Gehalt', amount: 2500, saving: false, categoryId: 4, categoryName: 'Gehalt/Lohn (netto)',
    accountId: 1, accountName: 'Girokonto', rhythmUnit: 'MONTH', rhythmCount: 1, anchorDate: '2026-01-28', entryMode: 'AUTO',
    workdaysOnly: false, validFrom: '2026-01', validTo: null, group: 'INCOME', monthlyShare: 2500, planCategoryId: 4,
    ...overrides,
  }
}

const fullPlan: Plan = {
  ...emptyPlan,
  income: 2500,
  fixed: 900,
  budgets: 400,
  saving: 200,
  unplanned: 1000,
  savingRate: 8,
  categories: [
    { group: 'INCOME', categoryId: 4, categoryName: 'Gehalt/Lohn (netto)', total: 2500 },
    { group: 'FIXED', categoryId: 1, categoryName: 'Wohnen', total: 900 },
    { group: 'BUDGET', categoryId: 3, categoryName: 'Lebensmittel', total: 400 },
  ],
  items: [
    item({ id: 10 }),
    item({ id: 11, name: 'Miete', amount: -900, categoryId: 1, categoryName: 'Wohnen', group: 'FIXED', monthlyShare: 900, planCategoryId: 1 }),
    item({
      id: 12, name: 'Lebensmittel', amount: -400, categoryId: 3, categoryName: 'Lebensmittel', rhythmUnit: null, rhythmCount: null,
      anchorDate: null, entryMode: 'MANUAL', group: 'BUDGET', monthlyShare: 400, planCategoryId: 3,
    }),
    item({
      id: 13, name: 'Notgroschen', amount: -200, saving: true, categoryId: null, categoryName: null, group: 'SAVING',
      monthlyShare: 200, planCategoryId: null,
    }),
  ],
}

const girokonto = {
  id: 1, name: 'Girokonto', iban: null, role: 'EVERYDAY', defaultAccount: true, archived: false, balance: 1500,
  statementDate: '2026-11-21', statementAmount: 1500, lowerLimitMode: 'OFF', lowerLimit: null, belowLimit: false,
}

const budgetSuggestions: BudgetSuggestion[] = [
  { name: 'Shopping', categoryId: null, bankCategory: 'Shopping', average: 138.42, proposal: 138, months: 6 },
]

function renderSetup(
  hash: string,
  { me = newUser, plan = emptyPlan, suggestions = [] as BudgetSuggestion[], range = { from: null, to: null } as { from: string | null; to: string | null }, more = [] as unknown[], categoryList = categories } = {},
) {
  window.location.hash = hash
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const method = init?.method ?? 'GET'
    let body: unknown = []
    if (url === '/api/auth/me') {
      body = me
    } else if (url === '/api/transactions/range') {
      body = range
    } else if (url === '/api/account/stage' || url === '/api/account/setup') {
      body = { ...me, ...JSON.parse(init?.body as string) }
    } else if (url === '/api/plan/budget-suggestions') {
      body = suggestions
    } else if (url === '/api/plan/suggestions') {
      body = []
    } else if (url.startsWith('/api/plan')) {
      body = plan
    } else if (url.startsWith('/api/categories')) {
      body = init?.method === 'POST' ? { ...categories[0], id: 99, ...JSON.parse(init.body as string) } : categoryList
    } else if (url === '/api/accounts') {
      body = [{ role: 'EVERYDAY', total: 1500, accounts: [girokonto] }, { role: 'SAVINGS', total: 0, accounts: more }]
    } else if (url === '/api/bank-accounts') {
      body = [girokonto, ...more]
    }
    void method
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <SetupPage me={me} />
    </QueryClientProvider>,
  )
  return fetchMock
}

function calls(fetchMock: ReturnType<typeof renderSetup>, url: string) {
  return fetchMock.mock.calls.filter(([u, init]) => u === url && init?.method === 'PUT').map(([, init]) => JSON.parse(init?.body as string))
}

afterEach(() => {
  vi.unstubAllGlobals()
  window.location.hash = ''
  window.sessionStorage.clear()
})

describe('SetupPage', () => {
  it('starts with a welcome only and goes on at once', async () => {
    renderSetup('#/einrichtung')

    expect(await screen.findByRole('heading', { name: 'Willkommen! Lass uns deinen Monat planen.' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Plan selbst eintragen/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Weiter' }))
    expect(window.location.hash).toBe('#/einrichtung/1')
  })

  // Decision 91: the way comes after the stage, and the step says what the import keeps for the stage
  it('asks for the bank file after the stage and shows what the stage keeps', async () => {
    renderSetup('#/einrichtung/2')

    expect(await screen.findByRole('heading', { name: 'Kontoauszug (CSV) importieren?' })).toBeInTheDocument()
    const next = screen.getByRole('button', { name: 'Weiter' })
    expect(next).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: /Plan aus Kontoauszügen vorschlagen/ }))
    expect(screen.getByRole('link', { name: 'Kontoauszug importieren' })).toHaveAttribute('href', '#/transaktionen/import')
    const own = within(screen.getByRole('region', { name: 'Kontoauszug' })).getByText('deine Stufe').closest('tr') as HTMLElement
    expect(own).toHaveTextContent('nur die regelmäßigen (Einkommen, Fixkosten, Sparraten)')
    expect(next).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: /Plan selbst eintragen/ }))
    expect(next).toBeEnabled()
  })

  // Decision 94: a user with bookings chooses between them and a new file; only the chosen way unlocks the step
  it('offers the stored bookings to a user who has some', async () => {
    renderSetup('#/einrichtung/2', { me: { ...newUser, istStage: 4 }, plan: fullPlan, range: { from: '2026-01-02', to: '2026-11-20' } })

    expect(await screen.findByRole('button', { name: /Vorschläge aus meinen Buchungen/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Plan selbst eintragen/ })).not.toBeInTheDocument()
    const next = screen.getByRole('button', { name: 'Weiter' })
    expect(next).toBeDisabled()
    expect(screen.getByText('Importiere einen Kontoauszug oder wähle „Vorschläge aus meinen Buchungen“, um weiterzumachen.')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Neuen Kontoauszug importieren/ }))
    expect(next).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: /Vorschläge aus meinen Buchungen/ }))
    expect(next).toBeEnabled()
  })

  // Decision 91: after a file was read the suggestions come from it, also in stage 1 where nothing was stored
  it('takes the suggestions of a file read in the setup', async () => {
    window.sessionStorage.setItem('setup-import', JSON.stringify({
      series: [{ lines: [2, 5], startDate: '2026-08-28', amount: 2600, lowest: 2600, highest: 2600, description: 'Firma Beispiel', source: 'VR_BANK:X', categoryId: 4 }],
      budgetSuggestions: [],
      income: { average: 2650, minimum: 2600, months: 3 },
      rows: 40,
      recurring: 6,
    }))
    renderSetup('#/einrichtung/2', { me: { ...newUser, istStage: 1 } })

    expect(await screen.findByText(/Keine Buchung wurde gespeichert/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeEnabled()
    cleanup()

    renderSetup('#/einrichtung/4', { me: { ...newUser, istStage: 1 } })
    expect(await screen.findByText('Firma Beispiel')).toBeInTheDocument()
    expect(screen.getByLabelText('Einkommen im Kontoauszug')).toHaveTextContent('2.650,00 €')
  })

  it('greets an existing user with the data already there', async () => {
    renderSetup('#/einrichtung', { me: { ...newUser, istStage: 4 }, plan: fullPlan })

    expect(await screen.findByRole('heading', { name: 'Willkommen zurück! Lass uns deinen Plan prüfen.' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeEnabled()
  })

  // R35, decision 86: the stages show only after both questions; the smaller stage of wish and time is recommended
  it('recommends a stage from the two questions and stores the chosen one', async () => {
    const fetchMock = renderSetup('#/einrichtung/1')

    expect(await screen.findByRole('heading', { name: 'Wie genau willst du sehen, was du ausgibst?' })).toBeInTheDocument()
    expect(screen.queryByRole('radio', { name: 'Stufe 3: Buchungen' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeDisabled()
    // Review 23.11.2026: no text of another step below the questions
    expect(screen.queryByText(/Trag mindestens ein Budget ein/)).not.toBeInTheDocument()
    expect(screen.getByText('Beantworte beide Fragen, dann zeigen wir dir die Stufen und unsere Empfehlung.')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('radio', { name: /… und wofür genau/ }))
    fireEvent.click(screen.getByRole('radio', { name: 'Ein paar Minuten pro Woche' }))

    expect(screen.getByText(/bräuchtest du mindestens „Was nötig ist“/)).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: 'Stufe 3: Buchungen' })).toHaveTextContent('Für dich empfohlen')
    await waitFor(() => expect(calls(fetchMock, '/api/account/stage')).toEqual([{ stage: 3 }]))
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeEnabled()

    fireEvent.click(screen.getByRole('radio', { name: 'Stufe 4: Buchungen mit Kategorien' }))
    await waitFor(() => expect(calls(fetchMock, '/api/account/stage')).toEqual([{ stage: 3 }, { stage: 4 }]))

    // Review 23.11.2026: a stage chosen by hand stays when an answer changes
    fireEvent.click(screen.getByRole('radio', { name: 'Gar keine' }))
    expect(screen.getByRole('radio', { name: 'Stufe 1: Nur Plan' })).toHaveTextContent('Für dich empfohlen')
    expect(calls(fetchMock, '/api/account/stage')).toEqual([{ stage: 3 }, { stage: 4 }])
  })

  // Decision 90: with items a switch to stage 1 asks first and is not chosen by the recommendation alone
  it('asks before an existing user switches to stage 1', async () => {
    const fetchMock = renderSetup('#/einrichtung/1', { me: { ...newUser, istStage: 4 }, plan: fullPlan })

    fireEvent.click(await screen.findByRole('radio', { name: /Wie ich mein Einkommen aufteile/ }))
    fireEvent.click(screen.getByRole('radio', { name: 'Gar keine' }))
    expect(screen.getByRole('radio', { name: 'Stufe 1: Nur Plan' })).toHaveTextContent('Für dich empfohlen')
    expect(calls(fetchMock, '/api/account/stage')).toEqual([])

    fireEvent.click(screen.getByRole('radio', { name: 'Stufe 1: Nur Plan' }))
    const dialog = await screen.findByRole('dialog', { name: 'Auf Stufe 1: Nur Plan wechseln' })
    expect(dialog).toHaveTextContent('In Stufe 1 trägt die App nichts mehr ein.')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Stufe wechseln' }))
    await waitFor(() => expect(calls(fetchMock, '/api/account/stage')).toEqual([{ stage: 1 }]))
  })

  it('needs an income above 0 € and offers typical items as tiles that open the item window, entered automatically', async () => {
    renderSetup('#/einrichtung/4')

    expect(await screen.findByRole('heading', { name: 'Was kommt jeden Monat rein?' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeDisabled()
    expect(screen.getByText('Trag mindestens ein Einkommen über 0 € ein, um weiterzumachen.')).toBeInTheDocument()

    const typical = screen.getByRole('region', { name: 'Häufig dazu' })
    fireEvent.click(within(typical).getByRole('button', { name: 'Gehalt hinzufügen' }))

    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    expect(within(dialog).getByLabelText('Name')).toHaveValue('Gehalt')
    expect(within(dialog).getByLabelText('Transaktion eintragen')).toHaveValue('AUTO')
    // Decision 89 (review 23.11.2026): stage 2 keeps all three ways, "selbst anlegen" with a hint
    const entry = within(dialog).getByLabelText('Transaktion eintragen')
    expect(within(entry).getAllByRole('option').map((o) => o.textContent)).toEqual([
      'beim Abhaken',
      'automatisch am Termin',
      'selbst anlegen',
    ])
    fireEvent.change(entry, { target: { value: 'MANUAL' } })
    expect(await within(dialog).findByText('Wird keine Zahlung selbst eingetragen, werden die variablen Kosten evtl. verfälscht.')).toBeInTheDocument()
  })

  // Decision 144: the money of a suggested Sparrate comes from the default account and arrives on another one
  it('fills in the accounts of a Sparrate', async () => {
    const savings = { ...girokonto, id: 2, name: 'Tagesgeld', role: 'SAVINGS', defaultAccount: false }
    const depot = { ...savings, id: 3, name: 'Depot A', role: 'DEPOT' }
    renderSetup('#/einrichtung/7', { plan: { ...fullPlan, items: [] }, more: [depot, savings] })

    for (const [button, target] of [
      ['Notgroschen hinzufügen', '2'],
      ['ETF-Sparplan hinzufügen', '3'],
      ['Monatlich sparen', '2'],
    ]) {
      fireEvent.click(await screen.findByRole('button', { name: button }))
      const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
      expect(within(dialog).getByLabelText('Von Konto')).toHaveValue('1')
      await waitFor(() => expect(within(dialog).getByLabelText('Auf Konto')).toHaveValue(target))
      fireEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }))
    }
  })

  it('offers no savings plan without a depot', async () => {
    renderSetup('#/einrichtung/7', { plan: { ...fullPlan, items: [] } })

    expect(await screen.findByRole('button', { name: 'Notgroschen hinzufügen' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'ETF-Sparplan hinzufügen' })).not.toBeInTheDocument()
  })

  it('puts a suggested saving goal on the savings account', async () => {
    const fetchMock = renderSetup('#/einrichtung/8', { plan: fullPlan, more: [{ ...girokonto, id: 2, name: 'Tagesgeld', role: 'SAVINGS', defaultAccount: false }] })

    const suggestions = await screen.findByRole('region', { name: 'Vorschläge' })
    const row = within(suggestions).getByText('Auto').closest('li') as HTMLElement
    const take = within(row).getByRole('button', { name: 'Übernehmen' })
    await waitFor(() => expect(take).toBeEnabled())
    fireEvent.click(take)
    await waitFor(() => {
      const post = fetchMock.mock.calls.find(([u, init]) => u === '/api/saving-goals' && init?.method === 'POST')
      expect(JSON.parse(post?.[1]?.body as string)).toMatchObject({ name: 'Auto', accountId: 2 })
    })
  })

  // Decision 143: "Nebenkosten" stands below "Wohnen" for new users and on the top level for users from before
  it('puts typical fixed costs on the default subcategories, on the old category or on "Wohnen"', async () => {
    const wohnen = categories.find((c) => c.name === 'Wohnen')!
    const sub = { ...wohnen, id: 71, name: 'Nebenkosten', icon: 'bolt', parentId: wohnen.id, path: 'Wohnen › Nebenkosten' }
    const old = { ...wohnen, id: 72, name: 'Nebenkosten', icon: 'bolt', path: 'Nebenkosten' }

    for (const [categoryList, id] of [
      [[...categories, sub], 71],
      [[...categories, old], 72],
      [categories, wohnen.id],
    ] as [Category[], number][]) {
      const fetchMock = renderSetup('#/einrichtung/5', { categoryList })
      fireEvent.click(await screen.findByRole('button', { name: 'Strom hinzufügen' }))
      const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
      fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))
      await waitFor(() => {
        const post = fetchMock.mock.calls.find(([u, init]) => u === '/api/planned-items' && init?.method === 'POST')
        expect(JSON.parse(post?.[1]?.body as string)).toMatchObject({ name: 'Strom', categoryId: id })
      })
      expect(fetchMock.mock.calls.some(([u, init]) => u === '/api/categories' && init?.method === 'POST')).toBe(false)
      cleanup()
    }
  })

  // Decision 143: a user from before has no "Handy" and "Abos" yet
  it.each([
    ['Handy', { name: 'Handy', icon: 'phone' }],
    ['Streaming', { name: 'Abos', icon: 'repeat' }],
  ])('creates the category of the tile %s with its icon', async (tile, body) => {
    const fetchMock = renderSetup('#/einrichtung/5')
    fireEvent.click(await screen.findByRole('button', { name: `${tile} hinzufügen` }))

    await screen.findByRole('dialog', { name: 'Neuer Posten' })
    const post = fetchMock.mock.calls.find(([u, init]) => u === '/api/categories' && init?.method === 'POST')
    expect(JSON.parse(post?.[1]?.body as string)).toEqual(body)
  })

  // Decision 143: no second "Miete" beside "Wohnen › Miete"; "Sonstiges" may stand on both levels
  it.each([
    ['one active subcategory', 'Miete', [{ id: 71, parentId: 1 }], 71],
    ['a top-level category', 'Miete', [{ id: 71, parentId: 1 }, { id: 72, parentId: null }], 72],
    ['two subcategories', 'Miete', [{ id: 71, parentId: 1 }, { id: 73, parentId: 3 }], 99],
    ['an archived subcategory', 'Miete', [{ id: 71, parentId: 1, archived: true }], 99],
    ['Sonstiges below another category', 'Sonstiges', [{ id: 71, parentId: 1 }], 99],
  ])('takes a budget of a bank category with %s', async (_, name, existing, categoryId) => {
    const fetchMock = renderSetup('#/einrichtung/6', {
      plan: fullPlan,
      suggestions: [{ ...budgetSuggestions[0], name, bankCategory: name }],
      categoryList: [...categories, ...existing.map((c) => ({ ...categories[0], name, path: name, ...c }))],
    })
    const suggestions = await screen.findByRole('region', { name: 'Vorschläge aus deinen Buchungen' })
    fireEvent.click(within(suggestions).getByRole('button', { name: 'Übernehmen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => {
      const post = fetchMock.mock.calls.find(([u, init]) => u === '/api/planned-items' && init?.method === 'POST')
      expect(JSON.parse(post?.[1]?.body as string)).toMatchObject({ name, categoryId })
    })
    // 99 is the id of a category created here
    expect(fetchMock.mock.calls.some(([u, init]) => u === '/api/categories' && init?.method === 'POST')).toBe(categoryId === 99)
  })

  // #350: the past terms of a fixed cost book something; the step Import still looks as it did when the setup began
  it('keeps the step Import as it was when the setup began', async () => {
    renderSetup('#/einrichtung/2')
    fireEvent.click(await screen.findByRole('button', { name: /Plan selbst eintragen/ }))
    cleanup()
    renderSetup('#/einrichtung/2', { plan: fullPlan, range: { from: '2026-10-28', to: '2026-11-01' } })

    expect(await screen.findByRole('button', { name: /Plan selbst eintragen/ })).toHaveClass('on')
    expect(screen.queryByRole('button', { name: /Vorschläge aus meinen Buchungen/ })).not.toBeInTheDocument()
    expect(screen.queryByText(/Deine bisherige Planung bleibt/)).not.toBeInTheDocument()
  })

  it('suggests nothing from the bookings to a user who enters the plan by hand', async () => {
    window.sessionStorage.setItem('setup-path', 'plan')
    renderSetup('#/einrichtung/6', { suggestions: budgetSuggestions })

    expect(await screen.findByRole('region', { name: 'Häufig dazu' })).toBeInTheDocument()
    // Time for suggestions to load; without "by hand" they are there by then
    await act(() => new Promise((done) => setTimeout(done, 100)))
    expect(screen.queryByRole('region', { name: 'Vorschläge aus deinen Buchungen' })).not.toBeInTheDocument()
  })

  // #351
  it('goes on without fixed costs and without budgets', async () => {
    renderSetup('#/einrichtung/5', { plan: { ...emptyPlan, income: 2500, items: [item({ id: 10 })] } })

    fireEvent.click(await screen.findByRole('button', { name: 'Ohne Fixkosten fortfahren' }))
    expect(window.location.hash).toBe('#/einrichtung/6')
    fireEvent.click(await screen.findByRole('button', { name: 'Ohne Budgets fortfahren' }))
    expect(window.location.hash).toBe('#/einrichtung/7')
    fireEvent.click(await screen.findByRole('button', { name: 'Zurück' }))
    // The step looks as before, and the way ahead stays open
    expect(await screen.findByRole('button', { name: 'Ohne Budgets fortfahren' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeDisabled()
  })

  it('offers no way around the income or past fixed costs that are there', async () => {
    renderSetup('#/einrichtung/4')
    expect(await screen.findByRole('button', { name: 'Weiter' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: /fortfahren/ })).not.toBeInTheDocument()
    cleanup()
    renderSetup('#/einrichtung/5', { plan: fullPlan })
    expect(await screen.findByRole('button', { name: 'Weiter' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: /fortfahren/ })).not.toBeInTheDocument()
  })

  // Decision 89: in stage 1 the item window has no field "Transaktion eintragen" and saves "selbst anlegen"
  it('creates items without automatic entries in stage 1', async () => {
    const fetchMock = renderSetup('#/einrichtung/4', { me: { ...newUser, istStage: 1 } })

    fireEvent.click(await screen.findByRole('button', { name: 'Gehalt hinzufügen' }))
    const dialog = await screen.findByRole('dialog', { name: 'Neuer Posten' })
    await waitFor(() => expect(within(dialog).queryByLabelText('Transaktion eintragen')).not.toBeInTheDocument())
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => {
      const post = fetchMock.mock.calls.find(([u, init]) => u === '/api/planned-items' && init?.method === 'POST')
      expect(JSON.parse(post?.[1]?.body as string)).toMatchObject({ name: 'Gehalt', entryMode: 'MANUAL' })
    })
  })

  // Decision 88: the income as a bar that fills step by step; later steps "kommt noch", the rest "Nicht verplant"
  it('shows the plan so far as a bar with later steps to come and the budget suggestions from the bookings', async () => {
    renderSetup('#/einrichtung/6', { plan: fullPlan, suggestions: budgetSuggestions })

    const bar = await screen.findByLabelText('Dein Einkommen im Plan')
    expect(bar).toHaveTextContent('Fixkosten 900,00 €')
    expect(bar).toHaveTextContent('Variable Kosten 400,00 €')
    expect(bar).toHaveTextContent('Sparen kommt noch')
    expect(bar).toHaveTextContent('Nicht verplant 1.200,00 €')
    expect(bar).toHaveTextContent('Einkommen im Plan2.500,00 €')
    expect(screen.getByRole('link', { name: /Fixkosten/ })).toHaveAttribute('href', '#/einrichtung/5')
    const suggestions = await screen.findByRole('region', { name: 'Vorschläge aus deinen Buchungen' })
    expect(suggestions).toHaveTextContent('Shopping')
    expect(suggestions).toHaveTextContent('Kategorie der Bank · Ø 138,42 € im Monat · 6 Monate')
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeEnabled()
  })

  // Ticket #184: a budget suggestion can be hidden next to Übernehmen; it stays hidden in this browser session
  it('hides a budget suggestion with Ausblenden', async () => {
    renderSetup('#/einrichtung/6', { plan: fullPlan, suggestions: budgetSuggestions })

    const suggestions = await screen.findByRole('region', { name: 'Vorschläge aus deinen Buchungen' })
    fireEvent.click(within(suggestions).getByRole('button', { name: 'Ausblenden' }))

    await waitFor(() => expect(screen.queryByRole('region', { name: 'Vorschläge aus deinen Buchungen' })).not.toBeInTheDocument())
    expect(JSON.parse(window.sessionStorage.getItem('setup-hidden-budgets') ?? '[]')).toEqual(['|Shopping'])
  })

  it('finishes on the last page and can be put off on the first', async () => {
    const fetchMock = renderSetup('#/einrichtung/9', { plan: fullPlan })

    expect(await screen.findByRole('heading', { name: 'Fertig! So läuft dein Monat.' })).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'So läuft dein Monat' })).toHaveTextContent('Kontostand eintragen, die Glocke erinnert dich.')
    expect(screen.getByRole('region', { name: 'Fixkosten' })).toHaveTextContent('Miete')
    expect(screen.getByRole('link', { name: 'Fixkosten ändern' })).toHaveAttribute('href', '#/einrichtung/5')
    window.sessionStorage.setItem('setup-import', '{}')
    window.sessionStorage.setItem('setup-stage-answers', '{"wish":2,"time":2}')
    fireEvent.click(screen.getByRole('button', { name: 'Einrichtung abschließen' }))
    await waitFor(() => expect(calls(fetchMock, '/api/account/setup')).toEqual([{ done: true }]))
    // Review 23.11.2026: a later setup starts without the file and the answers of this one
    await waitFor(() => expect(window.sessionStorage.getItem('setup-import')).toBeNull())
    expect(window.sessionStorage.getItem('setup-stage-answers')).toBeNull()
    await waitFor(() => expect(window.location.hash).toBe('#/uebersicht'))
  })

  it('puts the setup off without changes', async () => {
    const fetchMock = renderSetup('#/einrichtung')

    fireEvent.click(await screen.findByRole('button', { name: 'Später einrichten' }))
    await waitFor(() => expect(calls(fetchMock, '/api/account/setup')).toEqual([{ done: true }]))
  })

  // R110: the balance is asked in the row of the account and saved with "Weiter"
  it('asks for a missing balance in the row of the account', async () => {
    const savings = { ...girokonto, id: 2, name: 'Tagesgeld A', role: 'SAVINGS', defaultAccount: false, statementDate: null, statementAmount: null, balance: 0, balanceMissing: true }
    const everyday = { ...savings, id: 3, name: 'Konto B', role: 'EVERYDAY' }
    const depot = { ...savings, id: 4, name: 'Depot A', role: 'DEPOT', balanceMissing: false }
    const fetchMock = renderSetup('#/einrichtung/3', { me: { ...newUser, istStage: 2 }, more: [savings, everyday, depot] })
    const field = await screen.findByLabelText('Kontostand heute Konto B')
    // A depot has cash, and no "0,00 €" nobody entered
    expect(screen.getByLabelText('Guthaben heute Depot A')).toBeInTheDocument()
    expect(screen.queryByText('noch kein Kontostand eingetragen')).not.toBeInTheDocument()
    // Stage 2 needs the balance of every everyday account
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeDisabled()
    fireEvent.change(field, { target: { value: '1.250,50' } })
    fireEvent.click(screen.getByRole('button', { name: 'Weiter' }))

    await waitFor(() => expect(window.location.hash).toBe('#/einrichtung/4'))
    const posts = fetchMock.mock.calls.filter(([url]) => url.endsWith('/balances'))
    // The savings account was skipped
    expect(posts.map(([url, init]) => [url, JSON.parse(String(init?.body)).amount])).toEqual([['/api/bank-accounts/3/balances', 1250.5]])
  })
})
