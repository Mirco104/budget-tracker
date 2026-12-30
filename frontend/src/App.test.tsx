import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { currentMonth, shiftMonth } from './format'

// Fictional signed-in user; all other calls stay pending
const me = { id: 1, email: 'person-a@example.test', displayName: 'Person A', role: 'USER', istStage: 4, setupDone: true, wealthLevel: 'HOLDINGS', wealthSetupDone: true }

function json(body: unknown, status = 200) {
  return Promise.resolve(new Response(JSON.stringify(body), { status }))
}

function renderWithClient() {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <App />
    </QueryClientProvider>,
  )
}

/** Signed in; without an address in the bar the overview of the budget, like most tests expect. */
async function renderApp() {
  if (!window.location.hash) {
    window.history.replaceState(null, '', '/#/uebersicht')
  }
  vi.stubGlobal(
    'fetch',
    vi.fn((url: string) => (url === '/api/auth/me' ? json(me) : new Promise(() => {}))),
  )
  renderWithClient()
  await screen.findByRole('navigation', { name: 'Hauptnavigation' })
}

/** Like a click on a link or the browser's back button: the hash changes and the app follows. */
function goTo(hash: string) {
  act(() => {
    window.location.hash = hash
    window.dispatchEvent(new HashChangeEvent('hashchange'))
  })
}

afterEach(() => {
  window.history.replaceState(null, '', '/')
})

describe('App', () => {
  // Ticket #183: a read file stays open while the user looks at other pages, with all choices
  it('keeps an open import when switching pages and leads back to it', async () => {
    const preview = {
      profile: 'C24', profileLabel: 'C24', rows: 1, newRows: 1, duplicates: 0, skipped: 0,
      sources: [{ key: 'C24:Konto', name: 'Konto', accountId: 1, suggestedName: 'C24 Konto', balanceDate: null, balanceAmount: null }],
      entries: [{
        line: 2, status: 'NEW', reason: null, fingerprint: 'a'.repeat(64), source: 'C24:Konto', date: '2026-11-04', amount: -2.99,
        description: 'Spiele Shop', counterparty: 'Spiele Shop', bankCategory: null, suggestionKey: 'spiele shop', categoryId: null,
        certain: false, transfer: false, transferCertain: false, transferPeerId: null, transferPeer: null, replaces: null,
        duplicateOf: null, details: null,
      }],
      series: [], budgetSuggestions: [], income: { average: null, minimum: null, months: 0 },
    }
    vi.stubGlobal(
      'fetch',
      vi.fn((url: string) => {
        if (url === '/api/auth/me') return json(me)
        if (url === '/api/imports/preview') return json(preview)
        if (url === '/api/bank-accounts') return json([{ id: 1, name: 'Girokonto', iban: null, defaultAccount: true, archived: false, used: true }])
        if (url.startsWith('/api/categories') || url === '/api/imports') return json([])
        return new Promise(() => {})
      }),
    )
    window.location.hash = '#/transaktionen/import'
    renderWithClient()
    const file = new File(['Transaktionstyp,Buchungsdatum'], 'export.csv', { type: 'text/csv' })
    fireEvent.change(await screen.findByLabelText('CSV-Datei wählen'), { target: { files: [file] } })
    await screen.findByRole('region', { name: 'Datei' })
    // A choice of the user: the import goes on to its second step (decision 103)
    fireEvent.click(screen.getByRole('button', { name: 'Weiter' }))
    expect(screen.getByRole('list', { name: 'Schritte' })).toHaveTextContent('2. Regelmäßige Buchungen')

    goTo('#/uebersicht')
    expect(screen.getByRole('heading', { level: 1, name: 'Übersicht' })).toBeInTheDocument()
    // Still mounted but hidden, so it is not in the accessibility tree
    expect(screen.queryByRole('heading', { level: 1, name: 'Importieren' })).not.toBeInTheDocument()
    expect(screen.getByText('Importieren', { selector: 'h1' })).not.toBeVisible()

    goTo('#/transaktionen')
    expect(await screen.findByText('Ein Import ist noch offen.', { exact: false })).toBeVisible()
    expect(screen.getByRole('link', { name: 'Weiter importieren' })).toHaveAttribute('href', '#/transaktionen/import')

    goTo('#/transaktionen/import')
    expect(screen.getByRole('heading', { level: 1, name: 'Importieren' })).toBeVisible()
    expect(screen.getByText('Schritt 2 von 4')).toBeVisible()

    // Abbrechen ends the import; the transactions no longer point to it
    fireEvent.click(screen.getAllByRole('button', { name: 'Abbrechen' })[0])
    goTo('#/transaktionen')
    await screen.findByRole('heading', { level: 1, name: 'Transaktionen' })
    expect(screen.queryByText('Ein Import ist noch offen.', { exact: false })).not.toBeInTheDocument()
  })

  // Section 28: after signing in the start page "Meine Finanzen" opens, neither area is chosen
  it('shows the brand and opens the start page by default', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn((url: string) => (url === '/api/auth/me' ? json(me) : new Promise(() => {}))),
    )
    renderWithClient()
    expect(await screen.findByRole('heading', { level: 1, name: 'Meine Finanzen' })).toBeInTheDocument()

    expect(screen.getByText('Budget-Tracker')).toBeInTheDocument()
    // R105: no area is chosen yet, so there are no tabs
    expect(screen.queryByRole('navigation', { name: 'Hauptnavigation' })).not.toBeInTheDocument()
    const area = screen.getByRole('navigation', { name: 'Bereich' })
    expect(within(area).getByRole('link', { name: 'Budget' })).not.toHaveAttribute('aria-current')
    expect(within(area).getByRole('link', { name: 'Vermögen' })).not.toHaveAttribute('aria-current')
    expect(screen.getByRole('link', { name: /^Vermögennetto/ })).toHaveAttribute('href', '#/vermoegen')
  })

  // Section 28: the switch Budget | Vermögen changes the tabs; each area has its own
  it('switches between the areas Budget and Vermögen with their own tabs', async () => {
    await renderApp()
    const area = screen.getByRole('navigation', { name: 'Bereich' })
    expect(within(area).getByRole('link', { name: 'Budget' })).toHaveAttribute('aria-current', 'true')

    goTo('#/vermoegen/depots')
    expect(screen.getByRole('heading', { level: 1, name: 'Depots' })).toBeInTheDocument()
    expect(within(area).getByRole('link', { name: 'Vermögen' })).toHaveAttribute('aria-current', 'true')
    const tabs = within(screen.getByRole('navigation', { name: 'Hauptnavigation' })).getAllByRole('link')
    expect(tabs.map((tab) => tab.textContent)).toEqual(['Übersicht', 'Depots', 'Sparen', 'Prognose', 'Steuern'])
    expect(screen.getByRole('link', { name: 'Depots' })).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByRole('link', { name: 'Planung' })).not.toBeInTheDocument()

    goTo('#/vermoegen')
    expect(screen.getByRole('heading', { level: 1, name: 'Vermögen' })).toBeInTheDocument()
  })

  // R39, R41: stage 1 hides Transaktionen, its address leads to the overview; the Auswertung stays
  it('hides the pages a stage does not need', async () => {
    window.location.hash = '#/transaktionen'
    vi.stubGlobal(
      'fetch',
      vi.fn((url: string) => (url === '/api/auth/me' ? json({ ...me, istStage: 1 }) : new Promise(() => {}))),
    )
    renderWithClient()
    await screen.findByRole('navigation', { name: 'Hauptnavigation' })

    expect(screen.queryByRole('link', { name: 'Transaktionen' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Auswertung' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Planung' })).toBeInTheDocument()
    await waitFor(() => expect(window.location.hash).toBe('#/uebersicht'))
  })

  // US40: until the setup is done the app opens it; tabs, notifications and the profile menu are hidden meanwhile
  it('opens the setup while it is not done', async () => {
    window.location.hash = '#/planung'
    vi.stubGlobal(
      'fetch',
      vi.fn((url: string) => (url === '/api/auth/me' ? json({ ...me, setupDone: false }) : new Promise(() => {}))),
    )
    renderWithClient()

    await waitFor(() => expect(window.location.hash).toBe('#/einrichtung'))
    expect(screen.queryByRole('button', { name: /^Benachrichtigungen/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Konto und Einstellungen' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Planung' })).not.toBeInTheDocument()
  })

  // US29: four tabs as links; the settings live in the account menu
  it('has the tabs Übersicht, Transaktionen, Planung and Auswertung as links', async () => {
    await renderApp()

    const links = ['Übersicht', 'Transaktionen', 'Planung', 'Auswertung'].map((name) =>
      screen.getByRole('link', { name }),
    )
    expect(links.map((link) => link.getAttribute('href'))).toEqual([
      '#/uebersicht',
      '#/transaktionen',
      '#/planung',
      '#/auswertung',
    ])
    expect(links[0]).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByRole('link', { name: 'Einstellungen' })).not.toBeInTheDocument()
  })

  it('follows the address, also for the back button', async () => {
    await renderApp()

    goTo('#/planung')
    expect(screen.getByRole('heading', { level: 1, name: 'Planung' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Planung' })).toHaveAttribute('aria-current', 'page')

    goTo('#/uebersicht')
    expect(screen.getByRole('heading', { level: 1, name: 'Übersicht' })).toBeInTheDocument()
  })

  it('opens the page from the address on start', async () => {
    window.history.replaceState(null, '', '/#/transaktionen')

    await renderApp()

    expect(screen.getByRole('heading', { level: 1, name: 'Transaktionen' })).toBeInTheDocument()
  })

  it('starts a new page at the top, but leaves the position to the browser on the way back', async () => {
    const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    await renderApp()
    expect(scrollTo).not.toHaveBeenCalled()

    goTo('#/planung')
    expect(scrollTo).toHaveBeenCalledExactlyOnceWith(0, 0)

    act(() => window.history.back())
    expect(await screen.findByRole('heading', { level: 1, name: 'Übersicht' })).toBeInTheDocument()
    expect(scrollTo).toHaveBeenCalledTimes(1)
    scrollTo.mockRestore()
  })

  it('leaves the position to the section "Erwartet" and when only the filter in the address changes', async () => {
    const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    window.history.replaceState(null, '', '/#/transaktionen')
    await renderApp()

    goTo('#/transaktionen?von=2026-11-01&bis=2026-11-30')
    goTo('#/transaktionen/erwartet')
    expect(scrollTo).not.toHaveBeenCalled()
    scrollTo.mockRestore()
  })

  it('shows the overview for an unknown address', async () => {
    window.history.replaceState(null, '', '/#/gibt-es-nicht')

    await renderApp()

    expect(screen.getByRole('heading', { level: 1, name: 'Übersicht' })).toBeInTheDocument()
  })

  it('moves the month in the page header and jumps back to the current month', async () => {
    await renderApp()
    const current = currentMonth()
    const field = screen.getByLabelText('Monat wählen')
    expect(field).toHaveValue(current)
    // Hidden but still there, so the navigation does not move when it appears
    expect(screen.queryByRole('button', { name: 'Zum aktuellen Monat' })).not.toBeInTheDocument()
    expect(screen.getByText('Zum aktuellen Monat')).toHaveStyle({ visibility: 'hidden' })

    fireEvent.click(screen.getByRole('button', { name: 'Nächster Monat' }))
    expect(field).toHaveValue(shiftMonth(current, 1))

    fireEvent.click(screen.getByRole('button', { name: 'Vorheriger Monat' }))
    fireEvent.click(screen.getByRole('button', { name: 'Vorheriger Monat' }))
    expect(field).toHaveValue(shiftMonth(current, -1))

    fireEvent.click(screen.getByRole('button', { name: 'Zum aktuellen Monat' }))
    expect(field).toHaveValue(current)
  })

  it('takes a month that is picked or typed in the field', async () => {
    await renderApp()
    const field = screen.getByLabelText('Monat wählen')

    fireEvent.change(field, { target: { value: '2024-03' } })
    expect(field).toHaveValue('2024-03')
    expect(screen.getByRole('button', { name: 'Zum aktuellen Monat' })).toBeInTheDocument()

    // An incomplete entry is ignored, the month stays
    fireEvent.change(field, { target: { value: '' } })
    expect(field).toHaveValue('2024-03')
  })

  it('keeps the month of the overview when switching pages', async () => {
    await renderApp()
    fireEvent.click(screen.getByRole('button', { name: 'Nächster Monat' }))

    goTo('#/transaktionen')
    goTo('#/uebersicht')

    expect(screen.getByLabelText('Monat wählen')).toHaveValue(shiftMonth(currentMonth(), 1))
  })

  // US26: the transactions have their own period, starting at this month
  it('shows the transactions of this month as a period', async () => {
    await renderApp()

    goTo('#/transaktionen')

    expect(await screen.findByRole('button', { name: 'Dieser Monat' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.queryByLabelText('Monat wählen')).not.toBeInTheDocument()
  })

  // Decision 28: the planning page has its own month, starting at the current month
  // 27f2: overview and planning share their month
  it('opens the planning at the month chosen on the overview', async () => {
    await renderApp()
    fireEvent.click(screen.getByRole('button', { name: 'Nächster Monat' }))

    goTo('#/planung')

    expect(await screen.findByLabelText('Monat wählen', { selector: 'input' })).toHaveValue(shiftMonth(currentMonth(), 1))
  })

  // The analysis page is loaded on first use, because of the chart library
  // Decision 29: the analysis opens with the look back; the tab stays marked on its sub pages
  it('loads the analysis page when its tab is opened', async () => {
    await renderApp()

    goTo('#/auswertung/rueckblick')

    expect(screen.getByText('Lade Auswertung …')).toBeInTheDocument()
    // Transforming Recharts for the first import takes a while in the test environment
    await waitFor(
      () => expect(fetch).toHaveBeenCalledWith(expect.stringMatching(/^\/api\/evaluation\?from=.*&to=.*$/), expect.anything()),
      { timeout: 15000 },
    )
    // The first import of Recharts can take longer than 5 s when the whole suite runs in parallel
  }, 20000)

  it('opens the account menu with name, settings and sign-out', async () => {
    await renderApp()
    const avatar = screen.getByRole('button', { name: 'Konto und Einstellungen' })
    expect(avatar).toHaveTextContent('PA')
    expect(avatar).toHaveAttribute('aria-expanded', 'false')

    fireEvent.click(avatar)

    expect(avatar).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByText('person-a@example.test')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Einstellungen' })).toHaveAttribute('href', '#/einstellungen')
    expect(screen.getByRole('button', { name: 'Abmelden' })).toBeInTheDocument()

    fireEvent.keyDown(document, { key: 'Escape' })
    expect(screen.queryByRole('link', { name: 'Einstellungen' })).not.toBeInTheDocument()
  })

  // US10: settings do not depend on a month
  it('shows the settings without a month navigation', async () => {
    await renderApp()

    goTo('#/einstellungen')

    expect(screen.getByRole('heading', { level: 1, name: 'Einstellungen' })).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Monat' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Übersicht' })).not.toHaveAttribute('aria-current')
  })

  // Section 15: imprint and privacy notice, also without sign-in
  it('links to the imprint and the privacy notice on the login page', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(() => json({ status: 401, title: 'Nicht angemeldet' }, 401)),
    )
    renderWithClient()

    await screen.findByRole('heading', { name: 'Anmelden' })
    expect(screen.getByRole('link', { name: 'Impressum' })).toHaveAttribute('href', '/impressum.html')
    expect(screen.getByRole('link', { name: 'Datenschutz' })).toHaveAttribute('href', '/datenschutz.html')
    // Ticket #129: the version in the footer, on every page
    expect(screen.getByRole('contentinfo')).toHaveTextContent(/Version \d+\.\d+\.\d+/)
  })

  // Ticket #159: a click on the version shows the changes from CHANGELOG.md
  it('shows the changes on a click on the version', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(() => json({ status: 401, title: 'Nicht angemeldet' }, 401)),
    )
    renderWithClient()

    await screen.findByRole('heading', { name: 'Anmelden' })
    fireEvent.click(screen.getByRole('button', { name: /^Version / }))
    const dialog = screen.getByRole('dialog', { name: 'Änderungen' })
    expect(within(dialog).getByRole('region', { name: /^0\.1\.0-alpha/ })).toHaveTextContent('Kontoauszüge von C24')
    fireEvent.keyDown(dialog, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  // US14
  it('shows the login page without a session and signs out again', async () => {
    let signedIn = false
    const fetchMock = vi.fn((url: string, init?: RequestInit) => {
      if (url === '/api/auth/me') {
        return signedIn ? json(me) : json({ status: 401, title: 'Nicht angemeldet' }, 401)
      }
      if (url === '/api/auth/login') {
        signedIn = true
        return Promise.resolve(new Response(null, { status: 204 }))
      }
      if (url === '/api/auth/logout' && init?.method === 'POST') {
        signedIn = false
        return Promise.resolve(new Response(null, { status: 204 }))
      }
      return new Promise(() => {})
    })
    vi.stubGlobal('fetch', fetchMock)
    renderWithClient()

    await screen.findByRole('heading', { name: 'Anmelden' })
    expect(screen.queryByRole('navigation', { name: 'Hauptnavigation' })).not.toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('E-Mail'), { target: { value: 'person-a@example.test' } })
    fireEvent.change(screen.getByLabelText('Passwort'), { target: { value: 'test-only-password' } })
    fireEvent.click(screen.getByRole('button', { name: 'Anmelden' }))

    fireEvent.click(await screen.findByRole('button', { name: 'Konto und Einstellungen' }))
    fireEvent.click(screen.getByRole('button', { name: 'Abmelden' }))

    await screen.findByRole('heading', { name: 'Anmelden' })
  })

  // After the lazy loading test, so that one still sees the loading text
  // US29: a sub page has its own address and keeps its tab marked
  it('marks the Auswertung tab on its sub pages', async () => {
    await renderApp()

    goTo('#/auswertung/plan')

    const tab = screen.getByRole('link', { name: 'Auswertung' })
    expect(tab).toHaveAttribute('aria-current', 'page')
    expect(await screen.findByRole('link', { name: 'Plan' }, { timeout: 15000 })).toHaveAttribute(
      'aria-current',
      'page',
    )
  }, 20000)
})
