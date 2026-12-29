import { useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import { useGoalHistory, useSetGoalStand } from '../../api/goals'
import type { SavingGoal } from '../../api/types'
import { formatAmount, formatDate, formatEuro, formatSigned, parseAmountInput } from '../../format'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { Loading } from '../ui/Loading'
import { ProgressBar } from '../ui/ProgressBar'
import { goalHint, rateLater } from './savingLabels'

/** The stand of a goal, with its target and a bar when it has one (R87). */
export function GoalStand({ goal }: { goal: SavingGoal }) {
  return (
    <>
      <span className="goal-stand num">
        {formatEuro(goal.saved)}
        {goal.targetAmount !== null && <small> von {formatEuro(goal.targetAmount)}</small>}
      </span>
      {goal.targetAmount !== null && goal.targetAmount > 0 && <ProgressBar save value={goal.saved / goal.targetAmount} />}
    </>
  )
}

/** R88: a goal with its stand and history, and what can be done with it. */
export function GoalDetailsDialog({ goal, onPay, onStand, onEdit, onClose }: {
  goal: SavingGoal
  /** Without it (stage 1 has no bookings) the stand is only changed. */
  onPay?: () => void
  onStand: () => void
  onEdit: () => void
  onClose: () => void
}) {
  const history = useGoalHistory(goal.id)
  const canPay = onPay !== undefined && goal.saved > 0
  return (
    <Dialog title={goal.name} onClose={onClose}>
      <div className="goal-details">
        <GoalStand goal={goal} />
        <span className="hint">{[goalHint(goal), rateLater(goal)].filter(Boolean).join(' · ')}</span>
        <div className="goal-actions">
          {onPay && (
            <button type="button" className="primary" disabled={!canPay} data-first-focus={canPay ? '' : undefined} onClick={onPay}>
              Daraus bezahlen
            </button>
          )}
          <button type="button" data-first-focus={canPay ? undefined : ''} onClick={onStand}>
            Stand ändern
          </button>
          <button type="button" onClick={onEdit}>
            Ziel ändern
          </button>
        </div>
        <h3>Verlauf</h3>
        {history.isPending && <Loading text="Lade Verlauf …" inline />}
        {history.error && <p className="error">{errorText(history.error, 'Der Verlauf konnte nicht geladen werden.')}</p>}
        {history.data?.length === 0 && <p className="hint">Noch keine Einträge.</p>}
        {history.data && history.data.length > 0 && (
          <ul className="w-saving-list">
            {history.data.map((entry, i) => (
              <li key={i}>
                <span className="main">
                  <strong>{entry.text}</strong>
                  <span className="hint">{formatDate(entry.date)}</span>
                </span>
                <b className={entry.amount < 0 ? 'num neg' : 'num'}>{formatSigned(entry.amount)}</b>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Dialog>
  )
}

/** R88 "Stand ändern": the difference to today becomes an entry of the history. */
export function GoalStandDialog({ goal, onClose, onDone }: { goal: SavingGoal; onClose: () => void; onDone: (message: string) => void }) {
  const save = useSetGoalStand()
  const [amount, setAmount] = useState(formatAmount(goal.saved))
  const [error, setError] = useState<string | null>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    const value = parseAmountInput(amount)
    if (value === null || value < 0) {
      setError('Bitte einen Betrag wie 1.234,56 eingeben.')
      return
    }
    try {
      await save.mutateAsync({ id: goal.id, amount: value })
      onDone('Stand geändert.')
    } catch (e) {
      setError(errorText(e, 'Der Stand konnte nicht geändert werden.'))
    }
  }

  return (
    <Dialog title="Stand ändern" onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={(e) => void submit(e)}>
        <label className="field">
          {goal.name}
          <input inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} />
        </label>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
