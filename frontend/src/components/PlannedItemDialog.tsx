import { useState, type FormEvent } from 'react'
import { useMe } from '../api/auth'
import { useBankAccounts } from '../api/bankAccounts'
import { AccountSelect } from './AccountSelect'
import { useLinkReserve } from '../api/accounts'
import { CategoryPicker } from './CategoryPicker'
import { ApiError } from '../api/client'
import { useSavingGoals } from '../api/goals'
import { fetchTerms } from '../api/terms'
import { useCreatePlannedItem, useDeletePlannedItem, usePastTerms, useUpdatePlannedItem } from '../api/plan'
import type { Category, EntryMode, PlanGroup, PlannedItem, PlannedItemInput, RhythmUnit, ReserveMode } from '../api/types'
import { formatDate, formatEuro, formatMonth, parseAmountInput, shiftMonth } from '../format'
import { RHYTHM_PRESETS } from '../labels'
import { anchorFromDay, dayOfAnchor } from '../planning'
import { transactionsPeriodHref } from '../router'
import { Dialog } from './ui/Dialog'
import { ErrorMessage } from './ui/ErrorMessage'
import type { ToastMessage } from './ui/Toast'
import { useErrorInView } from './ui/useErrorInView'
import { Segmented } from './ui/Segmented'

type Kind = 'income' | 'expense' | 'saving'
const FIELDS = ['name', 'amount', 'categoryId', 'rhythm', 'dueMonth', 'day', 'anchorDate', 'validFrom'] as const
type Field = (typeof FIELDS)[number]
type Errors = Partial<Record<Field, string>>

const KINDS: { value: Kind; label: string }[] = [
  { value: 'expense', label: 'Ausgabe' },
  { value: 'income', label: 'Einnahme' },
  { value: 'saving', label: 'Sparen' },
]

const ENTRY_MODES: { value: EntryMode; label: string }[] = [
  { value: 'TICK', label: 'beim Abhaken' },
  { value: 'AUTO', label: 'automatisch am Termin' },
  { value: 'MANUAL', label: 'selbst anlegen' },
]

const MONTH_NAMES = [
  'Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember',
]

/** The value of the field "Wie oft": a preset as "UNIT:COUNT", or NONE for "ohne festen Termin". */
const NONE = 'NONE'

const SERVER_FIELDS: Record<string, Field> = { rhythmCount: 'rhythm', rhythmUnit: 'rhythm' }

function kindOf(item: PlannedItem | null, group: PlanGroup | undefined): Kind {
  const g = item?.group ?? group
  return g === 'INCOME' ? 'income' : g === 'SAVING' ? 'saving' : 'expense'
}

// Decision 51, changed by decision 70: a dated item is ticked off, one without a date entered by the user
function defaultMode(rhythm: string): EntryMode {
  if (rhythm === NONE) {
    return 'MANUAL'
  }
  // Decision 70 (ticket #163): entering automatically is a deliberate choice
  return 'TICK'
}

interface Props {
  categories: Category[]
  /** The version to edit, or null for a new item. */
  item: PlannedItem | null
  /** The month the page shows: the default of "Gilt ab". */
  month: string
  /** The group of a new item (from the "+" of a group). */
  group?: PlanGroup
  /** Prefilled values of a new item, e.g. "Zum Sparen" with the unplanned rest. */
  preset?: {
    name?: string
    amount?: number
    categoryId?: number
    accountId?: number
    /** R69: a saving item for investing, e.g. "ETF-Sparplan", goes to a depot rather than to a savings account. */
    depot?: boolean
    day?: number
    /** "UNIT:COUNT" like the field "Wie oft", e.g. "MONTH:12" for a yearly payment (setup wizard). */
    rhythm?: string
    /** Decision 83: the setup wizard enters income and fixed costs automatically. */
    entryMode?: EntryMode
  }
  onClose: () => void
  onDone: (message: ToastMessage) => void
}

/** #322: the booking of the month a corrected Sparrate applies from stays as it is, so the message leads to it. */
async function keptBooking(before: PlannedItem, saved: PlannedItem, from: string): Promise<ToastMessage | null> {
  const same =
    before.accountId === saved.accountId &&
    (before.targetAccountId ?? null) === (saved.targetAccountId ?? null) &&
    before.amount === saved.amount
  if (saved.group !== 'SAVING' || same || saved.validFrom > from) {
    return null
  }
  const [year, month] = from.split('-').map(Number)
  const [first, last] = [`${from}-01`, `${from}-${new Date(year, month, 0).getDate()}`]
  // It is saved already, so a failure here says nothing about it
  const terms = await fetchTerms(first, last).catch(() => [])
  if (!terms.some((t) => t.itemKey === saved.itemKey && t.transactionId !== null)) {
    return null
  }
  return {
    text: `Gespeichert. Die Buchung im ${formatMonth(from)} bleibt unverändert.`,
    link: { label: 'Buchung ansehen', href: transactionsPeriodHref(first, last, { account: before.accountId }) },
  }
}

/**
 * Edit a planned item (concept 3.1): name, amount per payment, "Wie oft", day or due month, category, account, how it
 * is entered, working days and "Gilt ab". The monthly share is calculated by the backend (P2) and shown for a saved
 * item. A change asks from which month it applies; earlier months keep their plan.
 */
export function PlannedItemDialog({ categories, item, month, group, preset, onClose, onDone }: Props) {
  const create = useCreatePlannedItem()
  const update = useUpdatePlannedItem()
  const linkReserve = useLinkReserve()
  const remove = useDeletePlannedItem()
  const bankAccounts = useBankAccounts().data ?? []
  const goals = useSavingGoals().data ?? []

  const initialRhythm = item
    ? item.rhythmUnit === null
      ? NONE
      : `${item.rhythmUnit}:${item.rhythmCount}`
    : preset?.rhythm
      ? preset.rhythm
      : group === 'BUDGET'
        ? NONE
        : 'MONTH:1'
  const anchor = item?.anchorDate ? dayOfAnchor(item.anchorDate) : null
  const [kind, setKind] = useState<Kind>(kindOf(item, group))
  const [name, setName] = useState(item?.name ?? preset?.name ?? '')
  const [amount, setAmount] = useState(
    item ? Math.abs(item.amount).toFixed(2).replace('.', ',') : preset?.amount ? preset.amount.toFixed(2).replace('.', ',') : '',
  )
  const [categoryId, setCategoryId] = useState(
    item?.categoryId ? String(item.categoryId) : preset?.categoryId ? String(preset.categoryId) : '',
  )
  const [accountId, setAccountId] = useState(item ? String(item.accountId) : preset?.accountId ? String(preset.accountId) : '')
  const [goalId, setGoalId] = useState(
    item?.savingGoalId ? String(item.savingGoalId) : '',
  )
  // R69: "Auf Konto"; null until chosen, '' is "nicht in der App"
  const [chosenTarget, setChosenTarget] = useState<string | null>(item?.targetAccountId ? String(item.targetAccountId) : null)
  const [rhythm, setRhythm] = useState(initialRhythm)
  const [day, setDay] = useState(anchor ? String(anchor.day) : preset?.day ? String(preset.day) : '1')
  // Ticket #298: null until chosen. A preset month would enter a payment that never happened (P6). A monthly item that
  // becomes rare has no due month yet either.
  const [dueMonth, setDueMonth] = useState<number | null>(anchor && (item?.rhythmCount ?? 1) > 1 ? anchor.month : null)
  const [firstDate, setFirstDate] = useState(item?.anchorDate ?? `${month}-01`)
  const [entryMode, setEntryMode] = useState<EntryMode>(item?.entryMode ?? preset?.entryMode ?? defaultMode(initialRhythm))
  const [workdaysOnly, setWorkdaysOnly] = useState(item?.workdaysOnly ?? false)
  // A change applies from the month the page shows, never before the version starts
  const [validFrom, setValidFrom] = useState(item && item.validFrom > month ? item.validFrom : month)
  const [errors, setErrors] = useState<Errors>({})
  const form = useErrorInView(errors)
  const [generalError, setGeneralError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [confirmingDelete, setConfirmingDelete] = useState(false)

  const [unit, count] = rhythm === NONE ? [null, null] : (rhythm.split(':') as [RhythmUnit, string])
  const rhythmCount = count === null ? null : Number(count)
  // Decision 89: stage 1 enters nothing (no field, stored "selbst anlegen"); stage 2 only enters automatically or on
  // ticking for an item with a term
  const stage = useMe().data?.istStage ?? 4
  const mode: EntryMode = stage === 1 ? 'MANUAL' : entryMode
  const modes = ENTRY_MODES.filter((m) => unit !== null || m.value !== 'AUTO')
  const rare = unit === 'MONTH' && rhythmCount !== null && rhythmCount > 1
  // R52: how a rare expense sets its monthly share aside: 'IN_APP', 'NONE' or 'ACCOUNT:<id>'
  const initialReserve =
    item?.reserveMode === 'ACCOUNT' && item.reserveAccountId != null
      ? `ACCOUNT:${item.reserveAccountId}`
      : (item?.reserveMode ?? 'IN_APP')
  const [reserve, setReserve] = useState(initialReserve)
  const withReserve = kind === 'expense' && rare
  const shareText = formatEuro((parseAmountInput(amount) ?? 0) / (rhythmCount ?? 1))
  const itemAccount = bankAccounts.find((a) => String(a.id) === accountId) ?? bankAccounts.find((a) => a.defaultAccount)
  const savingAccounts = bankAccounts.filter((a) => !a.archived && a.role !== undefined && a.role !== 'EVERYDAY')
  // The money never goes to the account it comes from
  const sourceId = String(itemAccount?.id ?? '')
  const targets = savingAccounts.filter((a) => String(a.id) !== sourceId)
  const wantedTarget = chosenTarget ?? String(suggestedTarget() ?? '')
  const targetId = wantedTarget === sourceId ? '' : wantedTarget

  // R98: a Sparrate that is not invested may name a goal on the account it goes to
  const goalChoices =
    kind === 'saving' && targets.find((a) => String(a.id) === targetId)?.role !== 'DEPOT'
      ? goals.filter((g) => String(g.accountId ?? '') === targetId)
      : []
  const goal = goalChoices.find((g) => String(g.id) === goalId)

  // 27f2: an automatic item enters its past terms from "Gilt ab" on; the dialog says how many before saving. P14:
  // another day or rhythm may apply only from a later month, which the backend decides and the dialog says. Only
  // asked when the dates change compared with the saved item. The count does not depend on the name, so typing the
  // name sends no request and the hint does not flicker (#126).
  const datesChanged =
    !item || validFrom !== item.validFrom || anchorDate() !== item.anchorDate || rhythm !== initialRhythm
  const datesComplete =
    /^\d{4}-\d{2}$/.test(validFrom) && (unit === null || (unit === 'WEEK' ? firstDate !== '' : Number(day) >= 1 && (!rare || dueMonth !== null)))
  const pastQuery =
    datesChanged && datesComplete && (item || (mode === 'AUTO' && unit !== null))
      ? {
          name: 'Posten',
          amount: -1,
          rhythmUnit: unit,
          rhythmCount,
          anchorDate: anchorDate(),
          entryMode: mode,
          workdaysOnly,
          validFrom,
        }
      : null
  const { data: preview, error: refused } = usePastTerms(pastQuery, item?.id)
  // P14: a change the backend would refuse says why here already, not a month from which it does not apply
  const refusal = refused instanceof ApiError ? refused.problem.errors?.find((e) => e.field === 'validFrom')?.message : undefined
  const pastTerms = preview?.count ?? 0
  const appliesFrom = (pastQuery && preview?.validFrom) || validFrom
  // The preview of the values before stays while new ones load; it never lies before "Gilt ab"
  const postponed = appliesFrom > validFrom

  /** Decision 144: "Auf Konto" until the user chooses it. */
  function suggestedTarget(): number | undefined {
    const savings = targets.filter((a) => a.role === 'SAVINGS')
    const depots = targets.filter((a) => a.role === 'DEPOT')
    if (item?.group === 'SAVING') {
      // A saved Sparrate shows what is saved. Only when its savings account or depot stops being the source, that
      // account was meant as the target
      return itemAccount?.role === 'EVERYDAY' ? [...savings, ...depots].find((a) => a.id === item.accountId)?.id : undefined
    }
    if (preset?.depot && depots.length > 0) {
      return depots[0].id
    }
    return (savings[0] ?? (depots.length === 1 ? depots[0] : undefined))?.id
  }

  function chooseRhythm(next: string) {
    setRhythm(next)
    // Without a date nothing is entered automatically
    if (next === NONE && entryMode === 'AUTO') {
      setEntryMode('MANUAL')
    } else if (rhythm === NONE && next !== NONE && entryMode === 'MANUAL' && kind !== 'expense') {
      setEntryMode(defaultMode(next))
    }
  }

  function chooseKind(next: Kind) {
    setKind(next)
    if (!item) {
      setEntryMode(defaultMode(rhythm))
    }
  }

  function anchorDate(): string | null {
    if (unit === null || (rare && dueMonth === null)) {
      return null
    }
    if (unit === 'WEEK') {
      return firstDate
    }
    // The same day and rhythm keep their terms; only an earlier "Gilt ab" needs an earlier first term
    const sameTerms =
      anchor !== null && rhythm === initialRhythm && Number(day) === anchor.day && (!rare || dueMonth === anchor.month)
    if (item && sameTerms && validFrom >= item.validFrom) {
      return item.anchorDate
    }
    return anchorFromDay(validFrom, Number(day), rare ? dueMonth : null, rhythmCount ?? 1)
  }

  function validate(): Errors {
    const found: Errors = {}
    const parsed = parseAmountInput(amount)
    if (name.trim() === '') {
      found.name = 'Der Name ist Pflicht.'
    }
    if (amount.trim() === '') {
      found.amount = 'Der Betrag ist Pflicht.'
    } else if (parsed === null || parsed <= 0) {
      found.amount = 'Bitte einen Betrag größer als 0 wie 12,50 eingeben.'
    }
    if (kind !== 'saving' && categoryId === '') {
      found.categoryId = 'Die Kategorie ist Pflicht.'
    }
    if (unit === 'MONTH') {
      const d = Number(day)
      if (!Number.isInteger(d) || d < 1 || d > 31) {
        found.day = 'Bitte einen Tag von 1 bis 31 eingeben.'
      }
    }
    if (rare && dueMonth === null) {
      found.dueMonth = 'Bitte den Monat wählen.'
    }
    if (unit === 'WEEK' && firstDate === '') {
      found.anchorDate = 'Das Datum ist Pflicht.'
    }
    if (!/^\d{4}-\d{2}$/.test(validFrom)) {
      found.validFrom = '„Gilt ab“ ist Pflicht.'
    }
    return found
  }

  function input(): PlannedItemInput {
    const parsed = parseAmountInput(amount) ?? 0
    return {
      name: name.trim(),
      amount: kind === 'income' ? parsed : -parsed,
      saving: kind === 'saving',
      categoryId: kind === 'saving' && categoryId === '' ? null : Number(categoryId),
      ...(accountId === '' ? {} : { accountId: Number(accountId) }),
      rhythmUnit: unit,
      rhythmCount,
      anchorDate: anchorDate(),
      entryMode: mode,
      workdaysOnly: unit !== null && workdaysOnly,
      validFrom,
      savingGoalId: goal?.id ?? null,
      targetAccountId: kind === 'saving' && targetId !== '' ? Number(targetId) : null,
    }
  }

  async function run<T>(action: () => Promise<T>, message: ToastMessage | ((result: T) => ToastMessage)) {
    setGeneralError(null)
    setSubmitting(true)
    try {
      const result = await action()
      onDone(typeof message === 'function' ? message(result) : message)
    } catch (error) {
      if (error instanceof ApiError && error.problem.errors?.length) {
        const found = error.problem.errors.map((e) => ({ field: SERVER_FIELDS[e.field] ?? e.field, message: e.message }))
        setErrors(Object.fromEntries(found.map((e) => [e.field, e.message])))
        // One of a field without a place for errors, e.g. the saving goal
        setGeneralError(found.find((e) => !FIELDS.some((field) => field === e.field))?.message ?? null)
      } else {
        setGeneralError(error instanceof Error ? error.message : 'Speichern fehlgeschlagen.')
      }
      setSubmitting(false)
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitting) {
      return
    }
    const found = validate()
    setErrors(found)
    setGeneralError(null)
    if (Object.keys(found).length > 0) {
      return
    }
    // R52: the reserve is saved after the item, for all its versions
    const saveReserve = async (saved: { id: number }) => {
      if (withReserve && (reserve !== initialReserve || !item)) {
        const [mode, account] = reserve.split(':')
        await linkReserve.mutateAsync({
          itemId: saved.id,
          accountId: account ? Number(account) : null,
          mode: mode as ReserveMode,
        })
      }
    }
    if (item) {
      void run(
        async () => {
          const saved = await update.mutateAsync({ id: item.id, input: input() })
          await saveReserve(saved)
          return { saved, kept: await keptBooking(item, saved, validFrom) }
        },
        ({ saved, kept }) =>
          kept ??
          (saved.validFrom === item.validFrom ? 'Posten gespeichert.' : `Änderung gilt ab ${formatMonth(saved.validFrom)}.`),
      )
    } else {
      void run(() => create.mutateAsync(input()).then(saveReserve), 'Posten angelegt.')
    }
  }

  const title = item ? 'Posten bearbeiten' : 'Neuer Posten'

  return (
    <Dialog title={title} onClose={onClose}>
      <form ref={form} className="booking-form item-form" noValidate onSubmit={handleSubmit}>
        <Segmented label="Art" options={KINDS} value={kind} onChange={chooseKind} className="booking-kind" />

        <label className="field">
          Name
          <input
            value={name}
            maxLength={100}
            placeholder={kind === 'income' ? 'z. B. Gehalt' : kind === 'saving' ? 'z. B. Sparen' : 'z. B. Miete'}
            onChange={(e) => setName(e.target.value)}
            aria-invalid={errors.name ? true : undefined}
          />
          <ErrorMessage>{errors.name}</ErrorMessage>
        </label>

        <div className="field-row">
          <label className="field">
            Wie oft
            <select value={rhythm} onChange={(e) => chooseRhythm(e.target.value)}>
              {RHYTHM_PRESETS.map((p) => (
                <option key={`${p.unit}:${p.count}`} value={`${p.unit}:${p.count}`}>
                  {p.label}
                </option>
              ))}
              {/* A version saved with another count keeps it */}
              {unit !== null && !RHYTHM_PRESETS.some((p) => `${p.unit}:${p.count}` === rhythm) && (
                <option value={rhythm}>
                  alle {count} {unit === 'WEEK' ? 'Wochen' : 'Monate'}
                </option>
              )}
              <option value={NONE}>ohne festen Termin</option>
            </select>
            <ErrorMessage>{errors.rhythm}</ErrorMessage>
          </label>
          <label className="field">
            {unit === null ? 'Betrag im Monat' : 'Betrag pro Zahlung'}
            <input
              inputMode="decimal"
              placeholder="0,00"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              aria-invalid={errors.amount ? true : undefined}
            />
            <ErrorMessage>{errors.amount}</ErrorMessage>
          </label>
        </div>

        {unit === 'MONTH' && (
          <div className="field-row">
            {rare && (
              <label className="field">
                Fällig im
                <select
                  value={dueMonth ?? ''}
                  onChange={(e) => setDueMonth(Number(e.target.value))}
                  aria-invalid={errors.dueMonth && dueMonth === null ? true : undefined}
                >
                  {dueMonth === null && <option value="">Monat wählen …</option>}
                  {MONTH_NAMES.map((label, index) => (
                    <option key={label} value={index + 1}>
                      {label}
                    </option>
                  ))}
                </select>
                {errors.dueMonth && dueMonth === null && <span className="error">{errors.dueMonth}</span>}
              </label>
            )}
            {/* Field test after 0.3.0: "Am Tag" alone was not understood; the field reads as a sentence now */}
            <label className="field">
              {rare ? 'Am Tag' : 'Zahltag'}
              <span className="day-sentence">
                {!rare && <span aria-hidden="true">am</span>}
                <input
                  className="day-input"
                  inputMode="numeric"
                  maxLength={2}
                  aria-label="Tag im Monat"
                  value={day}
                  onChange={(e) => setDay(e.target.value)}
                  aria-invalid={errors.day ? true : undefined}
                />
                <span aria-hidden="true">{rare ? '.' : '. des Monats'}</span>
              </span>
              <ErrorMessage>{errors.day}</ErrorMessage>
            </label>
          </div>
        )}
        {unit === 'WEEK' && (
          <label className="field">
            Erster Termin
            <input
              type="date"
              value={firstDate}
              onChange={(e) => setFirstDate(e.target.value)}
              aria-invalid={errors.anchorDate ? true : undefined}
            />
            <ErrorMessage>{errors.anchorDate}</ErrorMessage>
          </label>
        )}
        {/* Next to the date that causes it, also in view on a phone */}
        {pastQuery && pastTerms > 0 && (
          <p className="hint">
            {preview?.first != null && preview.last != null && pastTerms > 1
              ? `Die App trägt gleich ${pastTerms} Transaktionen vom ${formatDate(preview.first)} bis ${formatDate(preview.last)} ein, sofern sie noch nicht da sind.`
              : `Die App trägt gleich eine Transaktion${preview?.first ? ` zum ${formatDate(preview.first)}` : ''} ein, sofern noch keine passende da ist.`}
          </p>
        )}
        {item && item.rhythmUnit !== null && (item.rhythmUnit === 'WEEK' || (item.rhythmCount ?? 1) > 1) && (
          <p className="hint">Monatsanteil: {formatEuro(item.monthlyShare)} (gespeicherter Stand)</p>
        )}

        {withReserve && (
          <label className="field">
            Jeden Monat {shareText} einplanen?
            <select value={reserve} onChange={(e) => setReserve(e.target.value)}>
              <option value="IN_APP">Ja, das Geld bleibt auf dem {itemAccount?.name ?? 'Konto'}</option>
              {savingAccounts.map((a) => (
                <option key={a.id} value={`ACCOUNT:${a.id}`}>
                  Ja, ich überweise es aufs {a.name}
                </option>
              ))}
              <option value="NONE">Nein, ich zahle es auf einmal</option>
            </select>
          </label>
        )}

        <div className="field">
          <span id="item-category-label">Kategorie{kind === 'saving' ? ' (optional)' : ''}</span>
          <CategoryPicker
            labelledBy="item-category-label"
            value={categoryId}
            onChange={setCategoryId}
            categories={categories}
            placeholder={kind === 'saving' ? 'ohne Kategorie' : 'Kategorie wählen …'}
            invalid={errors.categoryId !== undefined}
          />
          <ErrorMessage>{errors.categoryId}</ErrorMessage>
        </div>

        {bankAccounts.length > 0 && (
          <div className="field-row">
            <div className="field">
              <span id="item-account-label">{kind === 'saving' ? 'Von Konto' : 'Konto'}</span>
              <AccountSelect labelledBy="item-account-label" value={accountId} onChange={setAccountId} />
            </div>
            {kind === 'saving' && (
              <div className="field">
                <span id="item-target-label">Auf Konto</span>
                <AccountSelect
                  labelledBy="item-target-label"
                  value={targetId}
                  onChange={setChosenTarget}
                  empty="nicht in der App"
                  exclude={sourceId}
                  roles={['SAVINGS', 'DEPOT']}
                />
              </div>
            )}
          </div>
        )}
        {goalChoices.length > 0 && (
          <label className="field">
            Sparziel (optional)
            <select value={goal ? goalId : ''} onChange={(e) => setGoalId(e.target.value)}>
              <option value="">Ohne</option>
              {goalChoices.map((g) => (
                <option key={g.id} value={g.id}>
                  {g.name}
                </option>
              ))}
            </select>
          </label>
        )}

        <div className="field-row">
          {stage !== 1 && (
            <label className="field">
              Transaktion eintragen
              <select value={mode} onChange={(e) => setEntryMode(e.target.value as EntryMode)}>
                {modes.map((m) => (
                  <option key={m.value} value={m.value}>
                    {m.label}
                  </option>
                ))}
              </select>
              {/* Decision 89 (review 23.11.2026): stage 2 counts a missing payment as variable spending */}
              {stage === 2 && unit !== null && mode === 'MANUAL' && (
                <span className="field-note">Wird keine Zahlung selbst eingetragen, werden die variablen Kosten evtl. verfälscht.</span>
              )}
            </label>
          )}
          <label className="field">
            Gilt ab
            <input
              type="month"
              value={validFrom}
              onChange={(e) => setValidFrom(e.target.value)}
              aria-invalid={errors.validFrom ? true : undefined}
            />
            <ErrorMessage>{errors.validFrom}</ErrorMessage>
          </label>
        </div>
        {unit !== null && (
          <label className="check-field">
            <input type="checkbox" checked={workdaysOnly} onChange={(e) => setWorkdaysOnly(e.target.checked)} />
            Nur an Werktagen (am Wochenende oder Feiertag am nächsten Werktag)
          </label>
        )}
        {pastQuery && refusal && <p className="hint">{refusal}</p>}
        {item && !refusal && appliesFrom !== item.validFrom && (
          <p className="hint">
            {postponed
              ? `${formatMonth(shiftMonth(appliesFrom, -1))} hat schon einen erledigten Termin. Die Änderung gilt ab ${formatMonth(appliesFrom)}.`
              : `Die Änderung gilt ab ${formatMonth(appliesFrom)}; bis ${formatMonth(shiftMonth(appliesFrom, -1))} bleibt der bisherige Stand.`}
          </p>
        )}


        {confirmingDelete && item ? (
          <div className="dialog-actions confirm" role="group" aria-label="Löschen bestätigen">
            <ErrorMessage>{generalError}</ErrorMessage>
            <span>Ab {formatMonth(validFrom)} beenden oder den Posten ganz löschen? Buchungen bleiben.</span>
            <div className="dialog-buttons">
              <button type="button" onClick={() => setConfirmingDelete(false)} disabled={submitting}>
                Zurück
              </button>
              <button
                type="button"
                onClick={() =>
                  void run(() => remove.mutateAsync({ id: item.id, from: validFrom }), `Posten endet vor ${formatMonth(validFrom)}.`)
                }
                disabled={submitting}
              >
                Ab {formatMonth(validFrom)} beenden
              </button>
              <button
                type="button"
                className="danger"
                onClick={() => void run(() => remove.mutateAsync({ id: item.id }), 'Posten gelöscht.')}
                disabled={submitting}
              >
                Ganz löschen
              </button>
            </div>
          </div>
        ) : (
          <div className="dialog-actions">
            <ErrorMessage>{generalError}</ErrorMessage>
            <div>
              {item && (
                <button type="button" className="danger" onClick={() => setConfirmingDelete(true)} disabled={submitting}>
                  Löschen
                </button>
              )}
            </div>
            <div className="dialog-buttons">
              <button type="button" onClick={onClose}>
                Abbrechen
              </button>
              <button type="submit" disabled={submitting}>
                Speichern
              </button>
            </div>
          </div>
        )}
      </form>
    </Dialog>
  )
}
