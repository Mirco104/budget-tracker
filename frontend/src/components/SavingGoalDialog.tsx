import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../api/bankAccounts'
import { errorText } from '../api/client'
import { useCreateSavingGoal, useDeleteSavingGoal, useUpdateSavingGoal } from '../api/goals'
import type { SavedGoal, SavingGoal } from '../api/types'
import { formatAmount, formatEuro, formatMonth, parseAmountInput, todayIso } from '../format'
import { useRemoveSavingsPlan } from '../api/wealth'
import { neededMonthly } from '../goalRate'
import { rhythmLabel } from '../labels'
import { ROUTES } from '../router'
import { AccountSelect } from './AccountSelect'
import { Dialog } from './ui/Dialog'
import { ErrorMessage } from './ui/ErrorMessage'

const amountText = (value: number | null) => (value === null ? '' : formatAmount(value))

/** An optional amount: null when empty, 'invalid' when it is no amount from 0 on. */
function optionalAmount(text: string): number | null | 'invalid' {
  if (text.trim() === '') {
    return null
  }
  const value = parseAmountInput(text)
  return value === null || value < 0 ? 'invalid' : value
}

/**
 * R87: a saving goal and its Sparrate in one window; a new one when goal is null. A Sparrate that is no single monthly
 * item is changed in the Planung.
 */
export function SavingGoalDialog({ goal, initialName = '', onClose, onSaved, onDeleted }: {
  goal: SavingGoal | null
  initialName?: string
  onClose: () => void
  /** With the confirmation to show; the selection that opened the window chooses the goal (decision 66). */
  onSaved: (goal: SavedGoal, message: string) => void
  /** Without it the goal cannot be deleted here. */
  onDeleted?: (message: string) => void
}) {
  const accounts = useBankAccounts().data ?? []
  const create = useCreateSavingGoal()
  const update = useUpdateSavingGoal()
  const remove = useDeleteSavingGoal()
  const keepAside = useRemoveSavingsPlan()
  const rate = goal?.rate ?? null
  const fixedRate = rate !== null && !rate.editable
  const [name, setName] = useState(goal?.name ?? initialName)
  const [target, setTarget] = useState(amountText(goal?.targetAmount ?? null))
  const [date, setDate] = useState(goal?.targetDate ?? '')
  const [opening, setOpening] = useState('')
  const [monthly, setMonthly] = useState(amountText(rate?.amount ?? null))
  const [day, setDay] = useState(String(rate?.day ?? 1))
  const [fromId, setFromId] = useState(rate ? String(rate.fromAccountId) : '')
  // "Auf Konto"; null until chosen, '' is "nicht in der App"
  const [chosenTo, setChosenTo] = useState<string | null>(goal ? String(goal.accountId ?? '') : null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [confirming, setConfirming] = useState(false)

  const source = fromId !== '' ? fromId : String(accounts.find((a) => a.defaultAccount)?.id ?? '')
  const rated = fixedRate || (parseAmountInput(monthly) ?? 0) > 0
  const suggested = String(accounts.find((a) => a.role === 'SAVINGS' && !a.archived && String(a.id) !== source)?.id ?? '')
  // With a Sparrate the money never stays on the account it comes from (R69)
  const to = chosenTo === null || (rated && chosenTo === source) ? suggested : chosenTo
  const saved = goal?.saved ?? (parseAmountInput(opening) ?? 0)
  const needed = neededMonthly(parseAmountInput(target), saved, date, todayIso())

  async function run(action: () => Promise<void>) {
    setError(null)
    setBusy(true)
    try {
      await action()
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
    const [targetAmount, start, rateAmount] = [target, opening, fixedRate ? '' : monthly].map(optionalAmount)
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    if (targetAmount === 'invalid' || start === 'invalid' || rateAmount === 'invalid') {
      setError('Bitte einen Betrag wie 1.234,56 eingeben.')
      return
    }
    if (rateAmount && !/^([1-9]|[12]\d|3[01])$/.test(day.trim())) {
      setError('Bitte einen Tag von 1 bis 31 eingeben.')
      return
    }
    const input = {
      name: name.trim(),
      targetAmount: targetAmount || null,
      targetDate: date === '' ? null : date,
      accountId: to === '' ? null : Number(to),
      rate: rateAmount ? { amount: rateAmount, day: Number(day), fromAccountId: source === '' ? null : Number(source) } : null,
    }
    void run(async () => {
      const result = goal
        ? await update.mutateAsync({ id: goal.id, input })
        : await create.mutateAsync({ ...input, opening: start })
      onSaved(result, result.rateFrom ? `Gespeichert. Die Sparrate gilt ab ${formatMonth(result.rateFrom)}.` : 'Sparziel gespeichert.')
    })
  }

  function handleDelete() {
    void run(async () => {
      if (goal) {
        const { freed, accountName } = await remove.mutateAsync(goal.id)
        onDeleted?.(freed > 0 && accountName ? `${formatEuro(freed)} sind auf ${accountName} wieder frei.` : 'Sparziel gelöscht.')
      }
    })
  }

  /** R80, R87: the Sparrate stays with the goal instead of being invested later. */
  function handleKeepAside() {
    void run(async () => {
      if (goal && rate) {
        await keepAside.mutateAsync({ itemKey: rate.itemKey, targetAccountId: goal.accountId })
        onSaved(goal, 'Die Sparrate bleibt beim Sparziel.')
      }
    })
  }

  return (
    <Dialog title={goal ? 'Sparziel ändern' : 'Neues Sparziel'} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={handleSubmit}>
        <label className="field">
          Name
          <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
        </label>
        <div className="field-row">
          <label className="field">
            Zielbetrag (optional)
            <input inputMode="decimal" placeholder="0,00" value={target} onChange={(e) => setTarget(e.target.value)} />
          </label>
          <label className="field">
            Bis wann (optional)
            <input type="date" value={date} onChange={(e) => setDate(e.target.value)} />
          </label>
        </div>
        {goal === null && (
          <label className="field">
            Schon gespart
            <input inputMode="decimal" placeholder="0,00" value={opening} onChange={(e) => setOpening(e.target.value)} />
          </label>
        )}
        <fieldset className="goal-rate">
          <legend>Sparrate</legend>
          {fixedRate ? (
            <div className="goal-rate-fixed">
              <span>
                {formatEuro(rate.amount)} {rhythmLabel(rate.rhythmUnit, rate.rhythmCount)}
              </span>
              {rate.investedFrom === null ? (
                <a href={ROUTES.planning}>In der Planung ändern</a>
              ) : (
                <>
                  <span className="hint">ab {formatMonth(rate.investedFrom)} investiert</span>
                  <button type="button" disabled={busy} onClick={handleKeepAside}>
                    Nur zur Seite legen
                  </button>
                </>
              )}
            </div>
          ) : (
            <>
              <div className="field-row">
                <label className="field">
                  Jeden Monat
                  <input inputMode="decimal" placeholder="0,00" value={monthly} onChange={(e) => setMonthly(e.target.value)} />
                </label>
                <label className="field">
                  Tag im Monat
                  <input inputMode="numeric" maxLength={2} value={day} onChange={(e) => setDay(e.target.value)} />
                </label>
              </div>
              {needed !== null && needed !== parseAmountInput(monthly) && (
                <button type="button" className="chip" onClick={() => setMonthly(amountText(needed))}>
                  {formatEuro(needed)} nötig, übernehmen
                </button>
              )}
            </>
          )}
          {!fixedRate && rate?.changesFrom && <span className="hint">Gilt ab {formatMonth(rate.changesFrom)}</span>}
          <div className="field-row">
            {!fixedRate && (
              <div className="field">
                <span id="goal-from-label">Von Konto</span>
                <AccountSelect labelledBy="goal-from-label" value={fromId} onChange={setFromId} />
              </div>
            )}
            <div className="field">
              <span id="goal-to-label">Auf Konto</span>
              <AccountSelect
                labelledBy="goal-to-label"
                value={to}
                onChange={setChosenTo}
                empty="nicht in der App"
                exclude={rated ? source : undefined}
                roles={rated ? ['SAVINGS'] : undefined}
              />
            </div>
          </div>
        </fieldset>
        {confirming ? (
          <div className="dialog-actions confirm" role="group" aria-label="Löschen bestätigen">
            <ErrorMessage>{error}</ErrorMessage>
            <span>{rate ? 'Sparziel mit seiner Sparrate löschen?' : 'Sparziel wirklich löschen?'}</span>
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
              {goal && onDeleted && (
                <button type="button" className="danger" disabled={busy} onClick={() => setConfirming(true)}>
                  Löschen
                </button>
              )}
            </div>
            <div className="dialog-buttons">
              <button type="button" onClick={onClose}>
                Abbrechen
              </button>
              <button type="submit" disabled={busy}>
                Speichern
              </button>
            </div>
          </div>
        )}
      </form>
    </Dialog>
  )
}
