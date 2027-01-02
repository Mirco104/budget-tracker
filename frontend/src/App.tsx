import { Bell } from './components/Bell'
import { ConfirmLoginHost } from './components/ConfirmLoginDialog'
import { ChangelogDialog } from './components/ChangelogDialog'
import { lazy, Suspense, useEffect, useState, type ReactNode } from 'react'
import { AccountsPage } from './pages/AccountsPage'
import { useLogout, useMe } from './api/auth'
import type { Me } from './api/types'
import { AccountMenu } from './components/ui/AccountMenu'
import { Icon, type IconName } from './components/ui/Icon'
import { ModeBadge } from './components/ui/ModeBadge'
import { ReleaseBadge } from './components/ui/ReleaseBadge'
import { APP_COMMIT, APP_VERSION } from './version'
import { currentMonth } from './format'
import { AcceptInvitationPage } from './pages/AcceptInvitationPage'
import { DashboardPage } from './pages/DashboardPage'
import { LoginPage } from './pages/LoginPage'
import { ResetPasswordPage } from './pages/ResetPasswordPage'
import { PlanningPage } from './pages/PlanningPage'
import { SettingsPage } from './pages/SettingsPage'
import { TransactionsRoute } from './pages/TransactionsPage'
import { areaOf, IMPORT_ROUTE, ROUTES, useHash, usePage, useStartAtTop, type Page } from './router'
import { HomePage } from './pages/HomePage'
import { ForecastPage } from './pages/wealth/ForecastPage'
import { SavingPage } from './pages/wealth/SavingPage'
import { TaxPage } from './pages/wealth/TaxPage'
import { WealthOverviewPage } from './pages/wealth/WealthOverviewPage'
import { DepotsPage } from './pages/wealth/DepotsPage'
import { WealthSetupPage } from './pages/wealth/WealthSetupPage'
import { Toast } from './components/ui/Toast'
import { useImportOpen } from './importSession'
import { ImportPage } from './pages/ImportPage'
import { hiddenPages } from './stages'
import { QuoteAttribution } from './components/wealth/QuoteAttribution'
import { Loading, LoadingBar } from './components/ui/Loading'
import { keepSetupOf } from './setupImport'

// Loaded when the tab is first opened: the page brings Recharts, which would otherwise double the initial bundle
const EvaluationPage = lazy(() =>
  import('./pages/EvaluationPage').then((module) => ({ default: module.EvaluationPage })),
)

// US40: the setup wizard brings Recharts for its Sankey diagram as well
const SetupPage = lazy(() => import('./pages/SetupPage').then((module) => ({ default: module.SetupPage })))

// The main tabs (US29); the settings live in the account menu. Section 28: each area has its own tabs.
const TABS: { page: Page; label: string; icon: IconName }[] = [
  { page: 'overview', label: 'Übersicht', icon: 'overview' },
  { page: 'transactions', label: 'Transaktionen', icon: 'transactions' },
  { page: 'planning', label: 'Planung', icon: 'planning' },
  { page: 'evaluation', label: 'Auswertung', icon: 'evaluation' },
  { page: 'accounts', label: 'Konten', icon: 'accounts' },
]

const WEALTH_TABS: { page: Page; label: string; icon: IconName }[] = [
  { page: 'wealth', label: 'Übersicht', icon: 'overview' },
  { page: 'depots', label: 'Depots', icon: 'depot' },
  { page: 'saving', label: 'Sparen', icon: 'saving' },
  { page: 'forecast', label: 'Prognose', icon: 'forecast' },
  { page: 'tax', label: 'Steuern', icon: 'tax' },
]

/** Section 28: the switch Budget | Vermögen in the header; on the start page neither is chosen. */
function AreaSwitch({ page }: { page: Page }) {
  const area = areaOf(page)
  return (
    <nav className="segmented area-switch" aria-label="Bereich">
      <a href={ROUTES.overview} aria-current={area === 'budget' ? 'true' : undefined}>
        Budget
      </a>
      <a href={ROUTES.wealth} aria-current={area === 'wealth' ? 'true' : undefined}>
        Vermögen
      </a>
    </nav>
  )
}

// US15: an invitation link opens the app with ?einladung=<token>
function invitationToken(): string | null {
  return new URLSearchParams(window.location.search).get('einladung')
}

// US36: a password reset link opens the app with ?passwort=<token>
function resetToken(): string | null {
  return new URLSearchParams(window.location.search).get('passwort')
}

/** Every page needs a signed-in user; without one the login page shows (US14). */
function App() {
  const me = useMe()
  const [token, setToken] = useState(invitationToken)
  const [reset, setReset] = useState(resetToken)

  function handleAccepted() {
    window.history.replaceState(null, '', window.location.pathname)
    setToken(null)
  }

  function handleReset() {
    window.history.replaceState(null, '', window.location.pathname)
    setReset(null)
  }

  if (reset) {
    return (
      <SignedOut>
        <ResetPasswordPage token={reset} onDone={handleReset} />
      </SignedOut>
    )
  }

  if (token) {
    return (
      <SignedOut>
        <AcceptInvitationPage token={token} onAccepted={handleAccepted} />
      </SignedOut>
    )
  }
  if (me.data) {
    return (
      <>
        <SignedIn me={me.data} />
        <ConfirmLoginHost />
      </>
    )
  }
  return (
    <SignedOut>
      {me.isPending && <Loading text="Lade …" />}
      {me.error && <p className="error">Der Server ist nicht erreichbar: {me.error.message}</p>}
      {me.data === null && <LoginPage />}
    </SignedOut>
  )
}

function Brand({ href }: { href?: string }) {
  const Tag = href ? 'a' : 'div'
  return (
    <Tag className="brand" href={href}>
      <span className="brand-mark" aria-hidden="true">
        B
      </span>
      <span className="brand-name">Budget-Tracker</span>
      {/* Ticket #129: side by side, on the phone one above the other */}
      <span className="brand-badges">
        <ReleaseBadge />
        <ModeBadge />
      </span>
    </Tag>
  )
}

// Static pages in public/, reachable with and without sign-in (section 15); ticket #129: the version, the commit on hover;
// ticket #159: a click on it shows the changes
function LegalLinks({ signedIn = false }: { signedIn?: boolean }) {
  const [changes, setChanges] = useState(false)
  return (
    <footer className="legal">
      <a href="/impressum.html">Impressum</a>
      <a href="/datenschutz.html">Datenschutz</a>
      <button
        type="button"
        className="app-version"
        title={APP_COMMIT ? `Commit ${APP_COMMIT}` : undefined}
        aria-haspopup="dialog"
        onClick={() => setChanges(true)}
      >
        Version {APP_VERSION}
      </button>
      {/* Section 28.5: the attribution of a quote source that is on, e.g. CoinGecko */}
      {signedIn && <QuoteAttribution />}
      {changes && <ChangelogDialog onClose={() => setChanges(false)} />}
    </footer>
  )
}

/** Login and invitation: one centered card. */
function SignedOut({ children }: { children: ReactNode }) {
  return (
    <main className="auth-page">
      <Brand />
      <div className="card">{children}</div>
      <LegalLinks />
    </main>
  )
}

function SignedIn({ me }: { me: Me }) {
  // Before the setup or the import reads what the browser session holds
  useState(() => keepSetupOf(me.id))
  const logout = useLogout()
  const address = usePage()
  // R85: until the setup of the wealth part is done every address of the area opens it; the budget stays reachable
  const wealthSetupOpen = me.setupDone && !me.wealthSetupDone && areaOf(address) === 'wealth' && address !== 'wealthSetup'
  const page = wealthSetupOpen ? 'wealthSetup' : address
  const [toast, setToast] = useState<string | null>(null)
  // The month of overview and planning (27f2); it stays when switching pages. Transaktionen has its own period.
  const [month, setMonth] = useState(currentMonth)
  const hash = useHash()
  useStartAtTop()
  // US40, US41: until the setup is done the app opens it; the import may run in between (start with bank files)
  const setupOpen = !me.setupDone && page !== 'setup' && hash !== IMPORT_ROUTE
  // While the setup runs (also its import) tabs, notifications and the profile menu are hidden: they would only lead back
  const inSetup = page === 'setup' || !me.setupDone
  // R39: pages the stage does not need are hidden; their address leads to the overview
  const hidden = hiddenPages(me.istStage)
  const pageHidden = hidden.includes(page) && !(page === 'transactions' && hash === IMPORT_ROUTE)
  // Ticket #183: an open import stays mounted, hidden on other pages, so its choices survive a switch of pages
  const onImport = page === 'transactions' && hash === IMPORT_ROUTE
  const importOpen = useImportOpen()
  useEffect(() => {
    if (setupOpen) {
      window.location.hash = ROUTES.setup
    } else if (pageHidden) {
      window.location.hash = ROUTES.overview
    } else if (wealthSetupOpen) {
      // In place of the address that led here, so "Zurück" of the browser does not come back to it
      window.location.replace(ROUTES.wealthSetup)
    }
  }, [setupOpen, pageHidden, wealthSetupOpen])

  return (
    <>
      <LoadingBar />
      <header className="app-header">
        <div className="app-header-inner">
          <Brand href={inSetup ? undefined : ROUTES.home} />
          {!inSetup && <AreaSwitch page={page} />}
          {/* R105: on Meine Finanzen no area is chosen yet, so there is no menu */}
          {!inSetup && page !== 'wealthSetup' && page !== 'home' && (
          <nav className="tabs" aria-label="Hauptnavigation">
            {(areaOf(page) === 'wealth' ? WEALTH_TABS : TABS).filter((tab) => !hidden.includes(tab.page)).map((tab) => (
              <a
                key={tab.page}
                className="tab"
                href={ROUTES[tab.page]}
                aria-current={page === tab.page ? 'page' : undefined}
              >
                <Icon name={tab.icon} />
                <span className="tab-label">{tab.label}</span>
              </a>
            ))}
          </nav>
          )}
          {!inSetup && (
            <>
              <Bell />
              <AccountMenu
                me={me}
                settingsHref={ROUTES.settings}
                signingOut={logout.isPending}
                onSignOut={() => logout.mutate()}
              />
            </>
          )}
        </div>
      </header>

      <main className="content">
        {page === 'home' && <HomePage />}
        {page === 'wealth' && <WealthOverviewPage />}
        {page === 'wealthSetup' && <WealthSetupPage me={me} onClosed={setToast} />}
        {page === 'depots' && <DepotsPage />}
        {page === 'saving' && <SavingPage />}
        {page === 'forecast' && <ForecastPage />}
        {page === 'tax' && <TaxPage />}
        {page === 'overview' && <DashboardPage month={month} onMonthChange={setMonth} />}
        {page === 'transactions' && !pageHidden && !onImport && <TransactionsRoute />}
        {(onImport || importOpen) && (
          <div hidden={!onImport}>
            <ImportPage />
          </div>
        )}
        {page === 'planning' && <PlanningPage month={month} onMonthChange={setMonth} />}
        {page === 'evaluation' && !pageHidden && (
          <Suspense fallback={<Loading text="Lade Auswertung …" />}>
            <EvaluationPage />
          </Suspense>
        )}
        {page === 'settings' && <SettingsPage me={me} />}
        {page === 'accounts' && <AccountsPage />}
        {page === 'setup' && (
          <Suspense fallback={<Loading text="Lade Einrichtung …" />}>
            <SetupPage me={me} />
          </Suspense>
        )}
        {toast !== null && <Toast message={toast} onDone={() => setToast(null)} />}
        <LegalLinks signedIn />
      </main>
    </>
  )
}

export default App
