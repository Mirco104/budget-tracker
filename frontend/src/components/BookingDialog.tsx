import { useShowsCategories } from '../useShowsCategories'
import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../api/bankAccounts'
import { ApiError } from '../api/client'
import { AccountSelect } from './AccountSelect'
import { CategoryPicker } from './CategoryPicker'
import { usePotChoices } from '../api/pots'
import { useBookingSuggestion } from '../api/suggestions'
import { useDashboard } from '../api/dashboard'
import { useBookingEffect, useCreateTransaction, useDeleteTransaction, useTransactions, useUpdateTransaction } from '../api/transactions'
import type { Category, TermRef, Transaction, TransactionInput, TransferCounterpart } from '../api/types'
import { formatDate, formatEuro, formatIban, formatSigned, parseAmountInput, shiftMonth } from '../format'
import { useTermMatch, useTerms, type TermProbe } from '../api/terms'
import { paymentEffect } from '../goalRate'
import { goalValue, potInput, reserveValue, termValue } from './potValue'
import { CategoryIcon } from './ui/CategoryIcon'
import { Dialog } from './ui/Dialog'
import { ErrorMessage } from './ui/ErrorMessage'
import { useErrorInView } from './ui/useErrorInView'
import { AssetLink } from './wealth/AssetLink'
import { useDebounced } from '../useDebounced'
import { Segmented } from './ui/Segmented'

// R47: what a booking is; the category says what it is for
type Kind = 'expense' | 'income' | 'transfer'
type Side = 'available' | 'setAside' | 'outside'
const FIELDS = ['amount', 'description', 'date', 'categoryId', 'accountId', 'targetAccountId'] as const
type Field = (typeof FIELDS)[number]
type Errors = Partial<Record<Field, string>>

interface Props {
  categories: Category[]
  /** The entry to edit, or null for a new booking. */
  entry: Transaction | null
  /** Date of a new booking; the last used categories come from the entries of its month (US27). */
  defaultDate: string
  onClose: () => void
  /** Called after saving or deleting, with the confirmation to show. */
  onDone: (message: string) => void
  /**
   * P7: a new booking that fulfils this term ("Anderer Betrag oder anderes Datum"), prefilled with its values; the
   * booking is linked to the term when it is saved. With a target account (R69) it is the transfer there that counts as Sparen.
   */
  term?: (TermRef & { name: string; amount: number; categoryId: number | null; accountId: number; targetAccountId?: number | null }) | null
  /** Ticket #238: opens another booking in this dialog, e.g. the counterpart of a transfer. */
  onOpen?: (id: number) => void
}

// E31: the direction of a transfer that counts as Sparen
const DIRECTIONS: { value: 'saving' | 'withdrawal'; label: string }[] = [
  { value: 'saving', label: 'Sparen' },
  { value: 'withdrawal', label: 'Entsparen' },
]

const KINDS: { value: Kind; label: string }[] = [
  { value: 'expense', label: 'Ausgabe' },
  { value: 'income', label: 'Einnahme' },
  { value: 'transfer', label: 'Umbuchung' },
]

// A term link that fails is shown at the date (P5)
const SERVER_FIELDS: Record<string, Field> = { replaces: 'date' }

const QUICK_PICKS = 4

/** The value of "Geplante Sparrate" for a transfer that is none. */
const NONE_TERM = 'none'
/** Ticket #234: the value of "Von Konto" for money that comes from an account not kept in the app. */
const OUTSIDE = 'outside'

function toAmountText(amount: number): string {
  return Math.abs(amount).toFixed(2).replace('.', ',')
}

/** The categories last used with the sign, newest first, without archived ones and transfers (display only). */
// Ticket #238: "Tagesgeld · 05.10.2026 · +200,00 €"
function counterpartText(counterpart: TransferCounterpart): string {
  return `${counterpart.accountName} · ${formatDate(counterpart.date)} · ${formatSigned(counterpart.amount)}`
}

function lastUsed(recent: Transaction[], categories: Category[], kind: Kind): Category[] {
  const result: Category[] = []
  const sorted = [...recent].sort((a, b) => b.date.localeCompare(a.date))
  for (const entry of sorted) {
    if (entry.transfer || (entry.amount < 0) !== (kind !== 'income') || result.some((c) => c.id === entry.categoryId)) {
      continue
    }
    const category = categories.find((c) => c.id === entry.categoryId && !c.archived)
    if (category) {
      result.push(category)
    }
    if (result.length === QUICK_PICKS) {
      break
    }
  }
  return result
}

/**
 * Booking dialog (US27): Ausgabe / Einnahme, a large amount, description, category with the last used ones, date and
 * account. Only real bookings (P1); regular payments are planned items on the planning page (section 19.6). Delete is
 * in the dialog and asks once more.
 */
export function BookingDialog({ categories: loaded, entry, defaultDate, onClose, onDone, term = null, onOpen }: Props) {
  // R35: below stage 4 a booking gets no category, only its kind
  const withCategories = useShowsCategories()
  // Already loaded on the transactions page; the overview loads it when the dialog opens
  const recent = useTransactions(defaultDate.slice(0, 7)).data ?? []
  const createTransaction = useCreateTransaction()
  const updateTransaction = useUpdateTransaction()
  const deleteTransaction = useDeleteTransaction()
  const bankAccounts = useBankAccounts().data ?? []
  // A category created here, until the categories of the page contain it (for the quick chips)
  const [created, setCreated] = useState<Category[]>([])
  const categories = [...loaded, ...created.filter((c) => !loaded.some((l) => l.id === c.id))]

  // The amount is entered positive; the switch sets the sign (R11).
  const initialAmount = entry?.amount ?? term?.amount
  const termTarget = !entry && term?.targetAccountId != null ? String(term.targetAccountId) : ''
  const [kind, setKind] = useState<Kind>(
    entry?.transfer || termTarget !== '' ? 'transfer' : initialAmount !== undefined && initialAmount > 0 ? 'income' : 'expense',
  )
  const [amount, setAmount] = useState(initialAmount !== undefined ? toAmountText(initialAmount) : '')
  const [description, setDescription] = useState(entry?.description ?? term?.name ?? '')
  // R47: the category of an expense or income, R50: of a transfer that counts as Sparen
  const [categoryId, setCategoryId] = useState(
    entry ? (entry.categoryId != null ? String(entry.categoryId) : '') : term?.categoryId ? String(term.categoryId) : '',
  )
  // Decision E43: "Geplante Sparrate", "<item id>|<term date>" or NONE_TERM; null until the user chooses
  const [chosenSavingTerm, setSavingTerm] = useState<string | null>(
    term && termTarget !== '' ? `${term.itemId}|${term.date}` : null,
  )
  // R91: "Für", a value of potValue; null until the user chooses
  const [chosenFor, setFor] = useState<string | null>(null)
  // R49: the tick, null until the user sets it (then the accounts decide)
  const [chosenSaving, setSaving] = useState<boolean | null>(
    entry?.transfer ? entry.savingAmount != null : termTarget !== '' ? true : null,
  )
  // E31: Sparen or Entsparen, null until the user chooses (then the accounts decide)
  const [chosenWithdrawal, setWithdrawal] = useState<boolean | null>(
    entry?.savingAmount != null ? entry.savingAmount < 0 : null,
  )
  // '' is the default account (R26)
  const [accountId, setAccountId] = useState(entry ? String(entry.accountId) : term ? String(term.accountId) : '')
  const [date, setDate] = useState(entry?.date ?? defaultDate)
  // R90: "Bezahlt aus", a value of potValue; null until the user chooses (then what the entry has, or the term a new
  // expense fulfils, P5)
  const [chosenPay, setPay] = useState<string | null>(term && !entry ? termValue(term.itemId, term.date) : null)
  // 27f3: the target account of a new transfer; '' = not in the app (only one booking)
  const [targetAccountId, setTargetAccountId] = useState(termTarget)
  const [errors, setErrors] = useState<Errors>({})
  const form = useErrorInView(errors)
  const [generalError, setGeneralError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [confirmingDelete, setConfirmingDelete] = useState(false)

  const quick = lastUsed(recent, categories, kind)
  const transfer = kind === 'transfer'
  // US32: the suggestion for the description, asked for once typing pauses
  const asked = useDebounced(description.trim(), 300)
  const suggestion = useBookingSuggestion(asked, kind === 'income', !transfer && categoryId === '' && asked.length >= 2)
  // US32, decision 46: the suggestion is never preset; it is offered as a button while no category is chosen
  const suggestedId = suggestion.data?.categoryId
  const suggested =
    categoryId === '' && suggestedId != null ? categories.find((c) => c.id === suggestedId && !c.archived) : undefined

  function chooseKind(value: Kind) {
    setKind(value)
    // Ticket #234: only a transfer may come from outside the app
    if (value !== 'transfer' && accountId === OUTSIDE) {
      setAccountId('')
    }
    // R50: a transfer keeps a category only as Sparen, so a switch starts the field again
    if ((value === 'transfer') !== transfer) {
      setCategoryId('')
    }
  }

  // The field shows once the accounts are loaded, so a second account can be created here (08.11.2026)
  const defaultAccount = bankAccounts.find((a) => a.defaultAccount)
  const sourceAccount = accountId === '' ? String(defaultAccount?.id ?? '') : accountId
  // 27f3, ticket #234: a new transfer names both sides; its direction follows from them. From outside the app it is
  // only the incoming booking on the target, which then is an own account.
  const newTransfer = transfer && !entry
  const fromOutside = newTransfer && accountId === OUTSIDE
  const targetAccount = targetAccountId === '' ? String(defaultAccount?.id ?? '') : targetAccountId
  // The sign shown at the amount: a transfer is an outflow from "Von", an edited one keeps its side
  const shownKind: 'expense' | 'income' = transfer
    ? newTransfer
      ? fromOutside
        ? 'income'
        : 'expense'
      : (entry?.amount ?? -1) > 0
        ? 'income'
        : 'expense'
    : kind

  // The two accounts of the transfer as ids ('' outside the app); an edited one takes the other side from its counterpart
  const fromId = newTransfer
    ? fromOutside
      ? ''
      : sourceAccount
    : (entry?.amount ?? 0) < 0
      ? String(entry?.accountId ?? '')
      : String(entry?.counterpart?.accountId ?? '')
  const toId = newTransfer
    ? fromOutside
      ? targetAccount
      : targetAccountId
    : (entry?.amount ?? 0) < 0
      ? String(entry?.counterpart?.accountId ?? '')
      : String(entry?.accountId ?? '')

  // R49: money on a savings or depot account is set aside, on an everyday account available. The rule lives in the
  // backend (SavingFlow); the dialog only preselects the tick with it (E27).
  function side(id: string): Side {
    const account = bankAccounts.find((a) => String(a.id) === id)
    if (!account) {
      return 'outside'
    }
    return (account.role ?? 'EVERYDAY') === 'EVERYDAY' ? 'available' : 'setAside'
  }
  const fromSide = side(fromId)
  const toSide = side(toId)
  const typedAmount = parseAmountInput(amount)
  const preselected =
    (fromSide === 'available' && toSide === 'setAside') || (fromSide === 'setAside' && toSide === 'available')
  const saving = transfer && (chosenSaving ?? preselected)
  // E31: Entsparen when the money goes to available money and does not come from it
  const withdrawal = chosenWithdrawal ?? (toSide === 'available' && fromSide !== 'available')
  function chooseSource(value: string) {
    setAccountId(value)
    // The target may not be the source
    const source = value === '' ? String(defaultAccount?.id ?? '') : value
    if (value === OUTSIDE && targetAccountId === '') {
      // From outside the target must be an own account: the default account until another is chosen
      setTargetAccountId(String(defaultAccount?.id ?? ''))
    } else if (source === targetAccountId) {
      setTargetAccountId('')
    }
  }
  // The terms in the month of the date and the month before, for the saving rates and the term an entry fulfils
  const termMonth = date.slice(0, 7)
  const termsFrom = `${shiftMonth(termMonth, -1)}-01`
  const termsTo = `${termMonth}-${String(new Date(Number(termMonth.slice(0, 4)), Number(termMonth.slice(5, 7)), 0).getDate()).padStart(2, '0')}`
  // The list goes by due date, so one of the last weekend is due in the first days of the next month
  const allTerms = (useTerms(termsFrom, `${shiftMonth(termMonth, 1)}-07`).data ?? []).filter((t) => t.date >= termsFrom && t.date <= termsTo)
  // Decision E43: the open terms of saving items, for a transfer that counts as Sparen ("Geplante Sparrate")
  const ownIds = [entry?.id, entry?.transferPeerId].filter((id): id is number => id != null)
  const savingTerms = allTerms.filter(
    (t) =>
      t.group === 'SAVING' &&
      (t.open || (t.transactionId != null && ownIds.includes(t.transactionId))),
  )
  const linkedSaving = savingTerms.find((t) => t.transactionId != null && ownIds.includes(t.transactionId))
  const savingTerm = chosenSavingTerm ?? (linkedSaving ? `${linkedSaving.itemId}|${linkedSaving.date}` : NONE_TERM)
  const fulfilled = entry ? allTerms.find((t) => t.transactionId === entry.id && t.group !== 'SAVING') : undefined
  // R90: a new expense preselects the term the backend finds for its values (P5); debounced as text, so an object
  // of every render does not restart the timer
  const probeText = useDebounced(
    !entry && !term && kind === 'expense' && typedAmount !== null && typedAmount > 0
      ? JSON.stringify({
          date,
          amount: -typedAmount,
          description: description.trim(),
          categoryId: categoryId === '' ? null : Number(categoryId),
        })
      : '',
    400,
  )
  const match = useTermMatch(probeText === '' ? null : (JSON.parse(probeText) as TermProbe)).data ?? null
  const matchValue = match && probeText !== '' ? termValue(match.itemId, match.date) : ''

  // R90, R91: what the booking can be paid from or be for
  // Not while saving: a deleted booking has no choices any more
  const choices = usePotChoices(date, entry?.id ?? null, !submitting).data ?? { terms: [], reserves: [], goals: [] }
  const storedPot =
    entry?.savingGoalId != null
      ? goalValue(entry.savingGoalId)
      : fulfilled
        ? termValue(fulfilled.itemId, fulfilled.date)
        : entry?.reserveItemKey
          ? reserveValue(entry.reserveItemKey)
          : ''
  const paid = chosenPay ?? (entry ? (entry.transfer ? '' : storedPot) : matchValue)
  const termChoices = choices.terms.map((t) => ({
    value: termValue(t.itemId, t.date),
    label: `${t.name} · fällig ${formatDate(t.date)} · ${formatEuro(Math.abs(t.amount))}${t.reserve === null ? '' : ` · Rücklage ${formatEuro(t.reserve)}`}`,
    name: t.name,
    available: t.reserve,
  }))
  // The term of the dialog, the one found or the one of the entry, when the choices of the day do not have it
  for (const t of [term, match, fulfilled]) {
    const value = t ? termValue(t.itemId, t.date) : ''
    if (t && value === paid && !termChoices.some((c) => c.value === value)) {
      termChoices.push({ value, label: `${t.name} · fällig ${formatDate(t.date)} · ${formatEuro(Math.abs(t.amount))}`, name: t.name, available: null })
    }
  }
  // A reserve whose payment is open stands with it
  const openKeys = new Set(choices.terms.map((t) => t.itemKey))
  const potChoice = (value: string, { name, available }: { name: string; available: number }) => ({
    value,
    label: `${name} · ${formatEuro(available)}`,
    name,
    available: available as number | null,
  })
  const reserveChoices = choices.reserves.map((r) => ({ ...potChoice(reserveValue(r.itemKey), r), hidden: openKeys.has(r.itemKey) }))
  const goalChoices = choices.goals.map((g) => potChoice(goalValue(g.id), g))
  const payReserves = reserveChoices.filter((c) => c.value === paid || (!c.hidden && (c.available ?? 0) > 0))
  const payGoals = goalChoices.filter((c) => c.value === paid || (c.available ?? 0) > 0)
  const payer = [...termChoices, ...reserveChoices, ...goalChoices].find((c) => c.value === paid)
  const effect = payer && payer.available !== null && typedAmount !== null && typedAmount > 0 ? paymentEffect(typedAmount, payer.available) : null

  // R91: a chosen Sparrate brings its goal, or none; else a reserve is suggested when the account and its monthly rate fit
  const rate = saving && !withdrawal ? allTerms.find((t) => `${t.itemId}|${t.date}` === savingTerm) : undefined
  const suggestedReserve =
    newTransfer && !withdrawal ? choices.reserves.find((r) => String(r.accountId) === toId && r.monthly === typedAmount) : undefined
  const purpose = rate
    ? rate.savingGoalId != null
      ? goalValue(rate.savingGoalId)
      : ''
    : (chosenFor ?? (entry?.transfer ? storedPot : suggestedReserve ? reserveValue(suggestedReserve.itemKey) : ''))

  function validate(): Errors {
    const found: Errors = {}
    const parsed = parseAmountInput(amount)
    if (amount.trim() === '') {
      found.amount = 'Der Betrag ist Pflicht.'
    } else if (parsed === null) {
      found.amount = 'Bitte einen Betrag wie 12,50 eingeben (höchstens 2 Nachkommastellen).'
    } else if (parsed <= 0) {
      found.amount = 'Der Betrag muss größer als 0 sein.'
    }
    if (description.trim() === '') {
      found.description = 'Die Beschreibung ist Pflicht.'
    } else if (description.length > 100) {
      found.description = 'Die Beschreibung darf höchstens 100 Zeichen lang sein.'
    }
    if (date === '') {
      found.date = 'Das Datum ist Pflicht.'
    }
    // R37: a booking may be without a category
    return found
  }

  /** What is saved; the description only for asking what it would do is not needed yet. */
  function input(): TransactionInput {
    const parsed = typedAmount ?? 0
    const common = {
      amount: shownKind === 'expense' ? -parsed : parsed,
      description: description.trim(),
      ...(fromOutside
        ? { accountId: Number(targetAccount) }
        : accountId === '' ? {} : { accountId: Number(accountId) }),
    }
    // R90: untouched, an entry that fulfils a term keeps it; "Budget des Monats" takes it out of its reserve
    const payment =
      kind !== 'expense' || (entry !== null && chosenPay === null && fulfilled && entry.savingGoalId == null)
        ? {}
        : paid === '' && chosenPay !== null
          ? { noReserve: true }
          : potInput(paid)
    const target = !entry && !fromOutside && targetAccountId !== '' ? { targetAccountId: Number(targetAccountId) } : {}
    return transfer
      ? {
          ...common,
          date,
          transfer: true,
          ...(saving ? { saving: true, withdrawal } : {}),
          ...(saving && !withdrawal && chosenSavingTerm !== null
            ? chosenSavingTerm === NONE_TERM
              ? { noReserve: true }
              : { replaces: { itemId: Number(chosenSavingTerm.split('|')[0]), date: chosenSavingTerm.split('|')[1] } }
            : {}),
          ...(saving && withCategories && categoryId !== '' ? { categoryId: Number(categoryId) } : {}),
          ...(saving ? potInput(purpose) : {}),
          ...target,
        }
      : { ...common, ...(categoryId !== '' ? { categoryId: Number(categoryId) } : {}), date, ...payment }
  }

  // R102: what the booking would take from the saving goals of its account, asked once typing pauses
  const probe = useDebounced(
    shownKind === 'expense' && typedAmount !== null && typedAmount > 0 && date !== ''
      ? JSON.stringify({ ...input(), description: 'Buchung' })
      : '',
    400,
  )
  const smaller =
    useBookingEffect(entry?.id ?? null, probe === '' || submitting ? null : (JSON.parse(probe) as TransactionInput)).data ?? []

  // What a new expense leaves of its budget, as on the Übersicht
  const budgetOf = categories.find((c) => String(c.id) === categoryId)
  const budgetLine = useDashboard(termMonth).data?.categories.find((c) => c.id === (budgetOf?.parentId ?? budgetOf?.id))
  const budgetLeft =
    !entry && kind === 'expense' && paid === '' && budgetLine?.difference != null && typedAmount !== null && typedAmount > 0
      ? (Math.round(budgetLine.difference * 100) - Math.round(typedAmount * 100)) / 100
      : null

  function save(): Promise<unknown> {
    if (entry?.id != null) {
      return updateTransaction.mutateAsync({ id: entry.id, input: input() })
    }
    return createTransaction.mutateAsync(input())
  }

  async function run(action: () => Promise<unknown>, message: string) {
    setGeneralError(null)
    setSubmitting(true)
    try {
      await action()
      onDone(message)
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
    void run(save, entry ? 'Änderung gespeichert.' : 'Buchung gespeichert.')
  }

  function handleDelete() {
    if (entry?.id != null) {
      const id = entry.id
      void run(() => deleteTransaction.mutateAsync(id), 'Buchung gelöscht.')
    }
  }

  const title = entry ? 'Buchung bearbeiten' : term ? 'Als Buchung eintragen' : 'Neue Buchung'

  // R90: the budget of the month, a planned payment, a reserve or a saving goal
  const payField = !transfer && kind === 'expense' && termChoices.length + payReserves.length + payGoals.length > 0 && (
    <label className="field">
      Bezahlt aus
      <select value={paid} onChange={(e) => setPay(e.target.value)}>
        <option value="">Budget des Monats</option>
        <PotOptions label="Geplante Zahlungen" choices={termChoices} />
        <PotOptions label="Rücklagen" choices={payReserves} />
        <PotOptions label="Sparziele" choices={payGoals} />
      </select>
    </label>
  )
  const payEffect = !transfer && kind === 'expense' && payer && effect && (
    <div className={effect.budget > 0 ? 'w-effect out' : 'w-effect save'} role="status">
      {effect.budget === 0
        ? `${payer.name} danach ${formatEuro(effect.left)}, Budget unverändert`
        : `${effect.pays > 0 ? `${formatEuro(effect.pays)} aus ${payer.name}, ` : ''}${formatEuro(effect.budget)} aus dem Budget`}
    </div>
  )
  const budgetEffect = budgetLeft !== null && budgetLine && (
    <div className={budgetLeft < 0 ? 'w-effect out' : 'w-effect neutral'} role="status">
      {budgetLine.name}: {budgetLeft < 0 ? `${formatEuro(-budgetLeft)} über dem Budget` : `noch ${formatEuro(budgetLeft)}`}
    </div>
  )
  const goalEffect = smaller.length > 0 && (
    <div className="w-effect out" role="status">
      <span>
        {smaller.map((goal) => (
          <b key={goal.name}>
            {goal.name} verringert sich um {formatEuro(goal.amount)}
          </b>
        ))}
        Der freie Betrag auf dem Konto reicht nicht aus
      </span>
    </div>
  )

  return (
    <Dialog title={title} onClose={onClose}>
      <form ref={form} className="booking-form" noValidate onSubmit={handleSubmit}>
        {/* R47: three kinds in every stage; a booking for a term is never a transfer, except to the target account of its item */}
        {termTarget === '' && (
          <Segmented
            label="Art"
            options={term ? KINDS.filter((k) => k.value !== 'transfer') : KINDS}
            value={kind}
            onChange={chooseKind}
            className="booking-kind"
          />
        )}

        <div className={errors.amount ? 'amount-field invalid' : 'amount-field'}>
          <span className={shownKind === 'income' ? 'amount-sign positive' : 'amount-sign'} aria-hidden="true">
            {shownKind === 'income' ? '+' : '−'}
          </span>
          <input
            className="amount-input"
            inputMode="decimal"
            placeholder="0,00"
            aria-label="Betrag in Euro"
            value={amount}
            onChange={(e) => setAmount(e.target.value)}
            aria-invalid={errors.amount ? true : undefined}
            aria-describedby={errors.amount ? 'booking-amount-error' : undefined}
          />
          <span className="amount-sign" aria-hidden="true">
            €
          </span>
        </div>
        <ErrorMessage id="booking-amount-error">{errors.amount}</ErrorMessage>

        <label className="field">
          Beschreibung
          <input
            value={description}
            maxLength={100}
            placeholder="z. B. Supermarkt"
            onChange={(e) => setDescription(e.target.value)}
            aria-invalid={errors.description ? true : undefined}
          />
          <ErrorMessage>{errors.description}</ErrorMessage>
        </label>

        {!transfer && withCategories && (
          <div className="field">
            <span id="booking-category-label">Kategorie</span>
            {quick.length > 0 && (
              <div className="chips" role="group" aria-label="Zuletzt genutzt">
                {quick.map((category) => (
                  <button
                    key={category.id}
                    type="button"
                    className="chip"
                    aria-pressed={String(category.id) === categoryId}
                    onClick={() => setCategoryId(String(category.id))}
                  >
                    <CategoryIcon icon={category.icon} size={14} />
                    {category.path}
                  </button>
                ))}
              </div>
            )}
            <CategoryPicker
              labelledBy="booking-category-label"
              value={categoryId}
              onChange={setCategoryId}
              categories={categories}
              placeholder="Kategorie wählen …"
              invalid={errors.categoryId !== undefined}
              onCreated={(category) => setCreated((current) => [...current, category])}
            />
            {suggested && (
              <button type="button" className="chip suggestion-chip" onClick={() => setCategoryId(String(suggested.id))}>
                <CategoryIcon icon={suggested.icon} size={14} />
                Vorschlag: {suggested.path}
              </button>
            )}
            <ErrorMessage>{errors.categoryId}</ErrorMessage>
          </div>
        )}

        <label className="field">
          Datum
          <input
            type="date"
            value={date}
            onChange={(e) => setDate(e.target.value)}
            aria-invalid={errors.date ? true : undefined}
          />
          <ErrorMessage>{errors.date}</ErrorMessage>
        </label>

        {!transfer && bankAccounts.length > 0 && (
          <div className="field">
            <span id="booking-account-label">Konto</span>
            <AccountSelect
              labelledBy="booking-account-label"
              value={accountId}
              onChange={setAccountId}
              invalid={errors.accountId !== undefined}
            />
            <ErrorMessage>{errors.accountId}</ErrorMessage>
          </div>
        )}

        {payField}

        {/* R48: a transfer names both sides; an edited one shows its own side */}
        {transfer && (
          <div className="field-row">
            <div className="field">
              <span id="booking-account-label">{newTransfer ? 'Von Konto' : 'Konto'}</span>
              <AccountSelect
                labelledBy="booking-account-label"
                value={accountId}
                onChange={newTransfer ? chooseSource : setAccountId}
                empty={newTransfer ? 'nicht in der App' : undefined}
                emptyValue={OUTSIDE}
                invalid={errors.accountId !== undefined}
              />
              <ErrorMessage>{errors.accountId}</ErrorMessage>
            </div>
          </div>
        )}
        {newTransfer && (
          <div className="field-row">
            <div className="field">
              <span id="booking-target-label">Auf Konto</span>
              <AccountSelect
                labelledBy="booking-target-label"
                value={targetAccountId}
                onChange={setTargetAccountId}
                empty={fromOutside ? undefined : 'nicht in der App'}
                invalid={errors.targetAccountId !== undefined}
              />
              {fromOutside && <span className="hint">Gebucht wird nur der Eingang auf diesem Konto.</span>}
              <ErrorMessage>{errors.targetAccountId}</ErrorMessage>
            </div>
          </div>
        )}
        {/* R49: preselected from the two sides; R50: then the category of the saving in its own line */}
        {transfer && (
          <label className="check-field">
            <input type="checkbox" checked={saving} onChange={(e) => setSaving(e.target.checked)} />
            Zählt als Sparen
          </label>
        )}
        {transfer && saving && (
          <Segmented
            label="Richtung"
            className="segmented-start"
            options={DIRECTIONS}
            value={withdrawal ? 'withdrawal' : 'saving'}
            onChange={(value) => setWithdrawal(value === 'withdrawal')}
          />
        )}
        {/* Decision E43: which saving rate of the plan the transfer is */}
        {transfer && saving && !withdrawal && savingTerms.length > 0 && (
          <label className="field">
            Geplante Sparrate
            <select
              value={savingTerm}
              onChange={(e) => setSavingTerm(e.target.value)}
            >
              <option value={NONE_TERM}>keine</option>
              {savingTerms.map((t) => (
                <option key={`${t.itemId}|${t.date}`} value={`${t.itemId}|${t.date}`}>
                  {t.name} · fällig {formatDate(t.dueDate)} · {formatEuro(Math.abs(t.amount))}
                </option>
              ))}
            </select>
          </label>
        )}
        {/* R91: which saving goal or reserve the money is for; a Sparrate brings its goal */}
        {transfer && saving && (rate === undefined || purpose !== '') && (reserveChoices.length + goalChoices.length > 0 || purpose !== '') && (
          <label className="field">
            Für (optional)
            <select value={purpose} disabled={rate !== undefined} onChange={(e) => setFor(e.target.value)}>
              <option value="">ohne Ziel</option>
              <PotOptions label="Sparziele" choices={goalChoices} />
              <PotOptions label="Rücklagen" choices={reserveChoices} />
              {purpose !== '' && ![...goalChoices, ...reserveChoices].some((c) => c.value === purpose) && (
                <option value={purpose}>{entry?.purpose?.name}</option>
              )}
            </select>
          </label>
        )}
        {transfer && saving && withCategories && (
          <div className="field">
            <span id="booking-saving-category-label">Kategorie (optional)</span>
            <CategoryPicker
              labelledBy="booking-saving-category-label"
              value={categoryId}
              onChange={setCategoryId}
              categories={categories}
              placeholder="ohne Kategorie"
              invalid={errors.categoryId !== undefined}
              onCreated={(category) => setCreated((current) => [...current, category])}
            />
            <ErrorMessage>{errors.categoryId}</ErrorMessage>
          </div>
        )}

        {/* Ticket #238: the other side of a transfer; a click opens it (the pair of 27f3 changes together) */}
        {entry?.transfer && entry.counterpart && (
          <p className="hint booking-counterpart">
            Gegenbuchung:{' '}
            {onOpen ? (
              <button type="button" className="link-button" onClick={() => onOpen(entry.counterpart!.id)}>
                {counterpartText(entry.counterpart)}
              </button>
            ) : (
              counterpartText(entry.counterpart)
            )}
            {entry.transferPeerId != null && <> · Betrag, Beschreibung und Löschen gelten für beide.</>}
          </p>
        )}
        {entry?.transfer && !entry.counterpart && (entry.counterparty || entry.counterpartyIban) && (
          <p className="hint">
            Gegenkonto, nicht in der App:{' '}
            {[entry.counterparty, entry.counterpartyIban ? formatIban(entry.counterpartyIban) : null]
              .filter(Boolean)
              .join(' · ')}
          </p>
        )}

        {entry && <AssetLink entry={entry} />}

        {confirmingDelete ? (
          <div className="dialog-actions confirm" role="group" aria-label="Löschen bestätigen">
            <ErrorMessage>{generalError}</ErrorMessage>
            <span>
              {entry?.auto
                ? 'Automatischen Eintrag löschen? Er wird für diesen Termin nicht neu angelegt.'
                : 'Buchung wirklich löschen?'}
            </span>
            <div className="dialog-buttons">
              <button type="button" onClick={() => setConfirmingDelete(false)} disabled={submitting}>
                Zurück
              </button>
              <button type="button" className="danger" onClick={handleDelete} disabled={submitting}>
                Endgültig löschen
              </button>
            </div>
          </div>
        ) : (
          <div className="dialog-actions">
            {/* Above the buttons it is always in sight, however long the form is */}
            {payEffect || budgetEffect}
            {goalEffect}
            <ErrorMessage>{generalError}</ErrorMessage>
            <div>
              {entry && (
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

function PotOptions({ label, choices }: { label: string; choices: { value: string; label: string }[] }) {
  return (
    choices.length > 0 && (
      <optgroup label={label}>
        {choices.map((c) => (
          <option key={c.value} value={c.value}>
            {c.label}
          </option>
        ))}
      </optgroup>
    )
  )
}
