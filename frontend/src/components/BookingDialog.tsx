import { useShowsCategories } from '../useShowsCategories'
import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../api/bankAccounts'
import { ApiError } from '../api/client'
import { useSavingGoals } from '../api/goals'
import { AccountSelect } from './AccountSelect'
import { CategoryPicker } from './CategoryPicker'
import { usePlan } from '../api/plan'
import { useBookingSuggestion } from '../api/suggestions'
import { useCreateTransaction, useDeleteTransaction, useTransactions, useUpdateTransaction } from '../api/transactions'
import type { Category, TermRef, Transaction, TransferCounterpart } from '../api/types'
import { formatDate, formatEuro, formatIban, formatSigned, parseAmountInput, shiftMonth } from '../format'
import { useTermMatch, useTerms, type TermProbe } from '../api/terms'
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
const SERVER_FIELDS: Record<string, Field> = { replaces: 'date', potFrom: 'accountId', potTo: 'targetAccountId' }

const QUICK_PICKS = 4

/** R53: the value of "Geplante Ausgabe" for a booking that is no planned expense. */
const NONE_TERM = 'none'
/** Ticket #234: the value of "Von Konto" for money that comes from an account not kept in the app. */
const OUTSIDE = 'outside'

/** R48: a pot of an account, "R:<item key>" for a reserve or "G:<id>" for a saving goal. */
interface Pot {
  value: string
  label: string
  accountId: number
  categoryId: number | null
}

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
  // P8: the pots of the rare items of the current month and the saving goals offer "aus Rücklage bezahlen"
  const pots = (usePlan(defaultDate.slice(0, 7)).data?.items ?? []).filter(
    (item) => item.rhythmUnit === 'MONTH' && (item.rhythmCount ?? 1) > 1 && item.group === 'FIXED',
  )
  const goals = useSavingGoals().data ?? []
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
  // R48: the pots of a transfer ('' none); R49: the tick, null until the user sets it (then the accounts decide)
  const [potFrom, setPotFrom] = useState(entry?.potFrom ?? '')
  // Decision E43: "Geplante Sparrate", "<item id>|<term date>" or NONE_TERM; null until the user chooses
  const [chosenSavingTerm, setSavingTerm] = useState<string | null>(
    term && termTarget !== '' ? `${term.itemId}|${term.date}` : null,
  )
  // Decision E42: an expense paid from a saving goal; the goal pays silently what it has
  const [goalId, setGoalId] = useState(entry?.savingGoalId != null ? String(entry.savingGoalId) : '')
  const [potTo, setPotTo] = useState(entry?.potTo ?? '')
  const [chosenSaving, setSaving] = useState<boolean | null>(
    entry?.transfer ? entry.savingAmount != null : termTarget !== '' ? true : null,
  )
  // E31: Sparen or Entsparen, null until the user chooses (then the accounts decide)
  const [chosenWithdrawal, setWithdrawal] = useState<boolean | null>(
    entry?.savingAmount != null ? entry.savingAmount < 0 : null,
  )
  const [categoryChosen, setCategoryChosen] = useState(entry !== null)
  // '' is the default account (R26)
  const [accountId, setAccountId] = useState(entry ? String(entry.accountId) : term ? String(term.accountId) : '')
  const [date, setDate] = useState(entry?.date ?? term?.date ?? defaultDate)
  // R53: "Geplante Ausgabe", "<item id>|<term date>" or NONE_TERM; null until the user chooses (the term of the
  // dialog, the term the entry fulfils, else the app recognises it on saving, P5)
  const [chosenPlanned, setPlanned] = useState<string | null>(term && !entry ? `${term.itemId}|${term.date}` : null)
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

  function chooseCategory(value: string) {
    setCategoryId(value)
    setCategoryChosen(true)
  }

  function chooseKind(value: Kind) {
    setKind(value)
    // Ticket #234: only a transfer may come from outside the app
    if (value !== 'transfer' && accountId === OUTSIDE) {
      setAccountId('')
    }
    // R50: a transfer keeps a category only as Sparen, so a switch starts the field again
    if ((value === 'transfer') !== transfer) {
      setCategoryId('')
      setCategoryChosen(false)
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

  // R48: the pots on each account: a reserve on its savings account or the account of its item, a saving goal on its
  // account or the default account
  const allPots: Pot[] = [
    ...pots
      .filter((item, index) => pots.findIndex((p) => p.itemKey === item.itemKey) === index)
      .map((item) => ({
        value: `R:${item.itemKey}`,
        label: `Rücklage ${item.name}`,
        accountId: item.reserveAccountId ?? item.accountId,
        categoryId: item.categoryId,
      })),
    ...goals.map((goal) => ({
      value: `G:${goal.id}`,
      label: `Sparziel ${goal.name}`,
      accountId: goal.accountId ?? defaultAccount?.id ?? 0,
      categoryId: null,
    })),
  ]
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
  const potsOn = (id: string) => allPots.filter((pot) => String(pot.accountId) === id)
  const fromPots = potsOn(fromId)
  const toPots = potsOn(toId)

  // R49: money in a pot or on a savings or depot account is set aside, on an everyday account available. The rule lives
  // in the backend (SavingFlow); the dialog only preselects the tick with it (E27).
  function side(id: string, pot: string): Side {
    if (pot !== '') {
      return 'setAside'
    }
    const account = bankAccounts.find((a) => String(a.id) === id)
    if (!account) {
      return 'outside'
    }
    return (account.role ?? 'EVERYDAY') === 'EVERYDAY' ? 'available' : 'setAside'
  }
  const fromSide = side(fromId, potFrom)
  const toSide = side(toId, potTo)
  const preselected =
    (fromSide === 'available' && toSide === 'setAside') || (fromSide === 'setAside' && toSide === 'available')
  const saving = transfer && (chosenSaving ?? preselected)
  // E31: Entsparen when the money goes to available money and does not come from it
  const withdrawal = chosenWithdrawal ?? (toSide === 'available' && fromSide !== 'available')
  // R50: a reserve suggests the category of its item until the user chooses one
  const potCategory = allPots.find((pot) => pot.value === (potTo || potFrom))?.categoryId
  const savingCategory = categoryChosen ? categoryId : potCategory != null ? String(potCategory) : categoryId

  function choosePot(which: 'from' | 'to', value: string) {
    if (which === 'from') {
      setPotFrom(value)
    } else {
      setPotTo(value)
    }
  }

  function chooseSource(value: string) {
    setAccountId(value)
    setPotFrom('')
    // The target may not be the source
    const source = value === '' ? String(defaultAccount?.id ?? '') : value
    if (value === OUTSIDE && targetAccountId === '') {
      // From outside the target must be an own account: the default account until another is chosen
      setTargetAccountId(String(defaultAccount?.id ?? ''))
    } else if (source === targetAccountId) {
      setTargetAccountId('')
    }
  }
  // R53: the open terms of expense items in the month of the date and the month before; an entry keeps its own
  const termMonth = date.slice(0, 7)
  const termsFrom = `${shiftMonth(termMonth, -1)}-01`
  const termsTo = `${termMonth}-${String(new Date(Number(termMonth.slice(0, 4)), Number(termMonth.slice(5, 7)), 0).getDate()).padStart(2, '0')}`
  const allTerms = useTerms(termsFrom, termsTo).data ?? []
  // Decision E43: the open terms of saving items, for a transfer that counts as Sparen ("Geplante Sparrate")
  const ownIds = [entry?.id, entry?.transferPeerId].filter((id): id is number => id != null)
  const savingTerms = allTerms.filter(
    (t) =>
      t.group === 'SAVING' &&
      (t.open || (t.transactionId != null && ownIds.includes(t.transactionId))),
  )
  const linkedSaving = savingTerms.find((t) => t.transactionId != null && ownIds.includes(t.transactionId))
  const plannedTerms = allTerms.filter(
    (t) =>
      t.amount < 0 &&
      t.group !== 'SAVING' &&
      (t.open || (entry != null && t.transactionId === entry.id)),
  )
  const fulfilled = entry ? plannedTerms.find((t) => t.transactionId === entry.id) : undefined
  // R53 (E37): a new expense preselects the term the backend finds for its values (P5); debounced as text, so an object
  // of every render does not restart the timer
  const typedAmount = parseAmountInput(amount)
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
  const matchValue = match && probeText !== '' ? `${match.itemId}|${match.date}` : null
  const planned = chosenPlanned ?? (fulfilled ? `${fulfilled.itemId}|${fulfilled.date}` : (matchValue ?? ''))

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

  function save(): Promise<unknown> {
    const parsed = parseAmountInput(amount) ?? 0
    const common = {
      amount: shownKind === 'expense' ? -parsed : parsed,
      description: description.trim(),
      ...(fromOutside
        ? { accountId: Number(targetAccount) }
        : accountId === '' ? {} : { accountId: Number(accountId) }),
    }
    // R53: a chosen term links the booking; "keine" takes it out of the reserve (E37); untouched, an entry keeps how
    // it was paid before
    // A new expense links the preselected term as well; an untouched entry stays as it is
    const [plannedItem, plannedDate] = planned.split('|')
    const linked =
      kind === 'expense' && planned !== '' && planned !== NONE_TERM && (chosenPlanned !== null || !entry)
        ? { replaces: { itemId: Number(plannedItem), date: plannedDate } }
        : {}
    const reserve =
      kind !== 'expense'
        ? {}
        : goalId !== ''
          ? { savingGoalId: Number(goalId) }
          : chosenPlanned === NONE_TERM
          ? { noReserve: true }
          : chosenPlanned === null && entry?.reserveItemKey && !fulfilled
            ? { reserveItemKey: entry.reserveItemKey }
            : {}
    const target = !entry && !fromOutside && targetAccountId !== '' ? { targetAccountId: Number(targetAccountId) } : {}
    const pots = {
      ...(potFrom !== '' && !fromOutside ? { potFrom } : {}),
      ...(potTo !== '' ? { potTo } : {}),
    }
    const single = transfer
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
          ...(saving && withCategories && savingCategory !== '' ? { categoryId: Number(savingCategory) } : {}),
          ...pots,
          ...target,
        }
      : { ...common, ...(categoryId !== '' ? { categoryId: Number(categoryId) } : {}), date, ...linked, ...reserve }
    if (entry?.id != null) {
      return updateTransaction.mutateAsync({ id: entry.id, input: single })
    }
    return createTransaction.mutateAsync(single)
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
                    onClick={() => chooseCategory(String(category.id))}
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
              onChange={chooseCategory}
              categories={categories}
              placeholder="Kategorie wählen …"
              invalid={errors.categoryId !== undefined}
              onCreated={(category) => setCreated((current) => [...current, category])}
            />
            {suggested && (
              <button type="button" className="chip suggestion-chip" onClick={() => chooseCategory(String(suggested.id))}>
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

        {/* R53: which planned expense the booking is; its reserve pays it silently */}
        {!transfer && kind === 'expense' && (plannedTerms.length > 0 || term) && (
          <label className="field">
            Geplante Ausgabe
            <select
              value={planned === '' ? NONE_TERM : planned}
              onChange={(e) => setPlanned(e.target.value)}
            >
              <option value={NONE_TERM}>keine</option>
              {plannedTerms.map((t) => (
                <option key={`${t.itemId}|${t.date}`} value={`${t.itemId}|${t.date}`}>
                  {t.name} · fällig {formatDate(t.dueDate)} · {formatEuro(Math.abs(t.amount))}
                </option>
              ))}
              {match && matchValue && !plannedTerms.some((t) => `${t.itemId}|${t.date}` === matchValue) && (
                <option value={matchValue}>
                  {match.name} · fällig {formatDate(match.dueDate)} · {formatEuro(Math.abs(match.amount))}
                </option>
              )}
              {term && !plannedTerms.some((t) => t.itemId === term.itemId && t.date === term.date) && (
                <option value={`${term.itemId}|${term.date}`}>
                  {term.name} · fällig {formatDate(term.date)} · {formatEuro(Math.abs(term.amount))}
                </option>
              )}
            </select>
          </label>
        )}

        {!transfer && kind === 'expense' && (goals.length > 0 || goalId !== '') && (
          <label className="field">
            Aus Sparziel
            <select value={goalId} onChange={(e) => setGoalId(e.target.value)}>
              <option value="">keins</option>
              {goals.map((goal) => (
                <option key={goal.id} value={String(goal.id)}>
                  {goal.name} · {formatEuro(goal.saved)}
                </option>
              ))}
            </select>
          </label>
        )}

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

        {/* R48: a transfer names both sides and, where an account holds one, the pot; an edited one shows its own side */}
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
            {(fromPots.length > 0 || potFrom !== '') && !fromOutside && (
              <div className="field">
                <span id="booking-pot-from-label">Aus Spartopf</span>
                <select aria-labelledby="booking-pot-from-label" value={potFrom} onChange={(e) => choosePot('from', e.target.value)}>
                  <option value="">keins</option>
                  {fromPots.map((pot) => (
                    <option key={pot.value} value={pot.value}>
                      {pot.label}
                    </option>
                  ))}
                  {potFrom !== '' && !fromPots.some((pot) => pot.value === potFrom) && (
                    <option value={potFrom}>{allPots.find((pot) => pot.value === potFrom)?.label ?? 'Spartopf'}</option>
                  )}
                </select>
              </div>
            )}
          </div>
        )}
        {newTransfer && (
          <div className="field-row">
            <div className="field">
              <span id="booking-target-label">Auf Konto</span>
              <AccountSelect
                labelledBy="booking-target-label"
                value={targetAccountId}
                onChange={(value) => {
                  setTargetAccountId(value)
                  setPotTo('')
                }}
                empty={fromOutside ? undefined : 'nicht in der App'}
                invalid={errors.targetAccountId !== undefined}
              />
              {fromOutside && <span className="hint">Gebucht wird nur der Eingang auf diesem Konto.</span>}
              <ErrorMessage>{errors.targetAccountId}</ErrorMessage>
            </div>
            {(toPots.length > 0 || potTo !== '') && (
              <div className="field">
                <span id="booking-pot-to-label">In Spartopf</span>
                <select aria-labelledby="booking-pot-to-label" value={potTo} onChange={(e) => choosePot('to', e.target.value)}>
                  <option value="">keins</option>
                  {toPots.map((pot) => (
                    <option key={pot.value} value={pot.value}>
                      {pot.label}
                    </option>
                  ))}
                </select>
              </div>
            )}
          </div>
        )}
        {!newTransfer && transfer && (toPots.length > 0 || potTo !== '') && (
          <div className="field">
            <span id="booking-pot-to-label">In Spartopf</span>
            <select aria-labelledby="booking-pot-to-label" value={potTo} onChange={(e) => choosePot('to', e.target.value)}>
              <option value="">keins</option>
              {toPots.map((pot) => (
                <option key={pot.value} value={pot.value}>
                  {pot.label}
                </option>
              ))}
              {potTo !== '' && !toPots.some((pot) => pot.value === potTo) && (
                <option value={potTo}>{allPots.find((pot) => pot.value === potTo)?.label ?? 'Spartopf'}</option>
              )}
            </select>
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
              value={chosenSavingTerm ?? (linkedSaving ? `${linkedSaving.itemId}|${linkedSaving.date}` : NONE_TERM)}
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
        {transfer && saving && withCategories && (
          <div className="field">
            <span id="booking-saving-category-label">Kategorie (optional)</span>
            <CategoryPicker
              labelledBy="booking-saving-category-label"
              value={savingCategory}
              onChange={chooseCategory}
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
