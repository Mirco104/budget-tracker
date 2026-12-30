import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../api/bankAccounts'
import { errorText } from '../api/client'
import { useCreateSavingGoal, useDeleteSavingGoal, useGoalPreview, useUpdateSavingGoal } from '../api/goals'
import type { SavingGoal } from '../api/types'
import { formatAmount, formatEuro, parseAmountInput } from '../format'
import { useDebounced } from '../useDebounced'
import { AccountSelect } from './AccountSelect'
import { neededText } from './accounts/forecast'
import { defaultGoalAccount } from './goalChoice'
import { Dialog } from './ui/Dialog'
import { ErrorMessage } from './ui/ErrorMessage'

const amountText = (value: number | null) => (value === null || value === 0 ? '' : formatAmount(value))

/** An optional amount: 0 when empty, null when it is no amount from 0 on. */
function optionalAmount(text: string): number | null {
  if (text.trim() === '') {
    return 0
  }
  const value = parseAmountInput(text)
  return value === null || value < 0 ? null : value
}

/** The last day of a chosen month; the stored day stays while its month does. */
function dateOf(month: string, stored: string | null): string | null {
  if (!/^\d{4}-\d{2}$/.test(month)) {
    return null
  }
  if (stored?.startsWith(month)) {
    return stored
  }
  const last = new Date(Number(month.slice(0, 4)), Number(month.slice(5, 7)), 0).getDate()
  return `${month}-${last}`
}

/** R98: a saving goal, a new one when goal is null, with what stays free on its account (R102). */
export function SavingGoalDialog({ goal, onClose, onDone }: {
  goal: SavingGoal | null
  onClose: () => void
  /** With the confirmation to show. */
  onDone: (message: string) => void
}) {
  const accounts = useBankAccounts().data
  const create = useCreateSavingGoal()
  const update = useUpdateSavingGoal()
  const remove = useDeleteSavingGoal()
  const [name, setName] = useState(goal?.name ?? '')
  const [target, setTarget] = useState(amountText(goal?.targetAmount ?? null))
  const [month, setMonth] = useState(goal?.targetDate?.slice(0, 7) ?? '')
  const [reserved, setReserved] = useState(amountText(goal?.reserved ?? null))
  // null until chosen, '' is "nicht in der App"
  const [chosenAccount, setChosenAccount] = useState<string | null>(goal ? String(goal.accountId ?? '') : null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [confirming, setConfirming] = useState(false)

  const accountId = chosenAccount ?? defaultGoalAccount(accounts ?? [])
  const reservedAmount = optionalAmount(reserved)
  const targetAmount = optionalAmount(target)
  const values =
    reservedAmount === null || targetAmount === null
      ? null
      : {
          accountId: accountId === '' ? null : Number(accountId),
          reserved: reservedAmount,
          targetAmount: targetAmount || null,
          targetDate: dateOf(month, goal?.targetDate ?? null),
        }
  // Asked as text, so an object of every render does not restart the timer
  const asked = useDebounced(values && accounts ? JSON.stringify({ id: goal?.id ?? null, ...values }) : '', 200)
  const preview = useGoalPreview(asked === '' || busy ? null : JSON.parse(asked)).data
  const tooMuch = preview?.free != null && preview.free < 0
  const accountName = accounts?.find((a) => String(a.id) === accountId)?.name

  async function run(action: () => Promise<string>) {
    setError(null)
    setBusy(true)
    try {
      onDone(await action())
    } catch (e) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
      setBusy(false)
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) {
      return
    }
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    if (values === null) {
      setError('Bitte einen Betrag wie 1.234,56 eingeben.')
      return
    }
    void run(async () => {
      const input = { name: name.trim(), ...values }
      await (goal ? update.mutateAsync({ id: goal.id, input }) : create.mutateAsync(input))
      return 'Sparziel gespeichert.'
    })
  }

  function handleDelete() {
    void run(async () => {
      const { freed, accountName: place } = await remove.mutateAsync(goal!.id)
      return freed > 0 && place !== null ? `${formatEuro(freed)} sind wieder frei.` : 'Sparziel gelöscht.'
    })
  }

  return (
    <Dialog title={goal ? goal.name : 'Neues Sparziel'} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={handleSubmit}>
        <label className="field">
          Name
          <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
        </label>
        <div className="field-row">
          <div className="field">
            <span id="goal-account-label">Konto</span>
            <AccountSelect
              labelledBy="goal-account-label"
              value={accountId}
              onChange={setChosenAccount}
              empty="nicht in der App"
              roles={['SAVINGS', 'EVERYDAY']}
            />
          </div>
          <label className="field">
            Heute reserviert
            <input inputMode="decimal" placeholder="0,00" value={reserved} onChange={(e) => setReserved(e.target.value)} />
          </label>
        </div>
        {preview?.free != null && (
          <div className={tooMuch ? 'w-effect out' : 'w-effect neutral'} role="status">
            {tooMuch
              ? `Höchstens ${formatEuro(preview.most)} auf ${accountName} frei`
              : `Danach frei auf ${accountName}: ${formatEuro(preview.free)}`}
          </div>
        )}
        <div className="field-row">
          <label className="field">
            Zielbetrag (optional)
            <input inputMode="decimal" placeholder="0,00" value={target} onChange={(e) => setTarget(e.target.value)} />
          </label>
          <label className="field">
            Zieldatum (optional)
            <input type="month" value={month} onChange={(e) => setMonth(e.target.value)} />
          </label>
        </div>
        {preview && !preview.reached && values?.targetAmount && values.targetDate && (
          <p className="hint">{neededText(preview.neededMonthly, values.targetDate)}</p>
        )}
        {confirming ? (
          <div className="dialog-actions confirm" role="group" aria-label="Löschen bestätigen">
            <ErrorMessage>{error}</ErrorMessage>
            <span>Sparziel wirklich löschen?</span>
            <div className="dialog-buttons">
              <button type="button" disabled={busy} onClick={() => setConfirming(false)}>
                Zurück
              </button>
              <button type="button" className="danger" disabled={busy} onClick={handleDelete}>
                Endgültig löschen
              </button>
            </div>
          </div>
        ) : (
          <div className="dialog-actions">
            <ErrorMessage>{error}</ErrorMessage>
            <div>
              {goal && (
                <button type="button" className="danger" disabled={busy} onClick={() => setConfirming(true)}>
                  Löschen
                </button>
              )}
            </div>
            <div className="dialog-buttons">
              <button type="button" onClick={onClose}>
                Abbrechen
              </button>
              <button type="submit" disabled={busy || tooMuch}>
                Speichern
              </button>
            </div>
          </div>
        )}
      </form>
    </Dialog>
  )
}
