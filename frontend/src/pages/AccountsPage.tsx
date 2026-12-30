import { useRef, useState } from 'react'
import { useMe } from '../api/auth'
import { useAccountForecast, useAccounts } from '../api/accounts'
import { useCategories } from '../api/categories'
import { errorText } from '../api/client'
import { useSavingGoals } from '../api/goals'
import { useWealth, type Depot } from '../api/wealth'
import { usePayTerm, useUnpayTerm } from '../api/terms'
import type { AccountLine, ForecastTerm } from '../api/types'
import { ROLE_HINTS, ROLE_NAMES } from '../accountRoles'
import { AccountDialog } from '../components/AccountDialog'
import { sameTerm, type TickedTerm } from '../components/accounts/forecast'
import { ForecastCard, GoalRow } from '../components/accounts/ForecastCard'
import { ForecastTotals } from '../components/accounts/ForecastTotals'
import { SavingGoalDialog } from '../components/SavingGoalDialog'
import { ErrorMessage } from '../components/ui/ErrorMessage'
import { InfoTip } from '../components/ui/InfoTip'
import { Loading } from '../components/ui/Loading'
import { PageHeader } from '../components/ui/PageHeader'
import { Toast } from '../components/ui/Toast'
import { useBookingDialog } from '../components/useBookingDialog'
import { depotContent, seriesColor } from '../components/wealth/wealthHelpers'
import { currentMonth, formatDate, formatEuro, todayIso } from '../format'
import { hiddenPages } from '../stages'

/**
 * Konten (section 31): every account today and at the end of the month, what of it is free, the saving goals (R98) and
 * the account management.
 */
export function AccountsPage() {
  const accounts = useAccounts()
  const forecast = useAccountForecast()
  const goals = useSavingGoals().data ?? []
  // A depot is worth here what it is on Vermögen
  const wealth = useWealth()
  const depotOf = (id: number) => wealth.data?.depotList.find((d) => d.accountId === id)
  const pay = usePayTerm()
  const unpay = useUnpayTerm()
  // One tick at a time, also on a double click before the buttons are locked
  const running = useRef(false)
  const page = useRef<HTMLElement>(null)
  const booking = useBookingDialog({ categories: useCategories(currentMonth()).data, defaultDate: todayIso() })
  // Stage 1 has no page Transaktionen, so nothing is booked there
  const bookings = !hiddenPages(useMe().data?.istStage ?? 4).includes('transactions')
  // 27f4 (decision 60): the account in the window; 'new' for a new one
  const [editAccount, setEditAccount] = useState<AccountLine | 'new' | null>(null)
  const [editGoal, setEditGoal] = useState<number | 'new' | null>(null)
  const [ticked, setTicked] = useState<TickedTerm[]>([])
  const [archivedOpen, setArchivedOpen] = useState(false)
  const [toast, setToast] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  if (accounts.isPending || forecast.isPending) {
    return <Loading text="Lade Konten …" />
  }
  const failed = accounts.error ?? forecast.error
  if (failed) {
    return <p className="error">Konten konnten nicht geladen werden: {failed.message}</p>
  }
  const data = forecast.data!
  const all = accounts.data!.flatMap((g) => g.accounts)
  const archived = all.filter((a) => a.archived)
  // A depot has no forecast; it gets a card only for a goal that lies there
  const cards = data.accounts.filter((a) => a.role !== 'DEPOT' || a.goals.length > 0)
  const depots = all.filter((a) => a.role === 'DEPOT' && !a.archived && !cards.some((c) => c.id === a.id))
  const goalIds = [...data.accounts.flatMap((a) => a.goals), ...data.outside].map((g) => g.id).sort((a, b) => a - b)
  const colorOf = (id: number) => seriesColor(goalIds.indexOf(id))
  const lineOf = (id: number) => all.find((a) => a.id === id) ?? null

  function closeAccount() {
    setEditAccount(null)
    // The button that opened the window is gone once its missing balance is entered
    setTimeout(() => {
      if (document.activeElement === null || document.activeElement === document.body) {
        page.current?.focus()
      }
    })
  }
  const goal = typeof editGoal === 'number' ? goals.find((g) => g.id === editGoal) : undefined

  async function tick(term: ForecastTerm, done: boolean) {
    if (running.current) {
      return
    }
    running.current = true
    setError(null)
    const ref = { itemId: term.itemId!, date: term.date }
    try {
      if (done) {
        await unpay.mutateAsync(ref)
        setTicked((list) => list.filter((t) => !sameTerm(t.term, term)))
        setToast(`${term.name} ist wieder offen.`)
        return
      }
      // A transfer stands on both of its accounts
      const rows = data.accounts.flatMap((a) =>
        (['incoming', 'outgoing'] as const).flatMap((side) =>
          (a.forecast?.[side].terms ?? []).filter((t) => sameTerm(t, term)).map((t) => ({ accountId: a.id, side, term: t })),
        ),
      )
      // Right away, so the row and the focus on it stay while the forecast loads again
      setTicked((list) => [...list, ...rows])
      const { date } = await pay.mutateAsync(ref)
      setToast(`${term.name} ${date === todayIso() ? 'heute' : `am ${formatDate(date)}`} gebucht.`)
    } catch (e) {
      if (!done) {
        setTicked((list) => list.filter((t) => !sameTerm(t.term, term)))
      }
      setError(errorText(e, 'Das hat nicht geklappt.'))
    } finally {
      running.current = false
    }
  }

  return (
    <section className="accounts-page" ref={page} tabIndex={-1}>
      <PageHeader title="Konten">
        <button type="button" onClick={() => setEditGoal('new')}>
          + Sparziel
        </button>
        {bookings && (
          <button type="button" className="primary" onClick={booking.openNew}>
            + Buchung
          </button>
        )}
      </PageHeader>
      {data.total.accounts + data.total.missing > 1 && <ForecastTotals data={data} />}
      <ErrorMessage>{error}</ErrorMessage>
      {cards.map((account) => {
        const line = lineOf(account.id)
        return (
          <ForecastCard
            key={account.id}
            account={account}
            month={data.month}
            badge={line?.archived ? 'archiviert' : line?.defaultAccount && cards.length > 1 ? 'Standard' : null}
            belowLimit={line?.belowLimit ?? false}
            depotValue={depotOf(account.id)?.value}
            colorOf={colorOf}
            ticked={ticked}
            onTick={bookings ? (term, done) => void tick(term, done) : undefined}
            ticking={pay.isPending || unpay.isPending}
            onGoal={setEditGoal}
            onEdit={() => setEditAccount(line)}
          />
        )
      })}
      {data.outside.length > 0 && (
        <section className="card fc-card" aria-label="Nicht in der App">
          <div className="fc-head">
            <h2>Nicht in der App</h2>
          </div>
          <ul className="fc-list">
            {data.outside.map((g) => (
              <li key={g.id}>
                <GoalRow goal={g} color={colorOf(g.id)} onOpen={() => setEditGoal(g.id)} />
              </li>
            ))}
          </ul>
        </section>
      )}
      {depots.length > 0 && (
        <section className="card fc-card" aria-label={ROLE_NAMES.DEPOT}>
          <div className="fc-head">
            <h2>{ROLE_NAMES.DEPOT}</h2>
            <InfoTip label={`Was bedeutet ${ROLE_NAMES.DEPOT}?`}>{ROLE_HINTS.DEPOT}</InfoTip>
          </div>
          <ErrorMessage>{wealth.error && !wealth.data && errorText(wealth.error, 'Die Depots konnten nicht geladen werden.')}</ErrorMessage>
          <ul className="item-list">
            {depots.map((account) => (
              <AccountRow key={account.id} account={account} depot={depotOf(account.id) ?? null} onOpen={() => setEditAccount(account)} />
            ))}
          </ul>
        </section>
      )}
      <div className="accounts-foot">
        <button type="button" className="link-button" onClick={() => setEditAccount('new')}>
          + Neues Konto
        </button>
        {archived.length > 0 && (
          <button type="button" className="link-button" aria-expanded={archivedOpen} onClick={() => setArchivedOpen((v) => !v)}>
            Archiviert ({archived.length}) {archivedOpen ? '▴' : '▾'}
          </button>
        )}
      </div>
      {archivedOpen && archived.length > 0 && (
        <section className="card" aria-label="Archiviert">
          <ul className="item-list">
            {archived.map((account) => (
              <AccountRow key={account.id} account={account} depot={depotOf(account.id)} onOpen={() => setEditAccount(account)} />
            ))}
          </ul>
        </section>
      )}

      {editAccount && (
        <AccountDialog
          account={editAccount === 'new' ? null : editAccount}
          askBalance={editAccount !== 'new' && editAccount.balanceMissing}
          onClose={closeAccount}
        />
      )}
      {(editGoal === 'new' || goal) && (
        <SavingGoalDialog
          goal={goal ?? null}
          onClose={() => setEditGoal(null)}
          onDone={(message) => {
            setEditGoal(null)
            setToast(message)
          }}
        />
      )}
      {booking.element}
      {toast !== null && <Toast message={toast} onDone={() => setToast(null)} />}
    </section>
  )
}

/**
 * 27f4 (decision 60): name, hint and the app balance (P11); the whole row opens the window of the account. For depots
 * and archived accounts, and in the setup wizard (decision 82). A depot shows its value and what it holds as on Vermögen
 * (depot, null while
 * it is loading).
 */
export function AccountRow({ account, depot, onOpen }: { account: AccountLine; depot?: Depot | null; onOpen: () => void }) {
  return (
    <li>
      <button type="button" className="account-row account-open" onClick={onOpen} aria-label={`Konto ${account.name} bearbeiten`}>
        <span className="item-main">
          <span className="item-name">
            {account.name}
            {account.defaultAccount && <span className="badge">Standard</span>}
          </span>
          <span className="tx-meta">
            {depot !== undefined
              ? depot && depotContent(depot)
              : account.role === 'DEPOT' && !account.statementDate
                ? null
                : account.statementDate
                  ? `Bank am ${formatDate(account.statementDate)}: ${formatEuro(account.statementAmount)}`
              : 'noch kein Kontostand eingetragen'}
            {/* P12: an own limit is named, 0 € only when the balance is below it */}
            {account.lowerLimit !== null && (account.belowLimit || account.lowerLimitMode === 'CUSTOM') && (
              <span className={account.belowLimit ? 'below-limit' : undefined}>
                {' '}
                · {account.belowLimit ? 'unter ' : ''}Untergrenze {formatEuro(account.lowerLimit)}
              </span>
            )}
          </span>
        </span>
        <span className={account.belowLimit ? 'item-amount below-limit' : 'item-amount'}>
          {depot !== undefined ? depot && formatEuro(depot.value) : formatEuro(account.balance)}
        </span>
      </button>
    </li>
  )
}
