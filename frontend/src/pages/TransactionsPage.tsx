import { useState } from 'react'
import { useBankAccounts } from '../api/bankAccounts'
import { useCategories } from '../api/categories'
import { errorText } from '../api/client'
import { useReserves } from '../api/reserves'
import { useCategorizeTransactions, useTransactionRange, useTransactionsBetween } from '../api/transactions'
import type { Category, Transaction } from '../api/types'
import { AddBookingButton, AddBookingFab } from '../components/Booking'
import { BookingList } from '../components/BookingList'
import { SelectionBar } from '../components/SelectionBar'
import { Toast } from '../components/ui/Toast'
import { TransactionFilters } from '../components/TransactionFilters'
import { Icon } from '../components/ui/Icon'
import { PageHeader } from '../components/ui/PageHeader'
import { useBookingDialog } from '../components/useBookingDialog'
import { categoryFits, DIRECTIONS, facetCounts, IMPORTED_OPTIONS, NO_FILTERS, type Filters } from '../filters'
import { currentMonth, formatEuro, todayIso } from '../format'
import { isCompleteDate, periodLabel, presetPeriod, PRESETS, type Period, type PeriodPreset } from '../period'
import { useImportOpen } from '../importSession'
import { IMPORT_ROUTE, useTransactionsRoute } from '../router'
import { ExpectedSection } from '../components/ExpectedSection'
import { totals } from '../sums'
import { Loading } from '../components/ui/Loading'

/** For the filter Art: an expense is fix (fulfils a term, P5) or variable; income and transfers are neither. */
function kindOf(entry: Transaction): string {
  if (entry.transfer || entry.amount > 0) {
    return 'NONE'
  }
  return entry.fix ? 'FIX' : 'VARIABLE'
}

/** 27f4: for the filter Einnahmen / Ausgaben; a transfer (R27) is neither. */
function directionOf(entry: Transaction): string {
  if (entry.transfer) {
    return 'TRANSFER'
  }
  return entry.amount > 0 ? 'INCOME' : 'EXPENSE'
}

/** AP 32: for the filter Importiert (decision 75). */
function importedOf(entry: Transaction): string {
  return entry.imported ? 'YES' : 'NO'
}

/**
 * The value of the filter Kategorie for an entry: a transfer (R27) is chosen like a category when booking; a booking
 * without category (R37) has its own value.
 */
const TRANSFER_CATEGORY = 'transfer'
const WITHOUT_CATEGORY = 'without'
function categoryOf(entry: Transaction): string {
  if (entry.transfer) {
    return TRANSFER_CATEGORY
  }
  return entry.categoryId === null ? WITHOUT_CATEGORY : String(entry.categoryId)
}

/** US26: whether an entry passes the filters (description, category with its subcategories R32, account, kind, imported). */
function matchesFilters(entry: Transaction, filters: Filters, categories: Category[]): boolean {
  const search = filters.query.trim().toLocaleLowerCase('de-DE')
  return (
    categoryFits(categoryOf(entry), filters.category, categories) &&
    (filters.account === '' || String(entry.accountId) === filters.account) &&
    (filters.kind === '' || kindOf(entry) === filters.kind) &&
    (filters.direction === '' || directionOf(entry) === filters.direction) &&
    (filters.imported === '' || importedOf(entry) === filters.imported) &&
    (search === '' || entry.description.toLocaleLowerCase('de-DE').includes(search))
  )
}

/** Ticket #136: a transfer or Sparen has no category (R27), so the selection leaves it out. */
const selectable = (entry: Transaction) => !entry.transfer

const FACET_KEYS = {
  category: categoryOf,
  account: (entry: Transaction) => String(entry.accountId),
  kind: (entry: Transaction) => kindOf(entry),
  direction: directionOf,
  imported: importedOf,
}

/**
 * The entries of a period (US26), default this month, grouped by day; search and category filter the loaded
 * entries. Booking is in a dialog (US27, decision 30).
 */
export function TransactionsPage({
  initialPeriod = null,
  focusExpected = false,
  initialCategory = '',
  initialDirection = '',
}: {
  initialPeriod?: Period | null
  focusExpected?: boolean
  /** A category filter from the address bar (R46), e.g. from the Auswertung */
  initialCategory?: string
  /** A direction filter from the address bar (INCOME or EXPENSE) */
  initialDirection?: string
}) {
  const today = todayIso()
  // Ticket #183: a hint back to an import that is still open
  const importOpen = useImportOpen()
  // A period in the address bar (e.g. after an import, US33) starts as a custom period
  const [preset, setPreset] = useState<PeriodPreset>(initialPeriod ? 'custom' : 'month')
  const [custom, setCustom] = useState<Period>(() => initialPeriod ?? presetPeriod('month', today))
  // Description, category, account (US26, US30: only with more than one) and kind: fix, variable or income (P5)
  const [filters, setFilters] = useState<Filters>({
    ...NO_FILTERS,
    category: initialCategory,
    direction: initialDirection,
  })
  // 27f4: the filters hide behind a button until it is clicked; a filter from the address bar shows them
  const [filtersOpen, setFiltersOpen] = useState(initialCategory !== '' || initialDirection !== '')

  // 27f4: "Gesamt" goes from the first to the last booking; without any booking it shows this month
  const range = useTransactionRange(preset === 'all')
  const period =
    preset === 'custom'
      ? custom
      : preset === 'all'
        ? range.data?.from && range.data.to
          ? { from: range.data.from, to: range.data.to }
          : presetPeriod('month', today)
        : presetPeriod(preset, today)
  const complete =
    isCompleteDate(period.from) && isCompleteDate(period.to) && !(preset === 'all' && range.isPending)
  const transactions = useTransactionsBetween(period.from, period.to, complete)
  const categories = useCategories(currentMonth())
  const bankAccounts = useBankAccounts()
  // Compact reserve pot (R14, decision 15); details on the Auswertung page.
  const reserves = useReserves()
  const booking = useBookingDialog({ categories: categories.data, defaultDate: today })
  // Ticket #136: the selection mode with the chosen bookings and the category for them
  const [selecting, setSelecting] = useState(false)
  const [chosenIds, setChosenIds] = useState<Set<number>>(() => new Set())
  const [chosenCategory, setChosenCategory] = useState('')
  const [toast, setToast] = useState<string | null>(null)
  const [selectionError, setSelectionError] = useState<string | null>(null)
  const categorize = useCategorizeTransactions()

  function choosePreset(next: PeriodPreset) {
    if (next === 'custom' && preset !== 'custom') {
      // Starts with the period shown so far
      setCustom(period)
    }
    setPreset(next)
  }

  const loaded = transactions.data ?? []
  const categoryList = categories.data ?? []
  const matches = (entry: Transaction, current: Filters) => matchesFilters(entry, current, categoryList)
  const shown = loaded.filter((entry) => matches(entry, filters))
  // Ticket #84: the hits of each filter option with the other filters
  const counts = facetCounts(loaded, filters, matches, FACET_KEYS)
  const sums = totals(shown)
  // The active filters behind the button "Filter"; the search is always shown
  const hidden = [filters.category, filters.kind, filters.account, filters.direction, filters.imported].filter((v) => v !== '').length
  const filtered = hidden > 0 || filters.query.trim() !== ''
  const accounts = bankAccounts.data ?? []
  // Only the shown bookings count, so a filter change never assigns hidden ones
  const choosable = shown.filter(selectable)
  const chosen = choosable.filter((entry) => chosenIds.has(entry.id))

  function toggle(entry: Transaction) {
    setChosenIds((current) => {
      const next = new Set(current)
      if (next.has(entry.id)) {
        next.delete(entry.id)
      } else {
        next.add(entry.id)
      }
      return next
    })
  }

  function stopSelecting() {
    setSelecting(false)
    setChosenIds(new Set())
    setChosenCategory('')
    setSelectionError(null)
  }

  async function assignChosen() {
    setSelectionError(null)
    try {
      await categorize.mutateAsync({ ids: chosen.map((entry) => entry.id), categoryId: Number(chosenCategory) })
      const name = categoryList.find((c) => String(c.id) === chosenCategory)?.name ?? ''
      setToast(`${chosen.length === 1 ? '1 Buchung' : `${chosen.length} Buchungen`} „${name}“ zugeordnet.`)
      setChosenIds(new Set())
      setChosenCategory('')
    } catch (e) {
      setSelectionError(errorText(e, 'Zuordnen fehlgeschlagen.'))
    }
  }

  return (
    <section>
      <PageHeader title="Transaktionen">
        <a className="button-link" href={IMPORT_ROUTE}>
          Importieren
        </a>
        <AddBookingButton onClick={booking.openNew} />
      </PageHeader>
      {importOpen && (
        <p className="hint import-open-hint" role="status">
          Ein Import ist noch offen. <a href={IMPORT_ROUTE}>Weiter importieren</a>
        </p>
      )}

      <div className="filters">
        <div className="chips" role="group" aria-label="Zeitraum">
          {PRESETS.map((option) => (
            <button
              key={option.value}
              type="button"
              className="chip plain"
              aria-pressed={preset === option.value}
              onClick={() => choosePreset(option.value)}
            >
              {option.label}
            </button>
          ))}
        </div>

        {preset === 'custom' && (
          <div className="period-fields">
            <label className="field">
              Von
              <input
                type="date"
                value={custom.from}
                max={custom.to || undefined}
                onChange={(e) => setCustom({ ...custom, from: e.target.value })}
              />
            </label>
            <label className="field">
              Bis
              <input
                type="date"
                value={custom.to}
                min={custom.from || undefined}
                onChange={(e) => setCustom({ ...custom, to: e.target.value })}
              />
            </label>
          </div>
        )}

        <TransactionFilters
          filters={filters}
          onChange={setFilters}
          counts={counts}
          categories={categories.data ?? []}
          extraCategoryOptions={[
            { value: WITHOUT_CATEGORY, label: 'Ohne Kategorie' },
            { value: TRANSFER_CATEGORY, label: 'Umbuchung' },
          ]}
          directions={DIRECTIONS}
          importedOptions={IMPORTED_OPTIONS}
          accounts={accounts.map((account) => ({
            value: String(account.id),
            label: account.archived ? `${account.name} (archiviert)` : account.name,
          }))}
          // 27f4: the search stays; the other filters fold behind the button, which counts the active ones
          expanded={filtersOpen}
          toggle={
            <>
              <button
                type="button"
                className={hidden > 0 ? 'chip plain filter-toggle active' : 'chip plain filter-toggle'}
                aria-expanded={filtersOpen}
                onClick={() => setFiltersOpen((v) => !v)}
              >
                <Icon name="filter" size={16} />
                Filter{hidden > 0 && ` (${hidden})`}
              </button>
              <button
                type="button"
                className="chip plain"
                aria-pressed={selecting}
                onClick={() => (selecting ? stopSelecting() : setSelecting(true))}
              >
                Auswählen
              </button>
              {filtered && (
                <button type="button" className="link-button" onClick={() => setFilters(NO_FILTERS)}>
                  Filter zurücksetzen
                </button>
              )}
            </>
          }
        />

        {transactions.data && (
          <p className="hint period-summary" aria-live="polite">
            {periodLabel(period)} · {shown.length === 1 ? '1 Eintrag' : `${shown.length} Einträge`} · Einnahmen{' '}
            {formatEuro(sums.income)} · Ausgaben {formatEuro(sums.expenses)}
          </p>
        )}
      </div>

      {categories.error && <p className="error">Kategorien konnten nicht geladen werden: {categories.error.message}</p>}

      {reserves.data && reserves.data.reserves.length > 0 && (
        <p className="hint">
          Rücklagen: monatlich {formatEuro(reserves.data.monthlyReserve)} zurücklegen, jetzt angespart{' '}
          {formatEuro(reserves.data.reserveBalance)}.
        </p>
      )}

      {!complete && preset === 'custom' && <p className="hint">Bitte „Von“ und „Bis“ vollständig angeben.</p>}
      {complete && transactions.isPending && <Loading text="Lade Transaktionen …" />}
      {transactions.error && (
        <p className="error">
          Transaktionen konnten nicht geladen werden: {errorText(transactions.error, 'Unbekannter Fehler')}
        </p>
      )}
      {transactions.data && shown.length === 0 && (
        <p className="card empty">
          {filtered ? 'Keine Einträge für diesen Filter.' : 'Keine Einträge in diesem Zeitraum.'}
        </p>
      )}
      {selecting && (
        <>
          <SelectionBar
            count={chosen.length}
            shown={choosable.length}
            onSelectAll={() => setChosenIds(new Set(choosable.map((entry) => entry.id)))}
            onClear={() => setChosenIds(new Set())}
            categories={categoryList}
            value={chosenCategory}
            onChange={setChosenCategory}
            onAssign={() => void assignChosen()}
            onDone={stopSelecting}
            busy={categorize.isPending}
          />
          {selectionError && (
            <p className="error" role="alert">
              {selectionError}
            </p>
          )}
        </>
      )}
      {shown.length > 0 && (
        <BookingList
          entries={shown}
          categories={categories.data ?? []}
          today={today}
          showAccount={accounts.length > 1}
          onSelect={booking.openEdit}
          selection={selecting ? { ids: chosenIds, toggle, selectable } : undefined}
        />
      )}

      {/* Concept 4.2: the terms of the current month that are still expected, at the end of the list */}
      {categories.data && (
        <ExpectedSection
          from={presetPeriod('month', today).from}
          to={presetPeriod('month', today).to}
          categories={categories.data}
          focus={focusExpected}
        />
      )}

      <AddBookingFab onClick={booking.openNew} />
      {booking.element}
      {toast && <Toast message={toast} onDone={() => setToast(null)} />}
    </section>
  )
}

/**
 * Transaktionen; a new period in the address bar starts the list afresh. Its sub page Importieren (US33) is mounted by
 * the app, so an open import outlives a switch of pages (ticket #183).
 */
export function TransactionsRoute() {
  const route = useTransactionsRoute()
  return (
    <TransactionsPage
      key={route.hash}
      initialPeriod={route.period}
      focusExpected={route.expected}
      initialCategory={route.category}
      initialDirection={route.direction}
    />
  )
}
