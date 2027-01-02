import { useRef, useState } from 'react'
import { useMe } from '../api/auth'
import { useAccountForecast, useAccounts } from '../api/accounts'
import { useBanks, type Bank } from '../api/banks'
import { useCategories } from '../api/categories'
import { errorText } from '../api/client'
import { useSavingGoals } from '../api/goals'
import { usePlan } from '../api/plan'
import { useWealth, type Depot } from '../api/wealth'
import { usePayTerm, useUnpayTerm } from '../api/terms'
import type { AccountLine, ForecastAccount, ForecastTerm, PlannedItem } from '../api/types'
import { AccountDialog } from '../components/AccountDialog'
import { sameTerm, type TickedTerm } from '../components/accounts/forecast'
import { AccountItem, type AccountView } from '../components/accounts/AccountItem'
import { BankDialog } from '../components/accounts/BankDialog'
import { BankMark } from '../components/accounts/BankMark'
import { ForecastRows, GoalEntry, type ForecastActions } from '../components/accounts/ForecastRows'
import { PlannedItemDialog } from '../components/PlannedItemDialog'
import { SavingGoalDialog } from '../components/SavingGoalDialog'
import { ErrorMessage } from '../components/ui/ErrorMessage'
import { Loading } from '../components/ui/Loading'
import { PageHeader } from '../components/ui/PageHeader'
import { Segmented } from '../components/ui/Segmented'
import { Toast, type ToastMessage } from '../components/ui/Toast'
import { useBookingDialog } from '../components/useBookingDialog'
import { depotContent } from '../components/wealth/wealthHelpers'
import { currentMonth, formatDate, formatEuro, formatMonthName, todayIso } from '../format'
import { ROUTES } from '../router'
import { hiddenPages } from '../stages'

const STORE = 'budget.accounts'

/**
 * Konten (sections 31 and 32): the accounts by bank (R112) in one line each, the way to the end of the month behind it
 * (R115), the same for all together, the depots and the account management.
 */
export function AccountsPage() {
  const accounts = useAccounts()
  const forecast = useAccountForecast()
  const banks = useBanks()
  const categories = useCategories(currentMonth()).data
  // The planned items behind the entries (R115)
  const items = usePlan(forecast.data?.month ?? currentMonth()).data?.items ?? []
  const goals = useSavingGoals().data ?? []
  // A depot is worth here what it is on Vermögen
  const wealth = useWealth()
  const depotOf = (id: number) => wealth.data?.depotList.find((d) => d.accountId === id)
  const pay = usePayTerm()
  const unpay = useUnpayTerm()
  // One tick at a time, also on a double click before the buttons are locked
  const running = useRef(false)
  const page = useRef<HTMLElement>(null)
  const booking = useBookingDialog({ categories, defaultDate: todayIso() })
  // Stage 1 has no page Transaktionen, so nothing is booked there
  const bookings = !hiddenPages(useMe().data?.istStage ?? 4).includes('transactions')
  // 27f4 (decision 60): the account in the window; 'new' for a new one
  const [editAccount, setEditAccount] = useState<AccountLine | 'new' | null>(null)
  const [editBank, setEditBank] = useState<Bank | null>(null)
  const [editItem, setEditItem] = useState<PlannedItem | null>(null)
  // R114: kept in this browser
  const [view, setView] = useState<AccountView>(() => (localStorage.getItem(STORE) === 'free' ? 'free' : 'today'))
  const [editGoal, setEditGoal] = useState<number | 'new' | null>(null)
  const [ticked, setTicked] = useState<TickedTerm[]>([])
  const [archivedOpen, setArchivedOpen] = useState(false)
  const [toast, setToast] = useState<ToastMessage | null>(null)
  const [error, setError] = useState<string | null>(null)

  if (accounts.isPending || forecast.isPending || banks.isPending) {
    return <Loading text="Lade Konten …" />
  }
  const failed = accounts.error ?? forecast.error ?? banks.error
  if (failed) {
    return <p className="error">Konten konnten nicht geladen werden: {failed.message}</p>
  }
  const data = forecast.data!
  const all = accounts.data!.flatMap((g) => g.accounts)
  const archived = all.filter((a) => a.archived)
  const lineOf = (id: number) => all.find((a) => a.id === id) ?? null
  // R112: by the name of the bank as they come from the backend, the accounts without one last
  const byBank = (list: ForecastAccount[]) =>
    [...banks.data!, null]
      .map((bank) => ({ bank, list: list.filter((a) => (lineOf(a.id)?.bankId ?? null) === (bank?.id ?? null)) }))
      .filter((group) => group.list.length > 0)
  const depots = data.accounts.filter((a) => a.role === 'DEPOT')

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

  function openItem(item: PlannedItem | undefined) {
    if (item) {
      setEditItem(item)
    } else {
      window.location.hash = ROUTES.planning
    }
  }

  function changeView(next: AccountView) {
    setView(next)
    localStorage.setItem(STORE, next)
  }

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

  const actions: ForecastActions = {
    ticked,
    onTick: bookings ? (term, done) => void tick(term, done) : undefined,
    ticking: pay.isPending || unpay.isPending,
    onTerm: (id) => openItem(items.find((i) => i.id === id)),
    // Several planned items make up one budget: they stand together on the Planung
    onBudget: ({ itemIds }) => openItem(itemIds.length === 1 ? items.find((i) => i.id === itemIds[0]) : undefined),
    onReserve: (itemKey) => openItem(items.find((i) => i.itemKey === itemKey)),
    onGoal: setEditGoal,
  }
  const bankList = (list: ForecastAccount[]) =>
    byBank(list).map(({ bank, list: ofBank }) => (
      <section key={bank?.id ?? 'none'} className="card bank-card" aria-label={bank?.name ?? 'Ohne Bank'}>
        <div className="bank-head">
          <BankMark shortName={bank?.shortName ?? '–'} color={bank?.color ?? null} />
          <h3>{bank?.name ?? 'Ohne Bank'}</h3>
          {bank && (
            <button type="button" aria-label={`Bank ${bank.name} bearbeiten`} onClick={() => setEditBank(bank)}>
              Bearbeiten
            </button>
          )}
        </div>
        <ul>
          {ofBank.map((account) => (
            <AccountItem
              key={account.id}
              account={account}
              line={lineOf(account.id)}
              month={data.month}
              view={view}
              depotValue={depotOf(account.id)?.value}
              transactions={bookings}
              actions={actions}
              onEdit={() => setEditAccount(lineOf(account.id))}
            />
          ))}
        </ul>
      </section>
    ))
  const { total } = data
  const several = total.accounts + total.missing > 1

  return (
    <section className={several ? 'accounts-page with-total' : 'accounts-page'} ref={page} tabIndex={-1}>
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
      <ErrorMessage>{error}</ErrorMessage>
      <div className="accounts-columns">
        {several && (
          <section className="card accounts-total" aria-label="Alle Konten">
            <h2>Alle Konten</h2>
            {total.accounts > 0 && (
              <ForecastRows
                accounts={data.accounts.filter((a) => a.forecast !== null)}
                sums={total}
                month={data.month}
                actions={actions}
              />
            )}
            {/* R110: they are not in the sums */}
            {total.missing > 0 && (
              <p className="hint">{total.missing === 1 ? '1 Kontostand fehlt' : `${total.missing} Kontostände fehlen`}</p>
            )}
          </section>
        )}
        <div className="accounts-list">
          {total.accounts > 0 && (
            <Segmented
              label="Anzeige der Konten"
              value={view}
              onChange={changeView}
              options={[
                { value: 'today', label: 'Heute' },
                { value: 'free', label: `Ende ${formatMonthName(data.month)} frei` },
              ]}
            />
          )}
          {bankList(data.accounts.filter((a) => a.role !== 'DEPOT'))}
          {data.outside.length > 0 && (
            <section className="card bank-card" aria-label="Nicht in der App">
              <div className="bank-head">
                <h3>Nicht in der App</h3>
              </div>
              <ul className="calc-entries">
                {data.outside.map((g) => (
                  <GoalEntry key={g.id} goal={g} amount={formatEuro(g.amount)} onOpen={() => setEditGoal(g.id)} />
                ))}
              </ul>
            </section>
          )}
          <div className="accounts-foot">
            <button type="button" onClick={() => setEditAccount('new')}>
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

          {depots.length > 0 && (
            <>
              <h2>Depots</h2>
              <ErrorMessage>{wealth.error && !wealth.data && errorText(wealth.error, 'Die Depots konnten nicht geladen werden.')}</ErrorMessage>
              {bankList(depots)}
            </>
          )}
        </div>
      </div>

      {editBank && <BankDialog bank={editBank} onClose={() => setEditBank(null)} />}
      {editItem && categories && (
        <PlannedItemDialog
          categories={categories}
          item={editItem}
          month={data.month}
          onClose={() => setEditItem(null)}
          onDone={(message) => {
            setEditItem(null)
            setToast(message)
          }}
        />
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
 * (depot, null while it
 * is loading).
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
