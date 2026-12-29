import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { BankAccount, Category, PotChoices, Transaction, Term } from '../api/types'
import type { BookingSuggestion } from '../api/suggestions'
import { BookingDialog } from './BookingDialog'

// Fictional values, shaped like the backend responses.
const categories: Category[] = [
  { id: 1, name: 'Wohnen', icon: 'home', archived: false, incomeOnly: false, parentId: null, path: 'Wohnen' },
  { id: 6, name: 'Freizeit', icon: 'music', archived: false, incomeOnly: false, parentId: null, path: 'Freizeit' },
  { id: 61, name: 'Kino', icon: 'music', archived: false, incomeOnly: false, parentId: 6, path: 'Freizeit › Kino' },
  { id: 7, name: 'Lebensmittel', icon: 'cart', archived: false, incomeOnly: false, parentId: null, path: 'Lebensmittel' },
  { id: 20, name: 'Gehalt', icon: 'wallet', archived: false, incomeOnly: true, parentId: null, path: 'Gehalt' },
  { id: 30, name: 'Kredite', icon: 'card', archived: true, incomeOnly: false, parentId: null, path: 'Kredite' },
]

const kino: Transaction = { id: 7, amount: -12, description: 'Kino', date: '2026-10-20', categoryId: 6, categoryName: 'Freizeit', accountId: 1, accountName: 'Girokonto', transfer: false, counted: true, calculationCategoryId: 6, auto: false, fix: false }
const recent: Transaction[] = [
  { id: 1, amount: -50, description: 'Markt', date: '2026-10-02', categoryId: 7, categoryName: 'Lebensmittel', accountId: 1, accountName: 'Girokonto', transfer: false, counted: true, calculationCategoryId: 7, auto: false, fix: false },
  kino,
  { id: 2, amount: 3000, description: 'Lohn', date: '2026-10-01', categoryId: 20, categoryName: 'Gehalt', accountId: 1, accountName: 'Girokonto', transfer: false, counted: true, calculationCategoryId: 20, auto: false, fix: false },
  { id: 3, amount: -900, description: 'Alt', date: '2026-10-01', categoryId: 30, categoryName: 'Kredite', accountId: 1, accountName: 'Girokonto', transfer: false, counted: true, calculationCategoryId: 30, auto: false, fix: false },
]

// R90, R91: what an expense can be paid from and a transfer can be for
const noChoices: PotChoices = { terms: [], reserves: [], goals: [] }
let choices = noChoices
let potAccounts: unknown = []
let terms: Term[] = []
// R53 (E37): the term the backend finds for the values of a new expense
let matched: Term | null = null
let goals: unknown = []
/** Amounts have a no-break space before the euro sign. */
const textOf = (element: Element) => element.textContent.replace(/\u00a0/g, ' ')

beforeEach(() => {
  terms = []
  matched = null
  goals = []
  choices = noChoices
  potAccounts = []
})

function json(body: unknown, status = 200) {
  return Promise.resolve(new Response(JSON.stringify(body), { status }))
}

function renderDialog(
  entry: Transaction | null = null,
  answer: (url: string) => Promise<Response> = () => json({}),
  bankAccounts: BankAccount[] = [],
  suggestion: BookingSuggestion = { categoryId: null, certain: false },
  onOpen?: (id: number) => void,
  payFrom?: string,
) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    if (init?.method === 'DELETE') {
      return Promise.resolve(new Response(null, { status: 204 }))
    }
    if (init?.method) {
      return answer(url)
    }
    if (url.startsWith('/api/transactions')) {
      return json(recent)
    }
    if (url.startsWith('/api/bank-accounts')) {
      return json(bankAccounts)
    }
    if (url.startsWith('/api/booking-suggestion')) {
      return json(suggestion)
    }
    if (url.startsWith('/api/pots/choices')) {
      return json(choices)
    }
    if (url === '/api/pots/accounts') {
      return json(potAccounts)
    }
    if (url === '/api/saving-goals') {
      return json(goals)
    }
    if (url.startsWith('/api/terms/match')) {
      return matched === null ? Promise.resolve(new Response(null, { status: 204 })) : json(matched)
    }
    if (url.startsWith('/api/terms')) {
      return json(terms)
    }
    return json([])
  })
  vi.stubGlobal('fetch', fetchMock)
  const onDone = vi.fn()
  const onClose = vi.fn()
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <BookingDialog
        categories={categories}
        entry={entry}
        defaultDate="2026-10-18"
        onClose={onClose}
        onDone={onDone}
        onOpen={onOpen}
        payFrom={payFrom}
      />
    </QueryClientProvider>,
  )
  return { fetchMock, onDone, onClose }
}

function sent(fetchMock: ReturnType<typeof vi.fn>, method: string) {
  const call = fetchMock.mock.calls.find(([, init]) => (init as RequestInit | undefined)?.method === method)
  return call ? { url: call[0] as string, body: JSON.parse(String((call[1] as RequestInit).body)) } : undefined
}

function fillValid() {
  fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '240' } })
  fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Haftpflicht' } })
  fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: '1' } })
}

function save() {
  fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
}

const twoAccounts: BankAccount[] = [
  { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true },
  { id: 2, name: 'Kreditkarte', iban: null, defaultAccount: false, archived: false, used: false },
  { id: 3, name: 'Alt', iban: null, defaultAccount: false, archived: true, used: true },
]

// R49: an everyday and a savings account, so the tick Zählt als Sparen is preselected between them
const giroAndSavings: BankAccount[] = [
  { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true, role: 'EVERYDAY' },
  { id: 2, name: 'Tagesgeld', iban: null, defaultAccount: false, archived: false, used: true, role: 'SAVINGS' },
]


describe('BookingDialog', () => {

  // US32: the suggestion fills the category of a new booking until the user chooses one
  // Decision 46: even a certain suggestion is not preset; it is a button below the field
  it('offers the suggested category as a button and presets nothing', async () => {
    const { fetchMock } = renderDialog(null, () => json({}), [], { categoryId: 7, certain: true })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'REWE Markt' } })

    const button = await screen.findByRole('button', { name: /Vorschlag: Lebensmittel/ })
    expect(screen.getByLabelText('Kategorie')).toHaveValue('')
    fireEvent.click(button)
    expect(screen.getByLabelText('Kategorie')).toHaveValue('7')
    expect(screen.queryByRole('button', { name: /Vorschlag:/ })).not.toBeInTheDocument()
    const call = fetchMock.mock.calls.map(([url]) => String(url)).find((url) => url.startsWith('/api/booking-suggestion'))
    expect(call).toBe('/api/booking-suggestion?text=REWE%20Markt&income=false')
  })

  it('keeps the category the user chose', async () => {
    renderDialog(null, () => json({}), [], { categoryId: 7, certain: true })
    fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: '6' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'REWE Markt' } })

    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(screen.getByLabelText('Kategorie')).toHaveValue('6')
    expect(screen.queryByRole('button', { name: /Vorschlag:/ })).not.toBeInTheDocument()
  })

  it('asks for no suggestion when an entry is edited', async () => {
    const { fetchMock } = renderDialog(kino, () => json({}), [], { categoryId: 7, certain: true })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Kino am Abend' } })

    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(screen.getByLabelText('Kategorie')).toHaveValue('6')
    expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith('/api/booking-suggestion'))).toBe(false)
  })

  it('saves the suggested category', async () => {
    const { fetchMock, onDone } = renderDialog(null, () => json({}), [], { categoryId: 7, certain: false })
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '23,40' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'REWE Markt' } })
    fireEvent.click(await screen.findByRole('button', { name: /Vorschlag: Lebensmittel/ }))
    save()

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(sent(fetchMock, 'POST')?.body).toMatchObject({ categoryId: 7, amount: -23.4 })
  })

  // US30: the account field is preset to the default account
  it('books on the chosen account', async () => {
    const { fetchMock, onDone } = renderDialog(null, () => json({}), twoAccounts)
    const account = await screen.findByLabelText('Konto')
    expect(account).toHaveValue('1')
    expect(within(account).queryByRole('option', { name: 'Alt' })).not.toBeInTheDocument()

    fillValid()
    fireEvent.change(account, { target: { value: '2' } })
    save()

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(sent(fetchMock, 'POST')?.body).toMatchObject({ accountId: 2 })
  })

  // R90: "Bezahlt aus" with a saving goal says what that does
  it('pays an expense from the chosen saving goal', async () => {
    choices = { ...noChoices, goals: [{ id: 7, name: 'Urlaub', available: 680, accountId: 4 }, { id: 8, name: 'Auto', available: 0, accountId: 4 }] }
    const { fetchMock, onDone } = renderDialog()
    const field = await screen.findByLabelText('Bezahlt aus')
    expect(field).toHaveValue('')
    // A goal without money pays nothing
    expect(within(field).getAllByRole('option').map((o) => textOf(o))).toEqual(['Budget des Monats', 'Urlaub · 680,00 €'])

    fillValid()
    fireEvent.change(field, { target: { value: 'G:7' } })
    expect(textOf(screen.getByRole('status'))).toBe('Urlaub zahlt 240,00 €, übrig 440,00 €')
    // It stands above the buttons, which stay in sight
    expect(screen.getByRole('status').parentElement).toHaveClass('dialog-actions')
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '700' } })
    expect(textOf(screen.getByRole('status'))).toBe('Urlaub zahlt 680,00 €, übrig 0,00 €20,00 € zählen im Budget')
    save()

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(sent(fetchMock, 'POST')?.body).toMatchObject({ amount: -700, savingGoalId: 7 })
  })

  it('starts at the goal it is opened for', async () => {
    choices = { ...noChoices, goals: [{ id: 7, name: 'Urlaub', available: 680, accountId: 4 }] }
    const { fetchMock } = renderDialog(null, () => json({}, 201), [], undefined, undefined, 'G:7')
    const field = await screen.findByLabelText('Bezahlt aus')
    expect(field).toHaveValue('G:7')
    fillValid()
    // What pays and what that does stand right below the amount
    const follows = (a: Element, b: Element) => (a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0
    expect(follows(field, screen.getByRole('status'))).toBe(true)
    expect(follows(screen.getByRole('status'), screen.getByLabelText('Beschreibung'))).toBe(true)
    save()
    await waitFor(() => expect(sent(fetchMock, 'POST')?.body).toMatchObject({ savingGoalId: 7 }))
  })

  it('takes the goal off an expense with Budget des Monats', async () => {
    choices = { ...noChoices, goals: [{ id: 6, name: 'Freizeit', available: 100, accountId: null }] }
    const { fetchMock } = renderDialog({ ...kino, savingGoalId: 6 }, () => json(kino))
    const field = await screen.findByLabelText('Bezahlt aus')
    expect(field).toHaveValue('G:6')
    fireEvent.change(field, { target: { value: '' } })
    save()
    await waitFor(() => expect(sent(fetchMock, 'PUT')).toBeDefined())
    expect(sent(fetchMock, 'PUT')?.body).toMatchObject({ noReserve: true })
    expect(sent(fetchMock, 'PUT')?.body.savingGoalId).toBeUndefined()
  })

  // Decision 66: a missing category is created in the window "Neue Kategorie" above the booking and chosen
  it('creates a new category and books on it', async () => {
    const { fetchMock, onDone } = renderDialog(null, (url) =>
      url.startsWith('/api/categories') ? json({ ...categories[0], id: 40, name: 'Spiele', icon: 'tag' }, 201) : json({}),
    )
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '20' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Brettspiel' } })
    fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: 'new' } })

    const created = screen.getByRole('dialog', { name: 'Neue Kategorie' })
    // A category of the first field gets no parent field; screen readers hear which window it lies on
    expect(within(created).queryByLabelText('Unterkategorie von (optional)')).not.toBeInTheDocument()
    expect(created).toHaveTextContent('über Neue Buchung')
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Spiele' } })
    // Its form does not save the booking below
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

    await waitFor(() => expect(screen.getByLabelText('Kategorie')).toHaveValue('40'))
    expect(screen.queryByRole('dialog', { name: 'Neue Kategorie' })).not.toBeInTheDocument()
    expect(sent(fetchMock, 'POST')).toEqual({
      url: '/api/categories',
      body: { name: 'Spiele', icon: 'tag', parentId: null },
    })
    expect(onDone).not.toHaveBeenCalled()

    save()
    await waitFor(() => expect(onDone).toHaveBeenCalled())
    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit | undefined)?.method === 'POST')
    expect(posts.map(([url]) => url)).toEqual(['/api/categories', '/api/transactions'])
    expect(JSON.parse(String((posts[1][1] as RequestInit).body))).toMatchObject({ categoryId: 40 })
  })

  it('closes only the window on top with Escape', async () => {
    const { onClose } = renderDialog()
    fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: 'new' } })

    const created = screen.getByRole('dialog', { name: 'Neue Kategorie' })
    fireEvent.keyDown(within(created).getByRole('textbox', { name: 'Name' }), { key: 'Escape' })

    expect(screen.queryByRole('dialog', { name: 'Neue Kategorie' })).not.toBeInTheDocument()
    expect(screen.getByRole('dialog', { name: 'Neue Buchung' })).toBeInTheDocument()
    expect(onClose).not.toHaveBeenCalled()
  })

  // 08.11.2026: the account field shows with one account too, so a second one can be created
  it('creates a new account from the account field and books on it', async () => {
    const { fetchMock, onDone } = renderDialog(
      null,
      (url) =>
        url.startsWith('/api/bank-accounts')
          ? json({ id: 5, name: 'Tagesgeld', iban: null, defaultAccount: false, archived: false, used: false }, 201)
          : json({}),
      [twoAccounts[0]],
    )
    const account = await screen.findByLabelText('Konto')
    expect(account).toHaveValue('1')
    fillValid()

    fireEvent.change(account, { target: { value: 'new' } })
    const created = screen.getByRole('dialog', { name: 'Neues Konto' })
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Tagesgeld' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Neues Konto' })).not.toBeInTheDocument())
    save()

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    const posts = fetchMock.mock.calls.filter(([, init]) => (init as RequestInit | undefined)?.method === 'POST')
    expect(posts.map(([url]) => url)).toEqual(['/api/bank-accounts', '/api/transactions'])
    expect(JSON.parse(String((posts[1][1] as RequestInit).body))).toMatchObject({ accountId: 5 })
  })

  // Decision 142
  it('chooses the existing category when a new one gets its name', async () => {
    renderDialog(null, () => json(categories[0]))
    fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: 'new' } })
    const created = screen.getByRole('dialog', { name: 'Neue Kategorie' })
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: categories[0].name.toLowerCase() } })
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

    await waitFor(() => expect(screen.getByLabelText('Kategorie')).toHaveValue(String(categories[0].id)))
    expect(screen.getByRole('status')).toHaveTextContent(`„${categories[0].name}“ gibt es schon.`)
    expect(screen.queryByRole('dialog', { name: 'Neue Kategorie' })).not.toBeInTheDocument()
  })

  it('shows the error of a category that cannot be created', async () => {
    renderDialog(null, () => json({ status: 409, detail: 'Speichern nicht möglich.' }, 409))
    fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: 'new' } })
    const created = screen.getByRole('dialog', { name: 'Neue Kategorie' })
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Wohnen' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

    expect(await within(created).findByRole('alert')).toHaveTextContent('Speichern nicht möglich.')
    expect(screen.getByLabelText('Kategorie')).toHaveValue('')
  })

  it('sends no account for a new booking on the default account', async () => {
    const { fetchMock, onDone } = renderDialog(null, () => json({}), twoAccounts)
    await screen.findByLabelText('Konto')
    fillValid()
    save()

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(sent(fetchMock, 'POST')?.body).not.toHaveProperty('accountId')
  })

  it('shows required-field messages in the dialog and sends nothing', () => {
    const { fetchMock } = renderDialog()
    fireEvent.change(screen.getByLabelText('Datum'), { target: { value: '' } })

    save()

    expect(screen.getByText('Der Betrag ist Pflicht.')).toBeInTheDocument()
    expect(screen.getByText('Die Beschreibung ist Pflicht.')).toBeInTheDocument()
    expect(screen.getByText('Das Datum ist Pflicht.')).toBeInTheDocument()
    // R37: a booking may be without a category
    expect(screen.queryByText('Die Kategorie ist Pflicht.')).not.toBeInTheDocument()
    expect(sent(fetchMock, 'POST')).toBeUndefined()
  })

  it.each(['0', '-5', '12.50', 'abc'])('rejects the amount %s', (amount) => {
    const { fetchMock } = renderDialog()
    fillValid()
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: amount } })

    save()

    expect(screen.getByLabelText('Betrag in Euro')).toHaveAttribute('aria-invalid', 'true')
    expect(sent(fetchMock, 'POST')).toBeUndefined()
  })

  // R11: entered positive, the switch sets the sign
  it('books an expense with a negative amount by default', async () => {
    const { fetchMock, onDone } = renderDialog()
    fillValid()

    save()

    await waitFor(() => expect(onDone).toHaveBeenCalledWith('Buchung gespeichert.'))
    expect(sent(fetchMock, 'POST')).toEqual({
      url: '/api/transactions',
      body: { amount: -240, description: 'Haftpflicht', categoryId: 1, date: '2026-10-18' },
    })
  })

  it('books income with a positive amount', async () => {
    const { fetchMock } = renderDialog()
    fireEvent.click(screen.getByRole('button', { name: 'Einnahme' }))
    fillValid()

    save()

    await waitFor(() => expect(sent(fetchMock, 'POST')?.body.amount).toBe(240))
  })

  // US27: the last used categories with the chosen sign, newest first, without archived ones
  it('offers the last used categories of the month for the chosen sign', async () => {
    const { fetchMock } = renderDialog()

    const quick = await screen.findByRole('group', { name: 'Zuletzt genutzt' })
    expect(fetchMock).toHaveBeenCalledWith('/api/transactions?month=2026-10', expect.anything())
    expect(within(quick).getAllByRole('button').map((b) => b.textContent)).toEqual(['Freizeit', 'Lebensmittel'])

    fireEvent.click(within(quick).getByRole('button', { name: 'Lebensmittel' }))
    expect(within(quick).getByRole('button', { name: 'Lebensmittel' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByLabelText('Kategorie')).toHaveValue('7')

    fireEvent.click(screen.getByRole('button', { name: 'Einnahme' }))
    expect(
      within(screen.getByRole('group', { name: 'Zuletzt genutzt' })).getAllByRole('button').map((b) => b.textContent),
    ).toEqual(['Gehalt'])
  })

  it('lists all active categories in the selection, without archived ones', () => {
    renderDialog()

    // R47: Umbuchung and Sparen are no categories any more
    const options = within(screen.getByLabelText('Kategorie')).getAllByRole('option').map((o) => o.textContent)
    expect(options).toEqual([
      'Kategorie wählen …',
      'Wohnen',
      'Freizeit',
      'Lebensmittel',
      'Gehalt',
      '+ Neue Kategorie …',
    ])
  })

  // R47: the kind Umbuchung is chosen at the top, without a category field
  it('opens a transfer with the kind Umbuchung chosen', () => {
    renderDialog({ ...kino, categoryId: null, categoryName: null, transfer: true, counted: false, calculationCategoryId: null, auto: false, fix: false })

    expect(screen.getByRole('button', { name: 'Umbuchung' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.queryByLabelText('Kategorie')).not.toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Zählt als Sparen' })).not.toBeChecked()
  })

  // Ticket #238: the counterpart of a transfer opens with a click; without one the name and IBAN of the import show
  it('shows the counterpart of a transfer and opens it', () => {
    const onOpen = vi.fn()
    renderDialog(
      { ...kino, amount: -200, categoryId: null, categoryName: null, transfer: true, counted: false, calculationCategoryId: null,
        counterpart: { id: 9, date: '2026-10-21', amount: 200, accountName: 'Tagesgeld' } },
      undefined, undefined, undefined, onOpen,
    )

    fireEvent.click(screen.getByRole('button', { name: /^Tagesgeld · 21\.10\.2026 · \+200,00\s€$/ }))
    expect(onOpen).toHaveBeenCalledWith(9)
    expect(screen.queryByText(/gelten für beide/)).not.toBeInTheDocument()
  })

  it('names the other account of a transfer that is not in the app', () => {
    renderDialog({ ...kino, categoryId: null, categoryName: null, transfer: true, counted: false, calculationCategoryId: null, counterpart: null,
      counterparty: 'Person A', counterpartyIban: 'DE89370400440532013000' })

    expect(screen.getByText('Gegenkonto, nicht in der App: Person A · DE89 3704 0044 0532 0130 00')).toBeInTheDocument()
  })

  it('shows a general server error in the dialog', async () => {
    renderDialog(null, () => json({ status: 409, detail: 'Etwas ist schiefgelaufen.' }, 409))
    fillValid()

    save()

    expect(await screen.findByRole('alert')).toHaveTextContent('Etwas ist schiefgelaufen.')
  })

  it('keeps an archived category of an edited entry', () => {
    renderDialog({ ...kino, categoryId: 30, categoryName: 'Kredite', accountId: 1, accountName: 'Girokonto' })

    expect(screen.getByLabelText('Kategorie')).toHaveValue('30')
  })

  it('deletes a single transaction after asking once more', async () => {
    const { fetchMock, onDone } = renderDialog(kino)

    fireEvent.click(screen.getByRole('button', { name: 'Löschen' }))
    expect(screen.getByText('Buchung wirklich löschen?')).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalledWith('/api/transactions/7', expect.objectContaining({ method: 'DELETE' }))

    fireEvent.click(screen.getByRole('button', { name: 'Endgültig löschen' }))

    await waitFor(() => expect(onDone).toHaveBeenCalledWith('Buchung gelöscht.'))
    expect(fetchMock).toHaveBeenCalledWith('/api/transactions/7', expect.objectContaining({ method: 'DELETE' }))
  })

  it('goes back from the delete question without deleting', () => {
    const { fetchMock } = renderDialog(kino)

    fireEvent.click(screen.getByRole('button', { name: 'Löschen' }))
    fireEvent.click(screen.getByRole('button', { name: 'Zurück' }))

    expect(screen.getByRole('button', { name: 'Speichern' })).toBeInTheDocument()
    expect(sent(fetchMock, 'DELETE')).toBeUndefined()
  })

  it('closes with Escape, the close button and Abbrechen', () => {
    const { onClose } = renderDialog()

    fireEvent.keyDown(screen.getByLabelText('Betrag in Euro'), { key: 'Escape' })
    fireEvent.click(screen.getByRole('button', { name: 'Schließen' }))
    fireEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))

    expect(onClose).toHaveBeenCalledTimes(3)
  })

  // 27f3, R49: Sparen with source and target account makes both bookings; the tick is preselected by the accounts
  it('books Sparen from one account to another', async () => {
    const { fetchMock } = renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '200' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Auf Tagesgeld' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    const target = await screen.findByLabelText('Auf Konto')
    const tick = screen.getByRole('checkbox', { name: 'Zählt als Sparen' })
    expect(tick).not.toBeChecked()
    fireEvent.change(target, { target: { value: '2' } })
    expect(tick).toBeChecked()
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')!.body).toMatchObject({
      amount: -200, transfer: true, saving: true, withdrawal: false, targetAccountId: 2,
    })
  })

  // Decision E43: a transfer that counts as Sparen may fulfil an open saving rate of the plan
  it('links a saving transfer to the chosen saving rate', async () => {
    terms = [{
      itemId: 5, itemKey: 'depot-key', name: 'Depot', date: '2026-10-08', dueDate: '2026-10-08', amount: -60,
      categoryId: null, categoryName: null, accountId: 1, entryMode: 'MANUAL', group: 'SAVING', status: 'MISSED', open: true, bookedAmount: null, targetAccountId: null, inDepot: false, run: null,
      transactionId: null, linked: false,
    } as Term]
    try {
      const { fetchMock } = renderDialog(null, () => json({}, 201), giroAndSavings)
      fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '60' } })
      fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Depot' } })
      fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
      await screen.findAllByRole('option', { name: 'Tagesgeld' })
      // Only once it counts as Sparen
      expect(screen.queryByLabelText('Geplante Sparrate')).not.toBeInTheDocument()
      fireEvent.change(await screen.findByLabelText('Auf Konto'), { target: { value: '2' } })
      const field = await screen.findByLabelText('Geplante Sparrate')
      expect(field).toHaveValue('none')
      fireEvent.change(field, { target: { value: '5|2026-10-08' } })
      fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

      await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
      expect(sent(fetchMock, 'POST')!.body).toMatchObject({
        transfer: true, saving: true, replaces: { itemId: 5, date: '2026-10-08' },
      })
    } finally {
      terms = []
    }
  })

  // R49: from set-aside back to available money the tick is preselected too (Entsparen); it can be taken off
  it('preselects Entsparen and books a neutral transfer without the tick', async () => {
    const { fetchMock } = renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '50' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Zurück' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    fireEvent.change(await screen.findByLabelText('Von Konto'), { target: { value: '2' } })
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '1' } })
    const tick = screen.getByRole('checkbox', { name: 'Zählt als Sparen' })
    expect(tick).toBeChecked()
    // E31: back to the everyday account Entsparen is preselected
    expect(screen.getByRole('button', { name: 'Entsparen' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(tick)
    // Without the tick the direction is hidden
    expect(screen.queryByRole('group', { name: 'Richtung' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    const body = sent(fetchMock, 'POST')!.body as Record<string, unknown>
    expect(body).toMatchObject({ amount: -50, transfer: true, accountId: 2, targetAccountId: 1 })
    expect(body.saving).toBeUndefined()
  })

  // Ticket #234: money from an account not kept in the app is only the incoming booking on the target
  it('books a transfer from outside the app as the incoming booking on the target', async () => {
    const { fetchMock } = renderDialog(null, () => json({}, 201), twoAccounts)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '80' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Von Person A' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    const source = await screen.findByLabelText('Von Konto')
    fireEvent.change(source, { target: { value: 'outside' } })
    const target = screen.getByLabelText('Auf Konto')
    // Both sides outside the app is not possible: the target offers only own accounts
    expect(within(target).queryByRole('option', { name: 'nicht in der App' })).not.toBeInTheDocument()
    expect(target).toHaveValue('1')
    fireEvent.change(target, { target: { value: '2' } })
    expect(screen.getByText('Gebucht wird nur der Eingang auf diesem Konto.')).toBeInTheDocument()
    // decision of 13.12.2026: from outside the app neutral by default
    expect(screen.getByRole('checkbox', { name: 'Zählt als Sparen' })).not.toBeChecked()
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    const body = sent(fetchMock, 'POST')!.body as Record<string, unknown>
    expect(body).toMatchObject({ amount: 80, transfer: true, accountId: 2 })
    expect(body.targetAccountId).toBeUndefined()
  })

  it('books Sparen from outside the app on the default account when the tick is set', async () => {
    const { fetchMock } = renderDialog(null, () => json({}, 201), twoAccounts)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '50' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Geschenk' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    fireEvent.change(await screen.findByLabelText('Von Konto'), { target: { value: 'outside' } })
    fireEvent.click(screen.getByRole('checkbox', { name: 'Zählt als Sparen' }))
    // E31: into available money from outside Entsparen is preselected; the user chooses Sparen
    expect(screen.getByRole('button', { name: 'Entsparen' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(screen.getByRole('button', { name: 'Sparen' }))
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')!.body).toMatchObject({
      amount: 50, transfer: true, saving: true, withdrawal: false, accountId: 1,
    })
  })

  it('goes back to an own account when the kind is no transfer any more', async () => {
    const { fetchMock } = renderDialog(null, () => json({}, 201), twoAccounts)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '12' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Kino' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    fireEvent.change(await screen.findByLabelText('Von Konto'), { target: { value: 'outside' } })
    fireEvent.click(screen.getByRole('button', { name: 'Ausgabe' }))
    fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: '6' } })

    expect(screen.getByLabelText('Konto')).toHaveValue('1')
    expect(within(screen.getByLabelText('Konto')).queryByRole('option', { name: 'nicht in der App' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')!.body).toMatchObject({ amount: -12, categoryId: 6 })
  })

  // R50: Sparen may have a category, in its own line below the tick
  it('sends the category of Sparen', async () => {
    const { fetchMock } = renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '100' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'ETF' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    fireEvent.change(await screen.findByLabelText('Auf Konto'), { target: { value: '2' } })
    fireEvent.change(screen.getByLabelText('Kategorie (optional)'), { target: { value: '6' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')!.body).toMatchObject({ saving: true, categoryId: 6, targetAccountId: 2 })
  })

  const kfzTerm: Term = {
    itemId: 9, itemKey: 'kfz-key', name: 'Kfz-Versicherung', date: '2026-10-01', dueDate: '2026-10-01', amount: -1200,
    categoryId: 1, categoryName: 'Wohnen', accountId: 1, entryMode: 'MANUAL', group: 'FIXED', status: 'EXPECTED', open: true, bookedAmount: null, targetAccountId: null, inDepot: false, run: null,
    transactionId: null, linked: false,
  }

  const kfzChoice = { itemId: 9, itemKey: 'kfz-key', date: '2026-10-01', name: 'Kfz-Versicherung', amount: 1200, reserve: 1000 }
  const kfzReserve = { itemKey: 'kfz-key', name: 'Kfz-Versicherung', available: 1000, monthly: 100, accountId: 2 }

  // R91: the reserve is suggested when the account and its monthly rate fit
  it('suggests the reserve a transfer is for', async () => {
    choices = { ...noChoices, reserves: [kfzReserve], goals: [{ id: 7, name: 'Urlaub', available: 0, accountId: 2 }] }
    const { fetchMock } = renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '100' } })
    fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Kfz' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    expect(screen.queryByLabelText('Für (optional)')).not.toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '2' } })
    const field = await screen.findByLabelText('Für (optional)')
    expect(field).toHaveValue('R:kfz-key')
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '90' } })
    expect(field).toHaveValue('')
    fireEvent.change(field, { target: { value: 'G:7' } })
    save()

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')?.body).toMatchObject({ transfer: true, saving: true, targetAccountId: 2, savingGoalId: 7 })
  })

  // R91: "Geplante Sparrate" sets the goal of the Sparrate
  it('takes the goal of the chosen saving rate', async () => {
    terms = [{ ...kfzTerm, itemId: 5, itemKey: 'rate-key', name: 'Urlaub', amount: -150, group: 'SAVING' }]
    choices = { ...noChoices, goals: [{ id: 7, name: 'Urlaub', available: 0, accountId: 2 }] }
    goals = [{ id: 7, name: 'Urlaub', rate: { itemKey: 'rate-key' } }]
    renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '2' } })
    fireEvent.change(await screen.findByLabelText('Geplante Sparrate'), { target: { value: '5|2026-10-01' } })
    expect(screen.getByLabelText('Für (optional)')).toHaveValue('G:7')
    expect(screen.getByLabelText('Für (optional)')).toBeDisabled()
  })

  // R95: a transfer over exactly what is paid already only brings the money back
  it('does not preselect Sparen for a transfer that settles a refund', async () => {
    potAccounts = [{ accountId: 2, refund: { toAccountId: 1, toName: 'Girokonto', amount: 480 } }]
    renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '470' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    fireEvent.change(screen.getByLabelText('Von Konto'), { target: { value: '2' } })
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '1' } })
    const tick = screen.getByRole('checkbox', { name: 'Zählt als Sparen' })
    expect(tick).toBeChecked()
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '480' } })
    await waitFor(() => expect(tick).not.toBeChecked())
  })

  it('does not preselect Sparen for a transfer of an assigned leftover', async () => {
    potAccounts = [{ accountId: 2, refund: null, toMove: { fromAccountId: 1, fromAccountName: 'Girokonto', amount: 90 } }]
    renderDialog(null, () => json({}, 201), giroAndSavings)
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '80' } })
    fireEvent.click(screen.getByRole('button', { name: 'Umbuchung' }))
    await screen.findAllByRole('option', { name: 'Tagesgeld' })
    fireEvent.change(screen.getByLabelText('Auf Konto'), { target: { value: '2' } })
    const tick = screen.getByRole('checkbox', { name: 'Zählt als Sparen' })
    expect(tick).toBeChecked()
    fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '90' } })
    await waitFor(() => expect(tick).not.toBeChecked())
  })

  it('links a new expense to the chosen planned payment', async () => {
    choices = { ...noChoices, terms: [kfzChoice], reserves: [kfzReserve] }
    terms = [kfzTerm]
    const { fetchMock } = renderDialog(null, () => json({}, 201))
    fillValid()
    const field = await screen.findByLabelText('Bezahlt aus')
    expect(field).toHaveValue('')
    // Its reserve stands with the payment, not once more
    await waitFor(() =>
      expect(within(field).getAllByRole('option').map((o) => textOf(o))).toEqual([
        'Budget des Monats',
        'Kfz-Versicherung · fällig 01.10.2026 · 1.200,00 € · Rücklage 1.000,00 €',
      ]),
    )
    fireEvent.change(field, { target: { value: 'T:9|2026-10-01' } })
    save()

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')?.body).toMatchObject({ replaces: { itemId: 9, date: '2026-10-01' } })
  })

  it('preselects the term the backend finds for the values of a new expense', async () => {
    choices = { ...noChoices, terms: [kfzChoice] }
    matched = kfzTerm
    const { fetchMock } = renderDialog(null, () => json({}, 201))
    fillValid()
    const field = await screen.findByLabelText('Bezahlt aus')
    await waitFor(() => expect(field).toHaveValue('T:9|2026-10-01'))
    expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith('/api/terms/match?date=2026-10-18'))).toBe(true)
    save()

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')?.body).toMatchObject({ replaces: { itemId: 9, date: '2026-10-01' } })
  })

  it('sends no term when nothing matches and the field stays on the budget', async () => {
    choices = { ...noChoices, terms: [kfzChoice] }
    const { fetchMock } = renderDialog(null, () => json({}, 201))
    fillValid()
    const field = await screen.findByLabelText('Bezahlt aus')
    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith('/api/terms/match'))).toBe(true))
    expect(field).toHaveValue('')
    save()

    await waitFor(() => expect(sent(fetchMock, 'POST')).toBeDefined())
    expect(sent(fetchMock, 'POST')?.body.replaces).toBeUndefined()
    expect(sent(fetchMock, 'POST')?.body.noReserve).toBeUndefined()
  })

  it('shows the term an entry fulfils and takes it out of the reserve with Budget des Monats', async () => {
    terms = [{ ...kfzTerm, status: 'FULFILLED', open: false, transactionId: 12, linked: true }]
    const payment: Transaction = {
      id: 12, amount: -1200, description: 'Kfz-Versicherung', date: '2026-10-01', categoryId: 1, categoryName: 'Wohnen',
      accountId: 1, accountName: 'Girokonto', transfer: false, counted: true, calculationCategoryId: 1, auto: false, fix: true, reserveItemKey: 'kfz-key',
    }
    const { fetchMock } = renderDialog(payment, () => json(payment))
    const field = await screen.findByLabelText('Bezahlt aus')
    await waitFor(() => expect(field).toHaveValue('T:9|2026-10-01'))

    fireEvent.change(field, { target: { value: '' } })
    save()
    await waitFor(() => expect(sent(fetchMock, 'PUT')).toBeDefined())
    expect(sent(fetchMock, 'PUT')?.body).toMatchObject({ noReserve: true })
    expect(sent(fetchMock, 'PUT')?.body.replaces).toBeUndefined()
  })

  // US37 (14.11.2026): "Kategorie" lists only top-level categories, "Unterkategorie (optional)" those of the chosen one
  describe('subcategories', () => {
    it('offers the subcategories of the chosen category in a second field and books on the subcategory', async () => {
      const { fetchMock, onDone } = renderDialog()
      expect(screen.queryByLabelText('Unterkategorie (optional)')).not.toBeInTheDocument()
      expect(within(screen.getByLabelText('Kategorie')).queryByRole('option', { name: /Kino/ })).not.toBeInTheDocument()

      fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '12' } })
      fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Kinoabend' } })
      fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: '6' } })
      const sub = screen.getByLabelText('Unterkategorie (optional)')
      expect(within(sub).getAllByRole('option').map((o) => o.textContent)).toEqual([
        '– keine –',
        'Kino',
        '+ Neue Unterkategorie …',
      ])
      fireEvent.change(sub, { target: { value: '61' } })
      save()

      await waitFor(() => expect(onDone).toHaveBeenCalled())
      expect(sent(fetchMock, 'POST')?.body).toMatchObject({ categoryId: 61 })
    })

    it('books on the category itself with "– keine –"', async () => {
      const { fetchMock, onDone } = renderDialog()
      fireEvent.change(screen.getByLabelText('Betrag in Euro'), { target: { value: '12' } })
      fireEvent.change(screen.getByLabelText('Beschreibung'), { target: { value: 'Konzert' } })
      fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: '6' } })
      fireEvent.change(screen.getByLabelText('Unterkategorie (optional)'), { target: { value: '61' } })
      fireEvent.change(screen.getByLabelText('Unterkategorie (optional)'), { target: { value: '' } })
      save()

      await waitFor(() => expect(onDone).toHaveBeenCalled())
      expect(sent(fetchMock, 'POST')?.body).toMatchObject({ categoryId: 6 })
    })

    it('shows the category and the subcategory of an entry booked on a subcategory', () => {
      renderDialog({ ...kino, categoryId: 61, categoryName: 'Freizeit › Kino' })

      expect(screen.getByLabelText('Kategorie')).toHaveValue('6')
      expect(screen.getByLabelText('Unterkategorie (optional)')).toHaveValue('61')
    })

    it('creates a new subcategory below the chosen category and chooses it', async () => {
      const { fetchMock } = renderDialog(null, (url) =>
        url.startsWith('/api/categories')
          ? json({ ...categories[1], id: 62, name: 'Theater', parentId: 6, path: 'Freizeit › Theater' }, 201)
          : json({}),
      )
      fireEvent.change(screen.getByLabelText('Kategorie'), { target: { value: '6' } })
      fireEvent.change(screen.getByLabelText('Unterkategorie (optional)'), { target: { value: 'new' } })
      const created = screen.getByRole('dialog', { name: 'Neue Unterkategorie von Freizeit' })
      // The parent comes from the selection, so the window asks no parent
      expect(within(created).queryByLabelText('Unterkategorie von (optional)')).not.toBeInTheDocument()
      fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Theater' } })
      fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

      await waitFor(() => expect(screen.getByLabelText('Unterkategorie (optional)')).toHaveValue('62'))
      expect(screen.getByLabelText('Kategorie')).toHaveValue('6')
      expect(sent(fetchMock, 'POST')).toEqual({
        url: '/api/categories',
        body: { name: 'Theater', icon: 'music', parentId: 6 },
      })
    })
  })
})

// R35, R37: below stage 4 the dialog asks for the kind instead of a category
describe('BookingDialog in stage 3', () => {
  afterEach(() => vi.unstubAllGlobals())

  // R47: below stage 4 the three kinds at the top replace the field Zählt als; there is no category
  it('shows the three kinds and no category', async () => {
    const fetchMock = vi.fn((url: string, init?: RequestInit) => {
      if (init?.method) {
        return json({ ...recent[0], id: 99, categoryId: null })
      }
      if (url === '/api/auth/me') {
        return json({ id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage: 3, setupDone: true })
      }
      return json(url.startsWith('/api/pots/choices') ? noChoices : [])
    })
    vi.stubGlobal('fetch', fetchMock)
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <BookingDialog categories={categories} entry={null} defaultDate="2026-10-18" onClose={vi.fn()} onDone={vi.fn()} />
      </QueryClientProvider>,
    )

    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith('/api/auth/me', expect.anything()))
    expect(within(screen.getByRole('group', { name: 'Art' })).getAllByRole('button').map((b) => b.textContent)).toEqual([
      'Ausgabe',
      'Einnahme',
      'Umbuchung',
    ])
    await waitFor(() => expect(screen.queryByText('Kategorie')).not.toBeInTheDocument())
    expect(screen.queryByLabelText('Zählt als')).not.toBeInTheDocument()
  })

  describe('errors stay in sight', () => {
    const scrollIntoView = vi.fn()
    beforeEach(() => {
      scrollIntoView.mockClear()
      Element.prototype.scrollIntoView = scrollIntoView
    })

    it('scrolls to the first field error on every submit, not while typing', () => {
      renderDialog()
      fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
      expect(scrollIntoView.mock.contexts[0]).toHaveTextContent('Der Betrag ist Pflicht.')
      fireEvent.change(screen.getByLabelText(/^Beschreibung/), { target: { value: 'Markt' } })
      expect(scrollIntoView).toHaveBeenCalledTimes(1)
      fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
      expect(scrollIntoView).toHaveBeenCalledTimes(2)
    })

    it('scrolls to a field error of the server', async () => {
      renderDialog(null, () => json({ status: 400, errors: [{ field: 'date', message: 'Das Datum passt nicht.' }] }, 400))
      fillValid()
      fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
      expect(await screen.findByRole('alert')).toHaveTextContent('Das Datum passt nicht.')
      expect(scrollIntoView.mock.contexts.at(-1)).toBe(screen.getByRole('alert'))
    })

    it('shows a server error of a field without a place for it above the buttons', async () => {
      renderDialog(null, () => json({ status: 400, errors: [{ field: 'savingGoalId', message: 'Das Sparziel existiert nicht.' }] }, 400))
      fillValid()
      fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
      const alert = await screen.findByRole('alert')
      expect(alert).toHaveTextContent('Das Sparziel existiert nicht.')
      expect(alert.closest('.dialog-actions')).not.toBeNull()
    })
  })
})

