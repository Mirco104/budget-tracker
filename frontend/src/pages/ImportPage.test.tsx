import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { ImportBatch, ImportEntry, ImportPreview } from '../api/imports'
import type { BankAccount, Category } from '../api/types'
import { ImportPage } from './ImportPage'

// Fictional values, shaped like the backend responses.
const categories: Category[] = [
  // Alphabetical, as the backend sends them (decision 38)
  { id: 9, name: 'Alt', icon: 'tag', archived: true, incomeOnly: false, parentId: null, path: 'Alt' },
  { id: 8, name: 'Freizeit', icon: 'music', archived: false, incomeOnly: false, parentId: null, path: 'Freizeit' },
  { id: 81, name: 'Kino', icon: 'music', archived: false, incomeOnly: false, parentId: 8, path: 'Freizeit › Kino' },
  { id: 1, name: 'Wohnen', icon: 'home', archived: false, incomeOnly: false, parentId: null, path: 'Wohnen' },
]
const accounts: BankAccount[] = [
  { id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true },
  { id: 2, name: 'C24 Ausgabenkonto', iban: null, defaultAccount: false, archived: false, used: true },
]

function entry(values: Partial<ImportEntry>): ImportEntry {
  return {
    line: 2, status: 'NEW', reason: null, fingerprint: 'f'.repeat(64), source: 'C24:Ausgabenkonto', date: '2026-11-04',
    amount: -2.99, description: 'Spiele Shop', counterparty: 'Spiele Shop', bankCategory: null, suggestionKey: 'spiele shop',
    categoryId: null, certain: false, transfer: false, transferCertain: false, transferPeerId: null, transferPeer: null, replaces: null, duplicateOf: null, details: null,
    ...values,
  }
}

const preview: ImportPreview = {
  profile: 'C24',
  profileLabel: 'C24',
  rows: 7,
  newRows: 5,
  duplicates: 1,
  skipped: 1,
  sources: [
    { key: 'C24:Ausgabenkonto', name: 'Ausgabenkonto', accountId: null, suggestedName: 'C24 Ausgabenkonto', balanceDate: null, balanceAmount: null },
    { key: 'C24:Pocket Urlaub', name: 'Pocket Urlaub', accountId: null, suggestedName: 'C24 Pocket Urlaub', balanceDate: null, balanceAmount: null },
  ],
  entries: [
    entry({ line: 2, fingerprint: 'a'.repeat(64), description: 'Kino Nord', suggestionKey: 'kino nord', categoryId: 8, certain: true, replaces: { recurringId: 3, date: '2026-11-03', description: 'Kino-Abo', amount: 2.99, categoryId: 8 } }),
    entry({ line: 3, fingerprint: 'b'.repeat(64), description: 'Spiele Shop', categoryId: 8, certain: false, bankCategory: 'Freizeit & Unterhaltung' }),
    entry({ line: 4, fingerprint: 'c'.repeat(64), description: 'Spiele Shop', amount: -4.99, categoryId: 8, certain: false }),
    entry({ line: 5, fingerprint: 'd'.repeat(64), description: 'Auf Pocket', amount: -100, source: 'C24:Pocket Urlaub', suggestionKey: 'auf pocket', transfer: true, transferPeerId: 77, transferPeer: { line: null, date: '2026-11-04', description: 'Von Ausgabenkonto', amount: 100, accountName: 'Girokonto' } }),
    entry({ line: 6, fingerprint: 'e'.repeat(64), status: 'POSSIBLE_DUPLICATE', description: 'Bäcker', suggestionKey: 'bäcker', amount: -3.1, duplicateOf: { id: 5, date: '2026-11-03', description: 'Brötchen' } }),
    entry({ line: 7, fingerprint: '1'.repeat(64), status: 'DUPLICATE', reason: 'schon importiert', description: 'Alt' }),
    { ...entry({ line: 8 }), status: 'SKIPPED', reason: 'vorgemerkt (noch nicht gebucht)', fingerprint: null, description: null, amount: null, date: null },
  ],
  series: [],
  budgetSuggestions: [],
  income: { average: null, minimum: null, months: 0 },
}

const batches: ImportBatch[] = [
  { id: 4, profile: 'N26', profileLabel: 'N26', createdAt: '2026-11-07T20:15:00Z', firstDate: '2026-10-01', lastDate: '2026-10-31', count: 12 },
]

function json(body: unknown, status = 200) {
  return Promise.resolve(new Response(JSON.stringify(body), { status }))
}

// The signed-in user of a test; most tests do not need one
let currentMe: unknown = []
let client: QueryClient

function renderPage(previewAnswer: () => Promise<Response> = () => json(preview)) {
  let currentCategories = categories
  let currentAccounts = accounts
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    if (url === '/api/auth/me') {
      return json(currentMe)
    }
    if (init?.method === 'DELETE') {
      return Promise.resolve(new Response(null, { status: 204 }))
    }
    if (url === '/api/imports/preview') {
      return previewAnswer()
    }
    if (url === '/api/imports' && init?.method === 'POST') {
      return json({ batch: { ...batches[0], id: 5, profile: 'C24', profileLabel: 'C24', firstDate: '2026-11-04', lastDate: '2026-11-04', count: 4 }, created: 4, skippedDuplicates: 0 }, 201)
    }
    if (url.startsWith('/api/imports')) {
      return json(batches)
    }
    if (url === '/api/bank-accounts' && init?.method === 'POST') {
      const { name } = JSON.parse(String(init.body)) as { name: string }
      if (currentAccounts.some((a) => a.name.toLowerCase() === name.toLowerCase())) {
        return json({ status: 409, detail: `Ein Konto mit dem Namen "${name}" gibt es schon.` }, 409)
      }
      const created: BankAccount = { id: 7, name, iban: null, defaultAccount: false, archived: false, used: false }
      currentAccounts = [...currentAccounts, created]
      return json(created, 201)
    }
    if (url.startsWith('/api/bank-accounts')) {
      return json(currentAccounts)
    }
    if (url === '/api/recurring-transactions' && init?.method === 'POST') {
      return json({ id: 9 }, 201)
    }
    if (url === '/api/bank-category-mappings' && init?.method === 'PUT') {
      const body = JSON.parse(String(init.body)) as { mappings: { bankCategory: string; categoryId?: number }[] }
      return json(body.mappings.map((m) => ({ bankCategory: m.bankCategory, categoryId: m.categoryId ?? 50 })))
    }
    if (url === '/api/categories' && init?.method === 'POST') {
      const { name, parentId = null } = JSON.parse(String(init.body)) as { name: string; parentId?: number | null }
      if (name.toLowerCase() === 'wohnen') {
        // Decision 142: the existing category
        return json(currentCategories.find((c) => c.name === 'Wohnen'))
      }
      const parent = currentCategories.find((c) => c.id === parentId)
      const created: Category = {
        ...categories[2],
        id: 50,
        name,
        path: parent ? `${parent.name} › ${name}` : name,
        parentId,
        icon: 'tag',
      }
      currentCategories = [...currentCategories, created]
      return json(created, 201)
    }
    return url.startsWith('/api/categories') ? json(currentCategories) : json([])
  })
  vi.stubGlobal('fetch', fetchMock)
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <ImportPage />
    </QueryClientProvider>,
  )
  return fetchMock
}

type Step = 'account' | 'recurring' | 'review'

// Decision 103: the import runs in steps; most tests look at the rows, so they go on to Buchungen prüfen
async function upload({ step = 'review' }: { step?: Step } = {}) {
  const file = new File(['Transaktionstyp,Buchungsdatum'], 'export.csv', { type: 'text/csv' })
  fireEvent.change(screen.getByLabelText('CSV-Datei wählen'), { target: { files: [file] } })
  await screen.findByRole('region', { name: 'Datei' })
  if (step === 'account') {
    return
  }
  next()
  if (step === 'recurring') {
    return
  }
  next()
}

function next() {
  fireEvent.click(screen.getByRole('button', { name: /^Weiter/ }))
}

// Decision 109: the rows are stored from the summary
function commitAll(label: string | RegExp = /Buchungen? übernehmen$/) {
  fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))
  fireEvent.click(screen.getByRole('button', { name: label }))
}

function row(name: string) {
  return within(screen.getByRole('list', { name: 'Neue Buchungen' })).getAllByRole('listitem', { name })
}

function sent(fetchMock: ReturnType<typeof vi.fn>, url: string) {
  const call = fetchMock.mock.calls.find(([u, init]) => u === url && (init as RequestInit | undefined)?.method === 'POST')
  return call ? (call[1] as RequestInit) : undefined
}

function body(fetchMock: ReturnType<typeof vi.fn>) {
  return JSON.parse(String(sent(fetchMock, '/api/imports')?.body))
}

// Decision 107: the filters with several values
function openFilter(label: string) {
  fireEvent.click(screen.getByRole('button', { name: new RegExp(`^${label} filtern:`) }))
  return screen.getByRole('group', { name: `${label} filtern` })
}

function closeFilter() {
  fireEvent.keyDown(document, { key: 'Escape' })
}

function chooseFilter(label: string, option: string) {
  fireEvent.click(within(openFilter(label)).getByRole('checkbox', { name: option }))
  closeFilter()
}

function filterOptions(label: string) {
  const options = within(openFilter(label))
    .getAllByRole('checkbox')
    .map((box) => `${box.getAttribute('aria-label')} (${box.closest('label')?.querySelector('.multi-filter-count')?.textContent})`)
  closeFilter()
  return options
}

function listed() {
  return within(screen.getByRole('list', { name: 'Neue Buchungen' }))
    .queryAllByRole('listitem')
    .map((item) => item.getAttribute('aria-label'))
}

const spielSeries = {
  lines: [3, 4], startDate: '2026-08-01', amount: -4.99, lowest: -4.99, highest: -4.99, description: 'Spiele Shop',
  source: 'C24:Ausgabenkonto', categoryId: 8,
}

describe('ImportPage', () => {
  // Decision 103: the steps of the import
  it('leads through the steps and back', async () => {
    renderPage()
    await upload({ step: 'account' })

    const steps = screen.getByRole('list', { name: 'Schritte' })
    expect(within(steps).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '1. Konto',
      '2. Regelmäßige Buchungen',
      '3. Buchungen prüfen',
      '4. Übernehmen',
    ])
    expect(screen.getByText('Schritt 1 von 4')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Andere Datei' })).toBeInTheDocument()

    next()
    expect(screen.getByRole('region', { name: 'Schon in deiner Planung' })).toBeInTheDocument()
    next()
    expect(screen.getByRole('region', { name: 'Buchungen prüfen' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))
    expect(screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })).toBeInTheDocument()

    // A done step opens again from the bar, a later one cannot be opened
    fireEvent.click(within(steps).getByRole('button', { name: '1. Konto' }))
    expect(screen.getByRole('region', { name: 'Datei' })).toBeInTheDocument()
    expect(within(steps).queryByRole('button', { name: '4. Übernehmen' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Andere Datei' }))
    expect(screen.getByLabelText('CSV-Datei wählen')).toBeInTheDocument()
  })

  // Ticket #162, decision 72
  it('offers the chosen category to the open rows with the same description and IBAN', async () => {
    renderPage()
    await upload()
    const [first, second] = row('Spiele Shop')

    fireEvent.change(within(first).getByRole('combobox', { name: 'Kategorie für Spiele Shop' }), { target: { value: '1' } })
    const offer = within(first).getByRole('group', { name: 'Gleiche Buchungen wie Spiele Shop' })
    expect(offer).toHaveTextContent('Auch für 1 weitere Buchung mit „Spiele Shop“ übernehmen?')
    expect(within(second).getByRole('combobox', { name: 'Kategorie für Spiele Shop' })).toHaveValue('')

    fireEvent.click(within(offer).getByRole('button', { name: 'Übernehmen' }))

    expect(within(second).getByRole('combobox', { name: 'Kategorie für Spiele Shop' })).toHaveValue('1')
    expect(screen.getByRole('status')).toHaveTextContent('1 weitere Buchung „Wohnen“ zugeordnet.')
    expect(screen.queryByRole('group', { name: 'Gleiche Buchungen wie Spiele Shop' })).not.toBeInTheDocument()
  })

  it('lets the offer go with Nein and makes none for a transfer (ticket #162)', async () => {
    renderPage()
    await upload()
    const [first, second] = row('Spiele Shop')

    fireEvent.change(within(first).getByRole('combobox', { name: 'Kategorie für Spiele Shop' }), { target: { value: '1' } })
    fireEvent.click(within(first).getByRole('button', { name: 'Nein' }))
    expect(screen.queryByRole('group', { name: 'Gleiche Buchungen wie Spiele Shop' })).not.toBeInTheDocument()
    expect(within(second).getByRole('combobox', { name: 'Kategorie für Spiele Shop' })).toHaveValue('')

    setKind(second, 'Spiele Shop', 'transfer')
    expect(screen.queryByRole('group', { name: 'Gleiche Buchungen wie Spiele Shop' })).not.toBeInTheDocument()
  })

  it('makes no offer for rows with another IBAN (ticket #162)', async () => {
    const details = (iban: string) => ({ counterpartyIban: iban, purpose: null, kind: null, valueDate: null, mandateId: null, creditorId: null })
    renderPage(() =>
      json({
        ...preview,
        entries: [
          entry({ line: 2, fingerprint: 'a'.repeat(64), description: 'Miete', details: details('DE02 1203 0000 0000 2020 51') }),
          entry({ line: 3, fingerprint: 'b'.repeat(64), description: 'Miete', details: details('DE88 1001 0010 0000 0000 00') }),
          entry({ line: 4, fingerprint: 'c'.repeat(64), description: 'miete ', details: details('DE02120300000000202051') }),
        ],
      }),
    )
    await upload()
    const [first] = row('Miete')

    fireEvent.change(within(first).getByRole('combobox', { name: 'Kategorie für Miete' }), { target: { value: '1' } })

    expect(within(first).getByRole('group', { name: 'Gleiche Buchungen wie Miete' })).toHaveTextContent(
      'Auch für 1 weitere Buchung mit „Miete“ und gleicher IBAN übernehmen?',
    )
  })

  it('says so when the file is fully imported already (ticket #161)', async () => {
    const all: ImportPreview = {
      ...preview, rows: 2, newRows: 0, duplicates: 2, skipped: 0,
      entries: [
        entry({ line: 2, fingerprint: '1'.repeat(64), status: 'DUPLICATE', reason: 'schon importiert', description: 'Alt' }),
        entry({ line: 3, fingerprint: '2'.repeat(64), status: 'DUPLICATE', reason: 'schon importiert', description: 'Älter' }),
      ],
    }
    renderPage(() => json(all))
    await upload({ step: 'account' })

    expect(screen.getByRole('status')).toHaveTextContent(
      'Diese Datei ist schon vollständig importiert. Es wird keine Buchung übernommen.',
    )
    expect(screen.queryByRole('button', { name: /übernehmen/ })).not.toBeInTheDocument()
  })

  it('says so when a file has no new rows but not only duplicates (ticket #161)', async () => {
    const none: ImportPreview = {
      ...preview, rows: 2, newRows: 0, duplicates: 1, skipped: 1,
      entries: [
        entry({ line: 2, fingerprint: '1'.repeat(64), status: 'DUPLICATE', reason: 'schon importiert', description: 'Alt' }),
        { ...entry({ line: 3 }), status: 'SKIPPED', reason: 'vorgemerkt (noch nicht gebucht)', fingerprint: null, description: null, amount: null, date: null },
      ],
    }
    renderPage(() => json(none))
    await upload({ step: 'account' })

    expect(screen.getByRole('status')).toHaveTextContent('In dieser Datei gibt es keine Buchungen, die noch nicht angelegt sind.')
  })

  it('shows no such notice while there are new rows (ticket #161)', async () => {
    renderPage()
    await upload({ step: 'account' })

    expect(screen.queryByText(/schon vollständig importiert/)).not.toBeInTheDocument()
  })

  it('names the supported banks, the Sparkasse, the VR-Bank, the Deutsche Bank and PayPal included (decisions 47, 64, 76, 95)', () => {
    renderPage()

    expect(screen.getByRole('region', { name: 'Datei wählen' })).toHaveTextContent(
      'Unterstützt werden C24, Trade Republic, N26, die Sparkasse (alle vier CSV-Exporte), die VR-Bank (Volks- und Raiffeisenbanken), die Deutsche Bank (Kontoumsätze) und PayPal (Aktivitäten).',
    )
  })

  // Decision 104: the step Konto
  it('uploads the file as multipart and shows its numbers and accounts in the step Konto', async () => {
    const fetchMock = renderPage()
    await upload({ step: 'account' })

    const init = sent(fetchMock, '/api/imports/preview')
    expect(init?.body).toBeInstanceOf(FormData)
    expect(new Headers(init?.headers).has('Content-Type')).toBe(false)
    const file = screen.getByRole('region', { name: 'Datei' })
    expect(file).toHaveTextContent('Die Datei enthält 7 Buchungen. Davon sind 5 neu.')
    expect(file).toHaveTextContent('5 neu')
    expect(file).toHaveTextContent('1 schon importiertAus einem früheren Import. Sie werden nicht doppelt angelegt.')
    expect(file).toHaveTextContent('1 vorgemerktBei der Bank noch nicht gebucht. Sie kommen mit dem nächsten Export.')
    const accountsCard = screen.getByRole('region', { name: 'Zu welchen Konten gehört die Datei?' })
    expect(within(accountsCard).getByLabelText('„Ausgabenkonto“ in der Datei')).toHaveValue('new')
    expect(within(accountsCard).getByRole('option', { name: '+ Neues Konto anlegen: C24 Ausgabenkonto' })).toBeInTheDocument()
    expect(within(accountsCard).queryByText('Wie beim letzten Import erkannt')).not.toBeInTheDocument()
  })

  it('names an account the source went to last time as recognized', async () => {
    renderPage(() => json({ ...preview, sources: [{ ...preview.sources[0], accountId: 2 }, preview.sources[1]] }))
    await upload({ step: 'account' })

    expect(screen.getByLabelText('„Ausgabenkonto“ in der Datei')).toHaveValue('2')
    expect(screen.getByText('Wie beim letzten Import erkannt')).toBeInTheDocument()
  })

  // Decision 105: the row of a planned item starts with its category; every other suggestion is a button
  it('presets only the rows of a planned item and offers every other suggestion as a button', async () => {
    renderPage()
    await upload()

    const kino = row('Kino Nord')[0]
    expect(within(kino).getByLabelText('Kategorie für Kino Nord')).toHaveValue('8')
    expect(kino).toHaveTextContent('Hakt „Kino-Abo“ ab (Termin 03.11.2026)')
    expect(within(kino).queryByRole('button', { name: /Vorschlag/ })).not.toBeInTheDocument()
    const shop = row('Spiele Shop')[0]
    expect(within(shop).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('')
    expect(shop).toHaveTextContent('Kategorie der Bank: Freizeit & Unterhaltung')
    const pocket = row('Auf Pocket')[0]
    expect(within(pocket).getByLabelText('Kategorie für Auf Pocket')).toHaveValue('')
    expect(pocket).toHaveTextContent('Umbuchung erkannt')
    fireEvent.click(within(pocket).getByRole('button', { name: 'Vorschlag: Umbuchung' }))
    expect(kindOf(pocket, 'Auf Pocket')).toBe('transfer')
    expect(pocket).toHaveTextContent('Gegenbuchung wird ebenfalls zur Umbuchung')
    expect(within(row('Spiele Shop')[0]).queryByRole('option', { name: 'Alt' })).not.toBeInTheDocument()
    // The status line and the bar below count the rows without category
    expect(screen.getByRole('button', { name: '2 ohne Kategorie' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '4 werden übernommen' })).toBeInTheDocument()
    expect(screen.getByText('2 Buchungen ohne Kategorie. Du kannst trotzdem weiter.')).toBeInTheDocument()
  })

  // R30: a possible duplicate asks once and is not imported unless the user says so
  it('asks about a possible duplicate and imports it only on Nein', async () => {
    const fetchMock = renderPage()
    await upload()

    const baker = row('Bäcker')[0]
    expect(within(baker).getByLabelText('Bäcker importieren')).not.toBeChecked()
    const question = within(baker).getByRole('group', { name: 'Doppelt? Bäcker' })
    expect(question).toHaveTextContent('Schon von Hand gebucht? „Brötchen“ vom 03.11.2026')
    fireEvent.click(within(question).getByRole('button', { name: 'Nein, beide behalten' }))

    expect(within(baker).getByLabelText('Bäcker importieren')).toBeChecked()
    expect(within(baker).queryByRole('group', { name: 'Doppelt? Bäcker' })).not.toBeInTheDocument()
    commitAll('5 Buchungen übernehmen')
    await screen.findByRole('status')
    expect(body(fetchMock).rows.map((r: { description: string }) => r.description)).toContain('Bäcker')
  })

  it('takes over every shown suggestion with one button', async () => {
    renderPage()
    await upload()

    fireEvent.click(screen.getByRole('button', { name: 'Alle Vorschläge übernehmen (2)' }))

    for (const shop of row('Spiele Shop')) {
      expect(within(shop).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('8')
    }
    expect(screen.getByRole('button', { name: 'Alle Vorschläge übernehmen (0)' })).toBeDisabled()
    // Code review 08.11.2026: an uncertain transfer is only set by its own button
    expect(within(row('Auf Pocket')[0]).getByLabelText('Kategorie für Auf Pocket')).toHaveValue('')
    expect(screen.getByRole('button', { name: '1 ohne Kategorie' })).toBeInTheDocument()
  })

  it('names the counterpart of an uncertain transfer', async () => {
    renderPage()
    await upload()

    expect(row('Auf Pocket')[0]).toHaveTextContent('Gegenbuchung: „Von Ausgabenkonto“, +100,00 € vom 04.11.2026 (Girokonto)')
    // A stored booking cannot be jumped to
    expect(within(row('Auf Pocket')[0]).queryByRole('button', { name: /Gegenbuchung/ })).not.toBeInTheDocument()
  })

  // A counterpart in the same file is named like a booking and can be jumped to (no line numbers on the page)
  function previewWithPeerInFile(): ImportPreview {
    return {
      ...preview,
      entries: preview.entries.map((e) =>
        e.line === 5
          ? { ...e, transferPeer: { line: 2, date: '2026-11-04', description: 'Kino Nord', amount: -2.99, accountName: 'Ausgabenkonto' } }
          : e,
      ),
    }
  }

  it('names a counterpart in the same file and jumps to it', async () => {
    const scrollIntoView = vi.fn()
    Element.prototype.scrollIntoView = scrollIntoView
    renderPage(() => json(previewWithPeerInFile()))
    await upload()

    const hint = within(row('Auf Pocket')[0]).getByRole('button', {
      // The amount has a non-breaking space before €
      name: /^Gegenbuchung: „Kino Nord“, −2,99\s€ vom 04\.11\.2026 \(Ausgabenkonto, in dieser Datei\)$/,
    })
    fireEvent.click(hint)

    expect(row('Kino Nord')[0]).toHaveClass('highlight')
    expect(scrollIntoView).toHaveBeenCalled()
  })

  it('shows a counterpart that has its category with the filter Ohne Kategorie kept', async () => {
    Element.prototype.scrollIntoView = vi.fn()
    renderPage(() => json(previewWithPeerInFile()))
    await upload()
    chooseFilter('Kategorie', 'Ohne Kategorie')
    expect(screen.queryByRole('listitem', { name: 'Kino Nord' })).not.toBeInTheDocument()

    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: /Gegenbuchung/ }))

    expect(screen.getByRole('button', { name: 'Kategorie filtern: Ohne Kategorie' })).toBeInTheDocument()
    expect(row('Kino Nord')[0]).toHaveClass('highlight')
  })

  // Decision 105: the items of the planning the file fulfils, all ticked at the start
  it('ticks the term of a planned item off unless the user unticks the item', async () => {
    const fetchMock = renderPage()
    await upload({ step: 'recurring' })
    const plan = screen.getByRole('region', { name: 'Schon in deiner Planung' })
    expect(plan).toHaveTextContent('1 Buchung zu 1 Posten · 1 von 1 wird abgehakt')
    expect(within(plan).getByRole('button', { name: 'Alle abhaken' })).toBeDisabled()

    next()
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))
    commitAll('4 Buchungen übernehmen')
    await screen.findByRole('status')
    expect(body(fetchMock).rows[0]).toMatchObject({ categoryId: 8, replaces: { recurringId: 3, date: '2026-11-03' } })

    fetchMock.mockClear()
    await upload({ step: 'recurring' })
    fireEvent.click(screen.getByRole('button', { name: 'Keine' }))
    expect(screen.getByRole('region', { name: 'Schon in deiner Planung' })).toHaveTextContent('0 von 1 werden abgehakt')
    next()
    expect(within(row('Kino Nord')[0]).getByLabelText('Kategorie für Kino Nord')).toHaveValue('')
    expect(row('Kino Nord')[0]).not.toHaveTextContent('Hakt')
    commitAll('4 Buchungen übernehmen')
    await screen.findByRole('status')
    expect(body(fetchMock).rows[0]).not.toHaveProperty('replaces')
  })

  function rent(line: number, date: string, values: Partial<ImportEntry> = {}): ImportEntry {
    return entry({
      line, fingerprint: String(line).repeat(64), date, amount: -500, description: `Miete ${date}`, suggestionKey: 'miete',
      categoryId: 1, certain: true, replaces: { recurringId: 5, date, description: 'Miete', amount: 500, categoryId: 1 },
      ...values,
    })
  }

  const previewWithRent: ImportPreview = {
    ...preview,
    entries: [
      rent(2, '2026-01-01'),
      rent(3, '2026-02-01'),
      rent(4, '2026-03-01'),
      rent(5, '2026-04-01', { status: 'POSSIBLE_DUPLICATE', duplicateOf: { id: 5, date: '2026-04-01', description: 'Miete' } }),
      { ...preview.entries[0], line: 9 },
    ],
  }

  it('lists the planned items folded and gives the rows of a ticked item its category', async () => {
    const fetchMock = renderPage(() => json(previewWithRent))
    await upload({ step: 'recurring' })

    const plan = screen.getByRole('region', { name: 'Schon in deiner Planung' })
    expect(plan).toHaveTextContent('5 Buchungen zu 2 Posten · 2 von 2 werden abgehakt')
    expect(within(plan).queryByRole('checkbox')).not.toBeInTheDocument()
    fireEvent.click(within(plan).getByRole('button', { name: /Schon in deiner Planung/ }))
    const rentItem = within(plan).getByRole('checkbox', { name: '„Miete“ abhaken' })
    expect(rentItem).toBeChecked()
    expect(rentItem.closest('label')).toHaveTextContent('Miete · Fixkosten · Wohnen4 Buchungen: 01.01.2026, 01.02.2026, 01.03.2026, 01.04.2026−500,00 €')

    next()
    for (const name of ['Miete 2026-01-01', 'Miete 2026-02-01', 'Miete 2026-03-01']) {
      expect(within(row(name)[0]).getByRole('combobox', { name: `Kategorie für ${name}` })).toHaveValue('1')
      expect(row(name)[0]).toHaveTextContent('Hakt „Miete“ ab')
    }
    // The possible duplicate stays unticked
    expect(within(row('Miete 2026-04-01')[0]).getByRole('checkbox', { name: 'Miete 2026-04-01 importieren' })).not.toBeChecked()

    commitAll('4 Buchungen übernehmen')
    await screen.findByRole('status')
    expect(body(fetchMock).rows.slice(0, 3)).toEqual([
      expect.objectContaining({ categoryId: 1, replaces: { recurringId: 5, date: '2026-01-01' } }),
      expect.objectContaining({ categoryId: 1, replaces: { recurringId: 5, date: '2026-02-01' } }),
      expect.objectContaining({ categoryId: 1, replaces: { recurringId: 5, date: '2026-03-01' } }),
    ])
  })

  it('takes the category back when an item is unticked and keeps one the user chose', async () => {
    renderPage(() => json(previewWithRent))
    await upload()
    fireEvent.change(within(row('Miete 2026-01-01')[0]).getByLabelText('Kategorie für Miete 2026-01-01'), { target: { value: '8' } })

    fireEvent.click(screen.getByRole('button', { name: '2. Regelmäßige Buchungen' }))
    const plan = screen.getByRole('region', { name: 'Schon in deiner Planung' })
    fireEvent.click(within(plan).getByRole('button', { name: /Schon in deiner Planung/ }))
    fireEvent.click(within(plan).getByRole('checkbox', { name: '„Miete“ abhaken' }))
    expect(plan).toHaveTextContent('1 von 2 wird abgehakt')
    expect(within(plan).getByRole('button', { name: 'Alle abhaken' })).toBeEnabled()

    next()
    expect(within(row('Miete 2026-01-01')[0]).getByLabelText('Kategorie für Miete 2026-01-01')).toHaveValue('8')
    expect(within(row('Miete 2026-02-01')[0]).getByLabelText('Kategorie für Miete 2026-02-01')).toHaveValue('')
    expect(row('Miete 2026-02-01')[0]).not.toHaveTextContent('Hakt')
  })

  it('says when the category of a planned item is archived and leaves the rows open', async () => {
    renderPage(() =>
      json({
        ...previewWithRent,
        entries: previewWithRent.entries.map((e) =>
          e.replaces?.recurringId === 5 ? { ...e, categoryId: 9, replaces: { ...e.replaces, categoryId: 9 } } : e,
        ),
      }),
    )
    await upload({ step: 'recurring' })
    const plan = screen.getByRole('region', { name: 'Schon in deiner Planung' })
    fireEvent.click(within(plan).getByRole('button', { name: /Schon in deiner Planung/ }))

    expect(plan).toHaveTextContent('Die Kategorie des Postens ist archiviert; wähle sie im nächsten Schritt je Buchung.')
    next()
    expect(within(row('Miete 2026-01-01')[0]).getByLabelText('Kategorie für Miete 2026-01-01')).toHaveValue('')
  })

  // Decision 109: the summary, and the rows without category can stay for later
  it('summarizes the import and leaves the rows without category out on request', async () => {
    const fetchMock = renderPage()
    await upload()
    fireEvent.click(screen.getByRole('button', { name: 'Alle Vorschläge übernehmen (2)' }))
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))

    const summary = screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })
    expect(summary).toHaveTextContent('4 Buchungen kommen in die App')
    expect(summary).toHaveTextContent('3 mit Kategorie · 1 ohne Kategorie')
    expect(summary).toHaveTextContent('Termine von 1 Posten deiner Planung werden abgehakt')
    expect(summary).toHaveTextContent('Nicht übernommen1 schon importiert · 1 vorgemerkt · 1 steht nicht auf „Importieren“')
    expect(within(summary).getByRole('radio', { name: /Jetzt ohne Kategorie übernehmen/ })).toBeChecked()
    expect(screen.getByRole('button', { name: '4 Buchungen übernehmen' })).toBeInTheDocument()

    fireEvent.click(within(summary).getByRole('radio', { name: /Jetzt nicht übernehmen/ }))
    fireEvent.click(screen.getByRole('button', { name: '3 Buchungen übernehmen' }))

    expect(await screen.findByRole('status')).toHaveTextContent(
      '1 Buchung ohne Kategorie wurde nicht übernommen; importiere die Datei dafür später noch einmal.',
    )
    expect(body(fetchMock).rows.map((r: { description: string }) => r.description)).toEqual([
      'Kino Nord',
      'Spiele Shop',
      'Spiele Shop',
    ])
  })

  it('closes the preview with Abbrechen at the top', async () => {
    renderPage()
    await upload()

    fireEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))

    expect(screen.queryByRole('region', { name: 'Datei' })).not.toBeInTheDocument()
    expect(screen.getByLabelText('CSV-Datei wählen')).toBeInTheDocument()
  })

  // R31, decision 106: a series is only noted and created with the import
  it('saves a suggested series as Fixkosten and sends it with the import', async () => {
    const fetchMock = renderPage(() => json({ ...preview, series: [spielSeries] }))
    await upload({ step: 'recurring' })

    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
    expect(card).toHaveTextContent('Spiele Shop · monatlich ab 01.08.2026−4,99 € im Monat')
    expect(card).toHaveTextContent('2 Buchungen in der Datei.')
    expect(
      screen.getByText('Noch 1 regelmäßige Buchung ohne Entscheidung. Speichere sie oder wähle „Nein“, dann geht es weiter.'),
    ).toBeInTheDocument()
    expect(within(card).getByRole('button', { name: 'Als Fixkosten speichern' })).toBeDisabled()
    fireEvent.click(within(card).getByRole('button', { name: /Vorschlag: Freizeit/ }))
    fireEvent.click(within(card).getByRole('button', { name: 'Als Fixkosten speichern' }))

    expect(card).toHaveTextContent('Wird als Fixkosten gespeichert · Freizeit')
    expect(within(card).getByRole('button', { name: 'ändern' })).toBeInTheDocument()
    expect(sent(fetchMock, '/api/recurring-transactions')).toBeUndefined()

    next()
    for (const shop of row('Spiele Shop')) {
      expect(within(shop).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('8')
    }
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))
    expect(screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })).toHaveTextContent(
      '1 Posten wird in deiner Planung gespeichertSpiele Shop: 4,99 € im Monat, Freizeit',
    )
    fireEvent.click(screen.getByRole('button', { name: '4 Buchungen übernehmen' }))
    await screen.findByRole('status')

    expect(body(fetchMock).series).toEqual([
      { startDate: '2026-08-01', amount: -4.99, description: 'Spiele Shop', categoryId: 8, source: 'C24:Ausgabenkonto' },
    ])
    expect(body(fetchMock).rows.map((r: { series?: number }) => r.series)).toEqual([undefined, 0, 0, undefined])
    expect(sent(fetchMock, '/api/recurring-transactions')).toBeUndefined()
  })

  it('opens a saved series again with ändern and creates nothing on Abbrechen', async () => {
    const fetchMock = renderPage(() => json({ ...preview, series: [spielSeries] }))
    await upload({ step: 'recurring' })
    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
    fireEvent.click(within(card).getByRole('button', { name: /Vorschlag: Freizeit/ }))
    fireEvent.click(within(card).getByRole('button', { name: 'Als Fixkosten speichern' }))

    fireEvent.click(within(card).getByRole('button', { name: 'ändern' }))
    expect(within(card).getByRole('button', { name: 'Als Fixkosten speichern' })).toBeEnabled()
    fireEvent.click(within(card).getByRole('button', { name: 'Nein' }))
    next()
    // The rows come back without the category of the series
    expect(within(row('Spiele Shop')[0]).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('')

    fireEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))
    expect(sent(fetchMock, '/api/imports')).toBeUndefined()
    expect(screen.getByLabelText('CSV-Datei wählen')).toBeInTheDocument()
  })

  // Decision 111: every new series is decided before going on
  it('goes on from the recurring rows only once every series is decided', async () => {
    renderPage(() => json({ ...preview, series: [spielSeries] }))
    await upload({ step: 'recurring' })
    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
    expect(card).not.toHaveTextContent('Bitte entscheiden')

    next()

    expect(screen.getByRole('region', { name: 'Neue regelmäßige Buchungen' })).toBeInTheDocument()
    expect(card).toHaveTextContent('Bitte entscheiden: speichern oder „Nein“')
    expect(card).toHaveClass('needs')
    fireEvent.click(within(card).getByRole('button', { name: 'Nein' }))
    expect(card).not.toHaveTextContent('Bitte entscheiden')
    expect(screen.getByText('Schritt 2 von 4')).toBeInTheDocument()
    next()
    expect(screen.getByRole('region', { name: 'Buchungen prüfen' })).toBeInTheDocument()
  })

  it('declines a series with Nein', async () => {
    const fetchMock = renderPage(() => json({ ...preview, series: [spielSeries] }))
    await upload({ step: 'recurring' })
    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })

    fireEvent.click(within(card).getByRole('button', { name: 'Nein' }))

    expect(card).toHaveTextContent('Wird nicht gespeichert. Die Buchungen bleiben variabel.')
    expect(screen.getByText('Schritt 2 von 4')).toBeInTheDocument()
    next()
    commitAll('4 Buchungen übernehmen')
    await screen.findByRole('status')
    expect(body(fetchMock)).not.toHaveProperty('series')
  })

  describe('saving (decision 67)', () => {
    it('saves an expense series as a saving rate and sends its rows as the kind Sparen', async () => {
      const fetchMock = renderPage(() => json({ ...preview, series: [{ ...spielSeries, targetAccountId: 2 }] }))
      await upload({ step: 'recurring' })

      const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
      fireEvent.click(within(card).getByRole('button', { name: 'Als Sparrate speichern' }))

      expect(card).toHaveTextContent('Wird als Sparrate gespeichert')
      next()
      expect(kindOf(row('Spiele Shop')[0], 'Spiele Shop')).toBe('saving')
      commitAll('4 Buchungen übernehmen')

      await waitFor(() => expect(sent(fetchMock, '/api/imports')).toBeDefined())
      expect(body(fetchMock).series).toEqual([
        { startDate: '2026-08-01', amount: -4.99, description: 'Spiele Shop', saving: true, targetAccountId: 2, source: 'C24:Ausgabenkonto' },
      ])
      expect(body(fetchMock).rows.filter((r: { series?: number }) => r.series === 0)).toEqual([
        expect.objectContaining({ categoryId: null, transfer: false, saving: true, series: 0 }),
        expect.objectContaining({ categoryId: null, transfer: false, saving: true, series: 0 }),
      ])
    })

    it('names a series of saving transfers Sparen and offers only to save it as a saving rate', async () => {
      renderPage(() =>
        json({
          ...preview,
          entries: preview.entries.map((e) => (e.line === 5 ? { ...e, saving: true } : e)),
          series: [{ ...spielSeries, lines: [5], description: 'Auf Pocket', amount: -100, lowest: -100, highest: -100, categoryId: null, saving: true }],
        }),
      )
      await upload({ step: 'recurring' })

      const card = screen.getByRole('group', { name: 'Sparen „Auf Pocket“' })
      expect(within(card).queryByRole('combobox')).not.toBeInTheDocument()
      expect(within(card).queryByRole('button', { name: 'Als Fixkosten speichern' })).not.toBeInTheDocument()
      expect(within(card).getByRole('button', { name: 'Als Sparrate speichern' })).toBeInTheDocument()
      // The row suggests Sparen instead of Umbuchung, and its counterpart becomes a transfer as well
      fireEvent.click(within(card).getByRole('button', { name: 'Nein' }))
      next()
      fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Sparen' }))
      expect(kindOf(row('Auf Pocket')[0], 'Auf Pocket')).toBe('saving')
      expect(within(row('Auf Pocket')[0]).getByText('Gegenbuchung wird ebenfalls zur Umbuchung')).toBeInTheDocument()
    })

    it('offers Sparen in every row and sends a saving row with its counterpart', async () => {
      const fetchMock = renderPage()
      await upload()

      setKind(row('Auf Pocket')[0], 'Auf Pocket', 'saving')
      commitAll('4 Buchungen übernehmen')

      await waitFor(() => expect(sent(fetchMock, '/api/imports')).toBeDefined())
      expect(body(fetchMock).rows).toContainEqual(
        expect.objectContaining({ description: 'Auf Pocket', categoryId: null, transfer: false, saving: true, transferPeerId: 77 }),
      )
    })

    // E40: the direction below the tick, preselected by the preview and sent with the row
    it('sends the direction of a saving row', async () => {
      const fetchMock = renderPage()
      await upload()

      const pocket = row('Auf Pocket')[0]
      setKind(pocket, 'Auf Pocket', 'saving')
      const direction = within(pocket).getByLabelText('Richtung: Auf Pocket')
      expect(direction).toHaveValue('in')
      fireEvent.change(direction, { target: { value: 'out' } })
      commitAll('4 Buchungen übernehmen')

      await waitFor(() => expect(sent(fetchMock, '/api/imports')).toBeDefined())
      expect(body(fetchMock).rows).toContainEqual(
        expect.objectContaining({ description: 'Auf Pocket', saving: true, withdrawal: true }),
      )
    })

    it('takes over the rows that fulfil a saving item as Sparen', async () => {
      const saving = (line: number, date: string) =>
        rent(line, date, { description: `Notgroschen ${date}`, saving: true, categoryId: null, replaces: { recurringId: 6, date, description: 'Notgroschen', amount: 200, categoryId: null } })
      const fetchMock = renderPage(() => json({ ...preview, entries: [saving(2, '2026-01-03'), saving(3, '2026-02-03')] }))
      await upload({ step: 'recurring' })

      const plan = screen.getByRole('region', { name: 'Schon in deiner Planung' })
      expect(plan).toHaveTextContent('2 Buchungen zu 1 Posten · 1 von 1 wird abgehakt')
      fireEvent.click(within(plan).getByRole('button', { name: /Schon in deiner Planung/ }))
      expect(plan).toHaveTextContent('Notgroschen · Sparen')
      next()
      expect(kindOf(row('Notgroschen 2026-01-03')[0], 'Notgroschen 2026-01-03')).toBe('saving')
      commitAll('2 Buchungen übernehmen')

      await screen.findByRole('status')
      expect(body(fetchMock).rows).toEqual([
        expect.objectContaining({ categoryId: null, saving: true, replaces: { recurringId: 6, date: '2026-01-03' } }),
        expect.objectContaining({ categoryId: null, saving: true, replaces: { recurringId: 6, date: '2026-02-03' } }),
      ])
    })
  })

  // Review 27.12.2026: with the choices the page makes itself, a transfer into the depot takes the place of its entry
  describe('a transfer that fulfils a saving item', () => {
    const transfer = entry({
      line: 2, fingerprint: 'a'.repeat(64), description: 'Broker', amount: -250, transfer: true, transferCertain: true,
      saving: true, replaces: { recurringId: 6, date: '2026-12-20', description: 'Sparplan Welt', amount: 250, categoryId: null, autoEntryId: 90 },
    })

    it('replaces the automatic entry without any choice of the user', async () => {
      const fetchMock = renderPage(() => json({ ...preview, entries: [transfer] }))
      await upload({ step: 'recurring' })
      expect(screen.getByRole('region', { name: 'Schon in deiner Planung' })).toHaveTextContent('1 von 1 wird abgehakt')
      next()
      expect(row('Broker')[0]).toHaveTextContent('Ersetzt den automatischen Eintrag „Sparplan Welt“ vom 20.12.2026')
      commitAll('1 Buchung übernehmen')

      await screen.findByRole('status')
      expect(body(fetchMock).rows).toEqual([
        expect.objectContaining({ saving: true, transfer: false, replaces: { recurringId: 6, date: '2026-12-20' } }),
      ])
    })

    it('says that the money counts twice when the user unticks it', async () => {
      const fetchMock = renderPage(() => json({ ...preview, entries: [transfer] }))
      await upload({ step: 'recurring' })
      const plan = screen.getByRole('region', { name: 'Schon in deiner Planung' })
      fireEvent.click(within(plan).getByRole('button', { name: /Schon in deiner Planung/ }))
      expect(plan).not.toHaveTextContent('Zählt doppelt')
      fireEvent.click(within(plan).getByRole('checkbox', { name: '„Sparplan Welt“ abhaken' }))
      expect(plan).toHaveTextContent('Zählt doppelt: Der automatische Eintrag bleibt.')
      next()
      expect(row('Broker')[0]).toHaveTextContent('Zählt doppelt: Der automatische Eintrag „Sparplan Welt“ vom 20.12.2026 bleibt.')
      fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))
      expect(screen.getByText('1 Buchung zählt doppelt')).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: /Buchung übernehmen$/ }))

      await screen.findByRole('status')
      expect(body(fetchMock).rows[0].replaces).toBeUndefined()
    })
  })

  // Review 27.12.2026: transfers, duplicates and terms depend on the accounts, so the preview follows the choice
  it('calculates the preview again for the accounts chosen by hand', async () => {
    const rows = [
      entry({ line: 2, fingerprint: 'a'.repeat(64), description: 'Broker', amount: -250 }),
      entry({ line: 3, fingerprint: 'b'.repeat(64), description: 'Bäcker' }),
    ]
    let calls = 0
    const fetchMock = renderPage(() => {
      calls++
      return json(
        calls === 1
          ? { ...preview, entries: rows }
          : {
              ...preview,
              sources: preview.sources.map((s, i) => ({ ...s, accountId: i === 0 ? 1 : null })),
              entries: [{ ...rows[0], status: 'POSSIBLE_DUPLICATE', duplicateOf: { id: 5, date: '2026-11-04', description: 'Sparplan Welt' } }, rows[1]],
            },
      )
    })
    await upload({ step: 'account' })
    fireEvent.change(screen.getByLabelText('„Ausgabenkonto“ in der Datei'), { target: { value: '1' } })
    next()
    await screen.findByText(/keine regelmäßigen Buchungen/)
    const form = fetchMock.mock.calls.filter(([url]) => url === '/api/imports/preview')[1][1]?.body as FormData
    expect(JSON.parse(await (form.get('accounts') as Blob).text())).toEqual({ 'C24:Ausgabenkonto': 1, 'C24:Pocket Urlaub': null })
    next()
    expect(within(row('Broker')[0]).getByRole('checkbox', { name: 'Broker importieren' })).not.toBeChecked()

    // Back and on again without another account: not calculated again, and the choices stay
    fireEvent.click(within(row('Bäcker')[0]).getByRole('checkbox', { name: 'Bäcker importieren' }))
    fireEvent.click(screen.getByRole('button', { name: '1. Konto' }))
    expect(screen.queryByText('Wie beim letzten Import erkannt')).not.toBeInTheDocument()
    next()
    await screen.findByText(/keine regelmäßigen Buchungen/)
    next()
    expect(calls).toBe(2)
    expect(within(row('Bäcker')[0]).getByRole('checkbox', { name: 'Bäcker importieren' })).not.toBeChecked()
  })

  // Issue #119: an income series is named like its group of the planning page and shows how much the rows vary
  it('names an income series Einkommen and shows the range of its amounts', async () => {
    renderPage(() =>
      json({
        ...preview,
        series: [{ lines: [3, 4], startDate: '2026-08-01', amount: 2465, lowest: 2410, highest: 2530, description: 'Firma Beispiel', source: 'C24:Ausgabenkonto', categoryId: null }],
      }),
    )
    await upload({ step: 'recurring' })

    const card = screen.getByRole('group', { name: 'Einkommen „Firma Beispiel“' })
    expect(card).toHaveTextContent('+2.465,00 € im Monat')
    expect(card).toHaveTextContent('2 Buchungen in der Datei, schwankt zwischen +2.410,00 € und +2.530,00 €.')
    expect(within(card).getByRole('button', { name: 'Als Einkommen speichern' })).toBeDisabled()
    expect(within(card).queryByRole('button', { name: 'Als Sparrate speichern' })).not.toBeInTheDocument()
  })

  it('says so when the file has no recurring rows', async () => {
    renderPage(() => json({ ...preview, entries: preview.entries.filter((e) => e.replaces === null) }))
    await upload({ step: 'recurring' })

    expect(screen.getByText('In dieser Datei gibt es keine regelmäßigen Buchungen. Weiter zum nächsten Schritt.')).toBeInTheDocument()
  })

  // Issue #119: the details of a row are folded away; a field the bank does not deliver is left out
  it('shows the details of a row on request', async () => {
    renderPage(() =>
      json({
        ...preview,
        entries: [
          entry({
            line: 2, fingerprint: 'a'.repeat(64), description: 'Beispiel Verein', counterparty: 'Beispiel Verein e.V.',
            details: { counterpartyIban: 'GB82WEST12345698765432', purpose: 'Beitrag 11/2026 Mitglied 4711', kind: 'FOLGELASTSCHRIFT', valueDate: '2026-11-05', mandateId: 'M-0001', creditorId: null },
          }),
          entry({ line: 3, fingerprint: 'b'.repeat(64), description: 'Ohne Details', counterparty: null, details: null }),
        ],
      }),
    )
    await upload()

    const club = row('Beispiel Verein')[0]
    const toggle = within(club).getByRole('button', { name: 'Details zu Beispiel Verein' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(within(club).queryByText('Mandatsreferenz')).not.toBeInTheDocument()

    fireEvent.click(toggle)

    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    const terms = within(club).getAllByRole('term').map((term) => term.textContent)
    expect(terms).toEqual(['Gegenseite', 'IBAN', 'Verwendungszweck', 'Art', 'Wertstellung', 'Mandatsreferenz'])
    expect(within(club).getByText('GB82 WEST 1234 5698 7654 32')).toBeInTheDocument()
    expect(within(club).getByText('05.11.2026')).toBeInTheDocument()
    expect(within(row('Ohne Details')[0]).queryByRole('button', { name: /Details/ })).not.toBeInTheDocument()
  })

  // Decision 95: PayPal books Netto and names the fee in the details
  it('shows the fee of a PayPal row in the details', async () => {
    renderPage(() =>
      json({
        ...preview,
        entries: [
          entry({
            line: 2, fingerprint: 'a'.repeat(64), description: 'Person A', counterparty: 'Person A', amount: 96.75,
            details: { counterpartyIban: null, purpose: null, kind: 'Allgemeine Zahlung', valueDate: null, mandateId: null, creditorId: null, charges: -3.25 },
          }),
        ],
      }),
    )
    await upload()

    const income = row('Person A')[0]
    fireEvent.click(within(income).getByRole('button', { name: 'Details zu Person A' }))

    const terms = within(income).getAllByRole('term').map((term) => term.textContent)
    expect(terms).toEqual(['Gegenseite', 'Art', 'Entgelt'])
    expect(within(income).getAllByRole('definition').at(-1)).toHaveTextContent(/^−3,25\s€$/u)
  })

  it('offers a new category at the end of the selection', async () => {
    renderPage()
    await upload()

    const select = within(row('Spiele Shop')[0]).getByLabelText('Kategorie für Spiele Shop')
    expect(within(select).getAllByRole('option').map((o) => o.textContent)).toEqual([
      'Kategorie wählen …',
      'Freizeit',
      'Wohnen',
      '+ Neue Kategorie …',
    ])
  })

  it('creates a new category from a row and offers it to the rows with the same key', async () => {
    const fetchMock = renderPage()
    await upload()
    const [first, second] = row('Spiele Shop')

    fireEvent.change(within(first).getByLabelText('Kategorie für Spiele Shop'), { target: { value: 'new' } })
    // Decision 66: the window "Neue Kategorie" names the row
    const created = screen.getByRole('dialog', { name: 'Neue Kategorie für Spiele Shop' })
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Spiele' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

    await waitFor(() => expect(within(first).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('50'))
    expect(within(second).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('')
    expect(within(second).getByRole('button', { name: 'Vorschlag: Spiele' })).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/categories' && init?.method === 'POST')
    expect(JSON.parse(String(call?.[1]?.body))).toEqual({ name: 'Spiele', icon: 'tag', parentId: null })
  })

  // Decision 142: a name that exists chooses the existing category
  it('asks for a name and chooses the existing category of that name', async () => {
    renderPage()
    await upload()
    const [first] = row('Spiele Shop')

    fireEvent.change(within(first).getByLabelText('Kategorie für Spiele Shop'), { target: { value: 'new' } })
    const created = screen.getByRole('dialog', { name: 'Neue Kategorie für Spiele Shop' })
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))
    expect(within(created).getByRole('alert')).toHaveTextContent('Der Name ist Pflicht.')

    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Wohnen' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))
    await waitFor(() => expect(within(first).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('1'))
    expect(within(first).getByText('„Wohnen“ gibt es schon.')).toBeInTheDocument()
  })

  // After the test (07.11.2026): a chosen category only suggests itself to the rows with the same key
  it('offers a chosen category to the open rows with the same key without setting it', async () => {
    renderPage()
    await upload()

    const [first, second] = row('Spiele Shop')
    fireEvent.change(within(first).getByLabelText('Kategorie für Spiele Shop'), { target: { value: '1' } })

    expect(within(second).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('')
    fireEvent.click(within(second).getByRole('button', { name: 'Vorschlag: Wohnen' }))
    expect(within(second).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('1')
  })

  // The bug from the test: a transfer chosen for one row also set the next row with the same counterparty
  it('never passes a chosen transfer on to other rows', async () => {
    renderPage()
    await upload()

    const [first, second] = row('Spiele Shop')
    setKind(first, 'Spiele Shop', 'transfer')

    expect(within(second).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('')
    expect(within(second).queryByRole('button', { name: 'Vorschlag: Umbuchung' })).not.toBeInTheDocument()
    expect(within(second).getByRole('button', { name: /Vorschlag: Freizeit/ })).toBeInTheDocument()
  })

  // Decision 107: Einnahmen / Ausgaben and Übernehmen with several values, and "Filter aktualisieren"
  it('filters by income or expense and by importing, and applies the filters again', async () => {
    renderPage(() =>
      json({
        ...preview,
        entries: [
          ...preview.entries,
          entry({ line: 9, fingerprint: '9'.repeat(64), description: 'Erstattung', suggestionKey: 'erstattung', amount: 12 }),
        ],
      }),
    )
    await upload()

    expect(filterOptions('Einnahmen oder Ausgaben')).toEqual(['Einnahmen (1)', 'Ausgaben (5)'])
    chooseFilter('Einnahmen oder Ausgaben', 'Einnahmen')
    expect(listed()).toEqual(['Erstattung'])
    // The kinds of the import apply to income too
    expect(screen.getByRole('button', { name: 'Fix oder variabel filtern: Fix und variabel' })).toBeInTheDocument()
    chooseFilter('Einnahmen oder Ausgaben', 'Einnahmen')

    // The possible duplicate is not ticked at the start
    expect(filterOptions('Übernehmen')).toEqual(['Wird übernommen (5)', 'Wird nicht übernommen (1)'])
    chooseFilter('Übernehmen', 'Wird nicht übernommen')
    expect(listed()).toEqual(['Bäcker'])

    chooseFilter('Übernehmen', 'Wird nicht übernommen')
    chooseFilter('Übernehmen', 'Wird übernommen')
    fireEvent.click(within(row('Spiele Shop')[0]).getByRole('checkbox', { name: 'Spiele Shop importieren' }))
    // The edited row stays in sight until the filters are applied again
    expect(listed()).toEqual(['Kino Nord', 'Spiele Shop', 'Spiele Shop', 'Auf Pocket', 'Erstattung'])
    expect(screen.getByText(/1 passt nicht mehr zum Filter/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Filter aktualisieren' }))
    expect(listed()).toEqual(['Kino Nord', 'Spiele Shop', 'Auf Pocket', 'Erstattung'])
    expect(screen.queryByRole('button', { name: 'Filter aktualisieren' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Filter zurücksetzen' }))
    expect(screen.getByRole('button', { name: 'Übernehmen filtern: Übernehmen: alle' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Einnahmen oder Ausgaben filtern: Einnahmen und Ausgaben' })).toBeInTheDocument()
  })

  it('filters the rows by description and resets the filter', async () => {
    renderPage()
    await upload()
    expect(screen.queryByRole('region', { name: 'Auswahl' })).not.toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Beschreibung suchen'), { target: { value: 'spiele' } })

    expect(listed()).toEqual(['Spiele Shop', 'Spiele Shop'])
    expect(screen.getByText(/^2 von 5 Buchungen/)).toBeInTheDocument()
    // The options show their hits with the other filters; options without a hit are hidden
    expect(filterOptions('Kategorie')).toEqual(['Ohne Kategorie (2)'])
    expect(filterOptions('Fix oder variabel')).toEqual(['Variabel (2)'])
    expect(filterOptions('Konto')).toEqual(['Ausgabenkonto (2)'])
    fireEvent.change(within(row('Spiele Shop')[0]).getByLabelText('Kategorie für Spiele Shop'), { target: { value: '8' } })
    expect(filterOptions('Kategorie')).toEqual(['Ohne Kategorie (1)', 'Freizeit (1)'])

    fireEvent.change(screen.getByLabelText('Beschreibung suchen'), { target: { value: 'nichts' } })
    expect(screen.getByText('Keine Buchungen für diesen Filter.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Filter zurücksetzen' }))
    expect(screen.getByLabelText('Beschreibung suchen')).toHaveValue('')
    expect(listed()).toEqual(['Kino Nord', 'Spiele Shop', 'Spiele Shop', 'Auf Pocket', 'Bäcker'])
  })

  // Decision 107: the series cards stand in the step before, so the list starts without a filter
  it('starts without a filter', async () => {
    renderPage()
    await upload()

    expect(listed()).toHaveLength(5)
    expect(screen.queryByText(/von 5 Buchungen/)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Filter zurücksetzen' })).not.toBeInTheDocument()
    expect(screen.queryByText(/vom Filter ausgeblendet/)).not.toBeInTheDocument()
  })

  it('says when chosen rows are hidden by the filter', async () => {
    renderPage()
    await upload()

    chooseFilter('Fix oder variabel', 'Variabel')

    expect(listed()).toEqual(['Spiele Shop', 'Spiele Shop', 'Auf Pocket', 'Bäcker'])
    expect(screen.getByText('Davon ist 1 gewählte Buchung vom Filter ausgeblendet; sie wird trotzdem übernommen.')).toBeInTheDocument()
  })

  it('keeps an edited row in sight until the filters change', async () => {
    renderPage()
    await upload()
    chooseFilter('Kategorie', 'Ohne Kategorie')

    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))

    // The row has a category now, but it stays while it is edited
    expect(row('Auf Pocket')[0]).toHaveTextContent('passt nicht mehr zum Filter')
    fireEvent.change(screen.getByLabelText('Beschreibung suchen'), { target: { value: 'a' } })
    expect(screen.queryByRole('listitem', { name: 'Auf Pocket' })).not.toBeInTheDocument()
  })

  it('keeps the filters when jumping to a counterpart and shows a hidden one', async () => {
    Element.prototype.scrollIntoView = vi.fn()
    renderPage(() => json(previewWithPeerInFile()))
    await upload()
    fireEvent.change(screen.getByLabelText('Beschreibung suchen'), { target: { value: 'pocket' } })
    expect(listed()).toEqual(['Auf Pocket'])

    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: /Gegenbuchung/ }))

    expect(screen.getByLabelText('Beschreibung suchen')).toHaveValue('pocket')
    expect(listed()).toEqual(['Kino Nord', 'Auf Pocket'])
    expect(row('Kino Nord')[0]).toHaveClass('highlight')
    expect(row('Kino Nord')[0]).toHaveTextContent('passt nicht mehr zum Filter')
  })

  it('filters the rows by several kinds, categories and sources', async () => {
    renderPage()
    await upload()
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))

    // Umbuchung is no kind but a category option (ticket #84); Kino Nord ticks a term off (P5)
    expect(filterOptions('Fix oder variabel')).toEqual(['Fix (1)', 'Variabel (4)'])
    chooseFilter('Fix oder variabel', 'Fix')
    expect(listed()).toEqual(['Kino Nord'])
    chooseFilter('Fix oder variabel', 'Variabel')
    expect(screen.getByRole('button', { name: 'Fix oder variabel filtern: Fix oder variabel: 2' })).toBeInTheDocument()
    expect(listed()).toHaveLength(5)
    fireEvent.click(screen.getByRole('button', { name: 'Filter zurücksetzen' }))

    chooseFilter('Kategorie', 'Umbuchung')
    expect(listed()).toEqual(['Auf Pocket'])
    chooseFilter('Kategorie', 'Ohne Kategorie')
    expect(listed()).toEqual(['Spiele Shop', 'Spiele Shop', 'Auf Pocket'])
    fireEvent.click(screen.getByRole('button', { name: 'Filter zurücksetzen' }))

    chooseFilter('Konto', 'Pocket Urlaub')
    expect(listed()).toEqual(['Auf Pocket'])
  })

  it('offers the subcategories below their category in the category filter', async () => {
    renderPage()
    await upload()
    fireEvent.change(within(row('Spiele Shop')[0]).getByLabelText('Kategorie für Spiele Shop'), { target: { value: '8' } })
    fireEvent.change(within(row('Spiele Shop')[0]).getByLabelText('Unterkategorie für Spiele Shop'), { target: { value: '81' } })

    expect(filterOptions('Kategorie')).toEqual(['Ohne Kategorie (2)', 'Freizeit (2)', 'Kino (1)'])
    chooseFilter('Kategorie', 'Freizeit')
    expect(listed()).toEqual(['Kino Nord', 'Spiele Shop'])
  })

  // Ticket #136: the selection mode gives the chosen rows one category
  it('gives the chosen rows one category in the selection mode', async () => {
    const fetchMock = renderPage()
    await upload()
    const [first, second] = row('Spiele Shop')
    fireEvent.change(within(second).getByLabelText('Kategorie für Spiele Shop'), { target: { value: '1' } })
    fireEvent.click(within(row('Kino Nord')[0]).getByRole('checkbox', { name: 'Kino Nord importieren' }))
    fireEvent.change(screen.getByLabelText('Beschreibung suchen'), { target: { value: 'o' } })

    fireEvent.click(screen.getByRole('button', { name: 'Auswählen' }))
    const bar = screen.getByRole('region', { name: 'Auswahl' })
    // A row that is not imported cannot be chosen
    expect(within(row('Kino Nord')[0]).getByRole('checkbox', { name: 'Kino Nord auswählen' })).toBeDisabled()
    fireEvent.click(within(bar).getByRole('button', { name: 'Alle 3 angezeigten auswählen' }))
    fireEvent.click(within(second).getByRole('checkbox', { name: 'Spiele Shop auswählen' }))
    expect(bar).toHaveTextContent('2 ausgewählt')
    fireEvent.change(within(bar).getByLabelText('Kategorie für die Auswahl'), { target: { value: '8' } })
    fireEvent.click(within(bar).getByRole('button', { name: 'Zuordnen' }))

    expect(screen.getByText('2 Buchungen „Freizeit“ zugeordnet.')).toBeInTheDocument()
    expect(within(first).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('8')
    expect(within(second).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('1')
    expect(within(row('Auf Pocket')[0]).getByLabelText('Kategorie für Auf Pocket')).toHaveValue('8')
    expect(bar).toHaveTextContent('0 ausgewählt')
    fireEvent.click(within(bar).getByRole('button', { name: 'Fertig' }))
    expect(screen.queryByRole('region', { name: 'Auswahl' })).not.toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Beschreibung suchen'), { target: { value: '' } })
    commitAll('3 Buchungen übernehmen')
    await waitFor(() => expect(sent(fetchMock, '/api/imports')).toBeDefined())
    expect(body(fetchMock).rows.map((r: { categoryId: number | null }) => r.categoryId)).toEqual([8, 1, 8])
  })

  // Ticket #160: the whole row is the hit area, the bar stands above the list
  it('chooses a row with a click anywhere in it while selecting', async () => {
    renderPage()
    await upload()
    const [first] = row('Spiele Shop')

    // Outside the selection mode a click in the row chooses nothing
    fireEvent.click(within(first).getByText('Spiele Shop'))
    expect(within(first).queryByRole('checkbox', { name: 'Spiele Shop auswählen' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Auswählen' }))
    const bar = screen.getByRole('region', { name: 'Auswahl' })
    expect(bar.compareDocumentPosition(screen.getByRole('list', { name: 'Neue Buchungen' }))).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    )
    fireEvent.click(within(first).getByText('Spiele Shop'))
    expect(within(first).getByRole('checkbox', { name: 'Spiele Shop auswählen' })).toBeChecked()
    expect(bar).toHaveTextContent('1 ausgewählt')

    // The own fields of the row keep their meaning
    fireEvent.click(within(first).getByLabelText('Kategorie für Spiele Shop'))
    fireEvent.click(within(first).getByRole('checkbox', { name: 'Spiele Shop importieren' }))
    expect(within(first).getByRole('checkbox', { name: 'Spiele Shop importieren' })).not.toBeChecked()
    expect(within(first).getByRole('checkbox', { name: 'Spiele Shop auswählen' })).toBeDisabled()

    // A row that is not imported cannot be chosen by a click either
    fireEvent.click(within(row('Kino Nord')[0]).getByRole('checkbox', { name: 'Kino Nord importieren' }))
    fireEvent.click(within(row('Kino Nord')[0]).getByText('Kino Nord'))
    expect(within(row('Kino Nord')[0]).getByRole('checkbox', { name: 'Kino Nord auswählen' })).not.toBeChecked()
  })

  it('can give a chosen row a transfer, also without a filter', async () => {
    renderPage()
    await upload()

    fireEvent.click(screen.getByRole('button', { name: 'Auswählen' }))
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('checkbox', { name: 'Auf Pocket auswählen' }))
    const bar = screen.getByRole('region', { name: 'Auswahl' })
    // Decision 67: Sparen is offered like Umbuchung
    expect(within(bar).getByRole('option', { name: 'Sparen (zählt als Sparen)' })).toBeInTheDocument()
    fireEvent.change(within(bar).getByLabelText('Kategorie für die Auswahl'), { target: { value: 'transfer' } })
    fireEvent.click(within(bar).getByRole('button', { name: 'Zuordnen' }))

    expect(screen.getByText('1 Buchung „Umbuchung“ zugeordnet.')).toBeInTheDocument()
    expect(kindOf(row('Auf Pocket')[0], 'Auf Pocket')).toBe('transfer')
  })

  // Ticket #84 and decision 108: the open rows as a quick filter, the rows not imported per reason
  it('shows the rows without category with the quick filter and the rows not imported per reason', async () => {
    renderPage()
    await upload()

    fireEvent.click(screen.getByRole('button', { name: '3 ohne Kategorie' }))
    expect(listed()).toEqual(['Spiele Shop', 'Spiele Shop', 'Auf Pocket'])
    expect(screen.getByRole('button', { name: 'Kategorie filtern: Ohne Kategorie' })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Nicht importiert (2)' }))
    const pending = screen.getByText('1 Buchung ist vorgemerkt').closest('details') as HTMLElement
    expect(pending).toHaveTextContent('Bei der Bank noch nicht gebucht. Sie kommen mit dem nächsten Export.')
    const imported = screen.getByText('1 Buchung ist schon importiert').closest('details') as HTMLElement
    expect(within(imported).getByRole('list', { name: 'schon importiert' })).toHaveTextContent('Alt')
  })

  // 08.11.2026: a category for a series can be created in its card
  it('creates a new category in the card of a series', async () => {
    renderPage(() => json({ ...preview, series: [{ ...spielSeries, categoryId: null }] }))
    await upload({ step: 'recurring' })
    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
    const select = within(card).getByLabelText('Kategorie für Fixkosten „Spiele Shop“')
    expect(within(select).getAllByRole('option').at(-1)).toHaveTextContent('+ Neue Kategorie …')

    fireEvent.change(select, { target: { value: 'new' } })
    const created = screen.getByRole('dialog', { name: 'Neue Kategorie für Fixkosten „Spiele Shop“' })
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Spiele' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

    await waitFor(() => expect(within(card).getByLabelText('Kategorie für Fixkosten „Spiele Shop“')).toHaveValue('50'))
    expect(within(card).getByRole('button', { name: 'Als Fixkosten speichern' })).toBeEnabled()
  })

  // 08.11.2026: a new account for a source can get an own name; decision 66: in the window "Neues Konto"
  it('creates an account with an own name for a source and sends it with the import', async () => {
    const fetchMock = renderPage()
    await upload({ step: 'account' })
    const source = screen.getByLabelText('„Pocket Urlaub“ in der Datei')

    fireEvent.change(source, { target: { value: 'new-named' } })
    const created = screen.getByRole('dialog', { name: 'Neues Konto' })
    const name = within(created).getByRole('textbox', { name: 'Name' })
    expect(name).toHaveValue('C24 Pocket Urlaub')
    fireEvent.change(name, { target: { value: 'Urlaubskasse' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(screen.getByLabelText('„Pocket Urlaub“ in der Datei')).toHaveValue('7'))
    expect(JSON.parse(String(sent(fetchMock, '/api/bank-accounts')?.body))).toEqual({
      name: 'Urlaubskasse',
      iban: null,
      role: 'EVERYDAY',
    })

    next()
    // The accounts changed, so the preview is calculated again first
    await screen.findByRole('region', { name: 'Schon in deiner Planung' })
    next()
    fireEvent.click(screen.getByRole('button', { name: /Alle Vorschläge übernehmen/ }))
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))
    commitAll('4 Buchungen übernehmen')

    await screen.findByRole('status')
    expect(body(fetchMock).sources).toEqual([
      { key: 'C24:Ausgabenkonto', newAccountName: 'C24 Ausgabenkonto' },
      { key: 'C24:Pocket Urlaub', accountId: 7 },
    ])
  })

  it('shows why an account with an own name cannot be created', async () => {
    renderPage()
    await upload({ step: 'account' })

    fireEvent.change(screen.getByLabelText('„Pocket Urlaub“ in der Datei'), { target: { value: 'new-named' } })
    const created = screen.getByRole('dialog', { name: 'Neues Konto' })
    fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Girokonto' } })
    fireEvent.click(within(created).getByRole('button', { name: 'Speichern' }))

    expect(await screen.findByText(/Ein Konto mit dem Namen "Girokonto" gibt es schon./)).toBeInTheDocument()
    expect(screen.getByLabelText('„Pocket Urlaub“ in der Datei')).toHaveValue('new')
  })

  it('sends the chosen rows with their accounts and shows the result', async () => {
    const fetchMock = renderPage()
    await upload({ step: 'account' })
    fireEvent.change(screen.getByLabelText('„Ausgabenkonto“ in der Datei'), { target: { value: '2' } })
    next()
    // The accounts changed, so the preview is calculated again first
    await screen.findByRole('region', { name: 'Schon in deiner Planung' })
    next()
    fireEvent.click(screen.getByRole('button', { name: /Alle Vorschläge übernehmen/ }))
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))
    commitAll('4 Buchungen übernehmen')

    expect(await screen.findByRole('status')).toHaveTextContent('4 Buchungen übernommen.')
    expect(screen.getByRole('link', { name: 'In den Transaktionen ansehen' })).toHaveAttribute(
      'href',
      '#/transaktionen?von=2026-11-04&bis=2026-11-04',
    )
    const sentBody = body(fetchMock)
    expect(sentBody.profile).toBe('C24')
    expect(sentBody.sources).toEqual([
      { key: 'C24:Ausgabenkonto', accountId: 2 },
      { key: 'C24:Pocket Urlaub', newAccountName: 'C24 Pocket Urlaub' },
    ])
    expect(sentBody.rows).toHaveLength(4)
    expect(sentBody.rows[0]).toEqual({
      fingerprint: 'a'.repeat(64), source: 'C24:Ausgabenkonto', date: '2026-11-04', amount: -2.99,
      description: 'Kino Nord', counterparty: 'Spiele Shop', bankCategory: null, categoryId: 8, transfer: false,
      replaces: { recurringId: 3, date: '2026-11-03' },
    })
    expect(sentBody.rows[3]).toMatchObject({ description: 'Auf Pocket', categoryId: null, transfer: true, transferPeerId: 77 })
    expect(sentBody.rows.map((r: { description: string }) => r.description)).not.toContain('Bäcker')
  })

  // Ticket #238: the IBAN of the other side and the counterpart in the same file go with the row
  it('sends the IBAN and the fingerprint of a counterpart in the same file', async () => {
    const withPeer: ImportPreview = {
      ...preview,
      entries: preview.entries.map((e) =>
        e.line === 5
          ? {
              ...e,
              transferPeerId: null,
              transferPeer: { line: 3, date: '2026-11-04', description: 'Spiele Shop', amount: 100, accountName: 'Ausgabenkonto' },
              details: { counterpartyIban: 'DE89370400440532013000', purpose: null, kind: null, valueDate: null, mandateId: null, creditorId: null, charges: null },
            }
          : e,
      ),
    }
    const fetchMock = renderPage(() => json(withPeer))
    await upload({ step: 'account' })
    fireEvent.change(screen.getByLabelText('„Ausgabenkonto“ in der Datei'), { target: { value: '2' } })
    next()
    // The accounts changed, so the preview is calculated again first
    await screen.findByRole('region', { name: 'Schon in deiner Planung' })
    next()
    fireEvent.click(screen.getByRole('button', { name: /Alle Vorschläge übernehmen/ }))
    fireEvent.click(within(row('Auf Pocket')[0]).getByRole('button', { name: 'Vorschlag: Umbuchung' }))
    commitAll('4 Buchungen übernehmen')

    expect(await screen.findByRole('status')).toHaveTextContent('4 Buchungen übernommen.')
    const sentBody = body(fetchMock)
    expect(sentBody.rows[3]).toMatchObject({
      description: 'Auf Pocket', transfer: true, counterpartyIban: 'DE89370400440532013000', transferPeerFingerprint: 'b'.repeat(64),
    })
    expect(sentBody.rows[0].transferPeerFingerprint).toBeUndefined()
  })

  it('shows why a file cannot be read', async () => {
    renderPage(() =>
      json({ status: 400, errors: [{ field: 'file', message: 'Das Format der Datei ist unbekannt.' }] }, 400),
    )
    const file = new File(['x'], 'x.csv', { type: 'text/csv' })
    fireEvent.change(screen.getByLabelText('CSV-Datei wählen'), { target: { files: [file] } })

    expect(await screen.findByRole('alert')).toHaveTextContent('Das Format der Datei ist unbekannt.')
  })

  // US34
  it('lists earlier imports and undoes one after asking', async () => {
    const fetchMock = renderPage()

    const batch = await screen.findByRole('listitem', { name: /Import vom/ })
    expect(batch).toHaveTextContent('N26 · 12 Buchungen')
    expect(within(batch).getByRole('link', { name: '01.10.2026 bis 31.10.2026' })).toHaveAttribute(
      'href',
      '#/transaktionen?von=2026-10-01&bis=2026-10-31',
    )
    fireEvent.click(within(batch).getByRole('button', { name: 'Rückgängig' }))
    fireEvent.click(within(batch).getByRole('button', { name: 'Endgültig löschen' }))

    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/api/imports/4' && init?.method === 'DELETE')).toBe(true),
    )
  })

  describe('subcategories in the import', () => {
    it('offers the subcategories of the chosen category in a row and takes the subcategory', async () => {
      renderPage()
      await upload()
      const [first] = row('Spiele Shop')
      expect(within(first).queryByLabelText('Unterkategorie für Spiele Shop')).not.toBeInTheDocument()

      fireEvent.change(within(first).getByLabelText('Kategorie für Spiele Shop'), { target: { value: '8' } })
      const sub = within(first).getByLabelText('Unterkategorie für Spiele Shop')
      expect(within(sub).getAllByRole('option').map((o) => o.textContent)).toEqual([
        '– Unterkategorie (optional) –',
        'Kino',
        '+ Neue Unterkategorie …',
      ])
      fireEvent.change(sub, { target: { value: '81' } })

      expect(within(first).getByLabelText('Kategorie für Spiele Shop')).toHaveValue('8')
      expect(within(first).getByLabelText('Unterkategorie für Spiele Shop')).toHaveValue('81')
    })

    it('creates a new subcategory below the chosen category from a row', async () => {
      const fetchMock = renderPage()
      await upload()
      const [first] = row('Spiele Shop')

      fireEvent.change(within(first).getByLabelText('Kategorie für Spiele Shop'), { target: { value: '8' } })
      fireEvent.change(within(first).getByLabelText('Unterkategorie für Spiele Shop'), { target: { value: 'new' } })
      const created = screen.getByRole('dialog', { name: 'Neue Unterkategorie von Freizeit' })
      fireEvent.change(within(created).getByRole('textbox', { name: 'Name' }), { target: { value: 'Spiele' } })
      fireEvent.click(within(created).getByRole('button', { name: 'Anlegen' }))

      await waitFor(() => expect(within(first).getByLabelText('Unterkategorie für Spiele Shop')).toHaveValue('50'))
      const call = fetchMock.mock.calls.find(([url, init]) => url === '/api/categories' && init?.method === 'POST')
      expect(JSON.parse(String(call?.[1]?.body))).toMatchObject({ name: 'Spiele', parentId: 8 })
    })
  })
})

// Decisions 91, 92 and 106: what the import keeps per stage, and the balance of the file
describe('ImportPage per Ist stage', () => {
  const me = (istStage: number, setupDone = false) => ({ id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage, setupDone })

  beforeEach(() => window.sessionStorage.clear())

  afterEach(() => {
    currentMe = []
    vi.unstubAllGlobals()
    window.location.hash = ''
    window.sessionStorage.clear()
  })

  // Decision 110: stage 2 takes the regular rows and the balance; the rows show only on request
  it('takes only the regular rows in stage 2 and shows them on request', async () => {
    currentMe = me(2)
    const fetchMock = renderPage(() => json({ ...preview, series: [spielSeries] }))
    // the page knows the user (and so the stage) before the file is read
    await screen.findByRole('link', { name: 'Zurück zur Einrichtung' })
    await upload({ step: 'account' })

    expect(within(screen.getByRole('list', { name: 'Schritte' })).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '1. Konto & Kontostand',
      '2. Regelmäßige Buchungen',
      '3. Übernehmen',
    ])
    expect(screen.getByRole('region', { name: 'Datei' })).toHaveTextContent(
      'In Stufe 2: Kontostand übernimmt die App aus der Datei die regelmäßigen Buchungen und, wenn du willst, den Kontostand.',
    )
    next()
    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
    fireEvent.click(within(card).getByRole('button', { name: /Vorschlag: Freizeit/ }))
    fireEvent.click(within(card).getByRole('button', { name: 'Als Fixkosten speichern' }))
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))

    const summary = screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })
    // the row that fulfils a term and the two rows of the series
    expect(summary).toHaveTextContent('3 regelmäßige Buchungen werden übernommen')
    expect(summary).toHaveTextContent('Deine übrigen 2 Ausgaben zählen als variable Ausgaben.')
    expect(within(summary).queryByRole('list', { name: 'Neue Buchungen' })).not.toBeInTheDocument()
    fireEvent.click(within(summary).getByRole('button', { name: 'Buchungen ansehen' }))
    const list = within(summary).getByRole('list', { name: 'Neue Buchungen' })
    expect(within(list).getByRole('checkbox', { name: 'Auf Pocket importieren' })).not.toBeChecked()
    fireEvent.click(within(list).getByRole('checkbox', { name: 'Auf Pocket importieren' }))
    expect(summary).toHaveTextContent('4 Buchungen werden übernommen')
    expect(summary).toHaveTextContent('Deine übrigen Ausgabe zählt als variable Ausgaben.')

    fireEvent.click(screen.getByRole('button', { name: '4 Buchungen übernehmen' }))
    await screen.findByRole('status')
    expect(body(fetchMock).rows.map((r: { description: string }) => r.description)).toEqual([
      'Kino Nord',
      'Spiele Shop',
      'Spiele Shop',
      'Auf Pocket',
    ])
    // the setup keeps the suggestions of the file for its later steps
    expect(JSON.parse(window.sessionStorage.getItem('setup-import') ?? 'null')).toMatchObject({ rows: 4, recurring: 3 })
  })

  // Ticket #242: a stage changed while the import is open starts it again with the choices of the new stage
  it('starts the import again when the stage changes', async () => {
    currentMe = me(2, true)
    renderPage(() => json({ ...preview, series: [spielSeries] }))
    await screen.findByRole('link', { name: 'Zu den Transaktionen' })
    await upload({ step: 'recurring' })
    expect(screen.queryByText('Deine Stufe hat sich geändert, darum beginnt der Import neu.')).not.toBeInTheDocument()

    currentMe = me(4, true)
    await act(() => client.invalidateQueries({ queryKey: ['me'] }))

    expect(await screen.findByText('Deine Stufe hat sich geändert, darum beginnt der Import neu.')).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Datei' })).toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: 'Schritte' })).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '1. Konto',
      '2. Regelmäßige Buchungen',
      '3. Buchungen prüfen',
      '4. Übernehmen',
    ])
    next()
    fireEvent.click(within(screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })).getByRole('button', { name: 'Nein' }))
    next()
    // the rows start as in stage 4: every new row is imported
    expect(within(row('Kino Nord')[0]).getByRole('checkbox', { name: 'Kino Nord importieren' })).toBeChecked()
    expect(within(row('Spiele Shop')[0]).getByRole('checkbox', { name: 'Spiele Shop importieren' })).toBeChecked()
  })

  it('switches the rows of a declined series off in stage 2', async () => {
    currentMe = me(2)
    renderPage(() => json({ ...preview, series: [spielSeries] }))
    await screen.findByRole('link', { name: 'Zurück zur Einrichtung' })
    await upload({ step: 'recurring' })
    fireEvent.click(within(screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })).getByRole('button', { name: 'Nein' }))
    fireEvent.click(screen.getByRole('button', { name: 'Keine' }))
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))

    expect(screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })).toHaveTextContent(
      '0 Buchungen werden übernommen',
    )
  })

  // Decision 110: a balance by hand in stage 2 when the file has none, optional
  it('takes a balance entered by hand in stage 2', async () => {
    currentMe = me(2, true)
    const fetchMock = renderPage()
    await screen.findByRole('link', { name: 'Zu den Transaktionen' })
    await upload({ step: 'account' })

    const balanceCard = screen.getByRole('region', { name: 'Kontostand (optional)' })
    const field = within(balanceCard).getByLabelText(/Kontostand am 04\.11\.2026 \(Ausgabenkonto\)/)
    fireEvent.change(field, { target: { value: '12,345' } })
    expect(within(balanceCard).getByRole('alert')).toHaveTextContent('Bitte einen Kontostand wie 1.234,56 eingeben.')
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeDisabled()
    fireEvent.change(field, { target: { value: '1.234,56' } })
    expect(screen.getByRole('button', { name: 'Weiter' })).toBeEnabled()
    next()
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))

    expect(screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })).toHaveTextContent(
      'Kontostand 1.234,56 € am 04.11.2026 wird eingetragen.',
    )
    fireEvent.click(screen.getByRole('button', { name: '1 Buchung übernehmen' }))
    await screen.findByRole('status')
    expect(body(fetchMock).sources[0]).toEqual({
      key: 'C24:Ausgabenkonto',
      newAccountName: 'C24 Ausgabenkonto',
      balanceDate: '2026-11-04',
      balanceAmount: 1234.56,
    })
    expect(body(fetchMock).sources[1]).toEqual({ key: 'C24:Pocket Urlaub', newAccountName: 'C24 Pocket Urlaub' })
  })

  // Decision 110: stage 3 filters only by search, Zählt als and Übernehmen
  it('offers fewer filters in stage 3', async () => {
    currentMe = me(3, true)
    renderPage()
    await screen.findByRole('link', { name: 'Zu den Transaktionen' })
    await upload()

    expect(screen.getByLabelText('Beschreibung suchen')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Zählt als filtern: Alle Arten' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Übernehmen filtern: Übernehmen: alle' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Fix oder variabel filtern/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Einnahmen oder Ausgaben filtern/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Konto filtern/ })).not.toBeInTheDocument()
  })

  // Decision 112: below stage 4 a recognized Umbuchung or Sparen is offered, a category is not
  it('offers recognized transfers in stage 3 but no categories', async () => {
    currentMe = me(3, true)
    renderPage(() =>
      json({ ...preview, entries: preview.entries.map((e) => (e.line === 5 ? { ...e, transferCertain: true } : e)) }),
    )
    await screen.findByRole('link', { name: 'Zu den Transaktionen' })
    await upload()

    const pocket = row('Auf Pocket')[0]
    expect(within(row('Spiele Shop')[0]).queryByRole('button', { name: /Vorschlag/ })).not.toBeInTheDocument()
    expect(within(pocket).getByRole('button', { name: 'Vorschlag: Umbuchung' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Alle Vorschläge übernehmen (1)' }))

    expect(kindOf(pocket, 'Auf Pocket')).toBe('transfer')
    expect(pocket).toHaveTextContent('Gegenbuchung wird ebenfalls zur Umbuchung')
    expect(screen.getByRole('button', { name: 'Alle Vorschläge übernehmen (0)' })).toBeDisabled()
  })

  it('stores no booking in stage 1 during the setup, only the balance of the file on request', async () => {
    currentMe = me(1)
    const fetchMock = renderPage(() =>
      json({
        ...preview,
        sources: [{ ...preview.sources[0], balanceDate: '2026-11-15', balanceAmount: 1234.56 }],
        series: [spielSeries],
      }),
    )
    await screen.findByRole('link', { name: 'Zurück zur Einrichtung' })
    await upload({ step: 'account' })

    // Decision 110: a slim step, the balance folded and unticked
    expect(screen.getByRole('region', { name: 'Datei' })).not.toHaveTextContent('Die Datei enthält')
    const balance = screen.getByLabelText(/Kontostand aus der Datei übernehmen: 1\.234,56/)
    expect(balance).not.toBeChecked()
    fireEvent.click(balance)
    // Decision 106: the setup shows the regular bookings itself, so that step is left out
    expect(within(screen.getByRole('list', { name: 'Schritte' })).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '1. Konto',
      '2. Übernehmen',
    ])
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))
    expect(screen.queryByRole('group', { name: 'Fixkosten „Spiele Shop“' })).not.toBeInTheDocument()
    const summary = screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })
    expect(summary).toHaveTextContent('Kontostand 1.234,56 € am 15.11.2026 wird eingetragen.')
    expect(summary).not.toHaveTextContent('Keine Buchung wird gespeichert')
    fireEvent.click(screen.getByRole('button', { name: 'Für Vorschläge nutzen' }))

    await waitFor(() => expect(window.location.hash).toBe('#/einrichtung/2'))
    expect(body(fetchMock)).toEqual({
      profile: 'C24',
      sources: [{ key: 'C24:Ausgabenkonto', newAccountName: 'C24 Ausgabenkonto', balanceDate: '2026-11-15', balanceAmount: 1234.56 }],
      rows: [],
    })
  })

  it('says when nothing is chosen in stage 1 outside the setup', async () => {
    currentMe = me(1, true)
    renderPage(() => json({ ...preview, series: [spielSeries] }))
    await screen.findByRole('link', { name: 'Zur Planung' })
    await upload({ step: 'recurring' })
    fireEvent.click(within(screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })).getByRole('button', { name: 'Nein' }))
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))

    expect(screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })).toHaveTextContent(
      'Du hast nichts zum Speichern gewählt. Mit „Zurück“ kannst du regelmäßige Buchungen in deine Planung übernehmen.',
    )
  })

  // Ticket #207: the stage is named, and without a series there is nothing to go back for
  it('names stage 1 and says when the file has no regular bookings', async () => {
    currentMe = me(1, true)
    renderPage(() => json({ ...preview, series: [] }))
    await screen.findByRole('link', { name: 'Zur Planung' })
    await upload({ step: 'account' })
    expect(screen.getByRole('region', { name: 'Datei' })).toHaveTextContent(
      'In Stufe 1: Nur Plan liest die App aus der Datei nur die regelmäßigen Buchungen für deine Planung. Es wird keine Buchung gespeichert.',
    )
    next()
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))

    expect(screen.getByRole('region', { name: 'Das passiert, wenn du übernimmst' })).toHaveTextContent(
      'In dieser Datei gibt es keine regelmäßigen Buchungen, darum speichert der Import nichts.',
    )
  })

  it('saves a series as an item in stage 1 outside the setup, without a booking', async () => {
    currentMe = me(1, true)
    const fetchMock = renderPage(() => json({ ...preview, series: [spielSeries] }))
    // R39: stage 1 has no page Transaktionen
    expect(await screen.findByRole('link', { name: 'Zur Planung' })).toHaveAttribute('href', '#/planung')
    await upload({ step: 'recurring' })

    expect(screen.queryByRole('region', { name: 'Schon in deiner Planung' })).not.toBeInTheDocument()
    const card = screen.getByRole('group', { name: 'Fixkosten „Spiele Shop“' })
    fireEvent.click(within(card).getByRole('button', { name: /Vorschlag: Freizeit/ }))
    fireEvent.click(within(card).getByRole('button', { name: 'Als Fixkosten speichern' }))
    fireEvent.click(screen.getByRole('button', { name: 'Weiter zur Zusammenfassung' }))
    fireEvent.click(screen.getByRole('button', { name: 'Übernehmen' }))

    expect(await screen.findByRole('status')).toHaveTextContent('1 Posten in deiner Planung gespeichert.')
    expect(body(fetchMock)).toEqual({
      series: [{ startDate: '2026-08-01', amount: -4.99, description: 'Spiele Shop', categoryId: 8, source: 'C24:Ausgabenkonto' }],
      profile: 'C24',
      sources: [
        { key: 'C24:Ausgabenkonto', newAccountName: 'C24 Ausgabenkonto' },
        { key: 'C24:Pocket Urlaub', newAccountName: 'C24 Pocket Urlaub' },
      ],
      rows: [],
    })
  })
})

// Section 27 (38e): the kind of an import row; Umbuchung and Sparen live in the column Art, not in the category
function kindOf(rowElement: HTMLElement, description: string) {
  const art = within(rowElement).getByLabelText(`Art: ${description}`) as HTMLSelectElement
  if (art.value !== 'transfer') {
    return (within(rowElement).queryByLabelText(`Kategorie für ${description}`) as HTMLSelectElement | null)?.value ?? ''
  }
  return (within(rowElement).getByLabelText(`Zählt als Sparen: ${description}`) as HTMLInputElement).checked
    ? 'saving'
    : 'transfer'
}

function setKind(rowElement: HTMLElement, description: string, kind: 'transfer' | 'saving') {
  fireEvent.change(within(rowElement).getByLabelText(`Art: ${description}`), { target: { value: 'transfer' } })
  const tick = within(rowElement).getByLabelText(`Zählt als Sparen: ${description}`) as HTMLInputElement
  if (tick.checked !== (kind === 'saving')) {
    fireEvent.click(tick)
  }
}
