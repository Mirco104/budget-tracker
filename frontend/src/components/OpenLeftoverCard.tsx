import { useState } from 'react'
import { errorText } from '../api/client'
import { useSavingGoals } from '../api/goals'
import { useCloseMonth, useUndoClosing } from '../api/notifications'
import type { DashboardData } from '../api/types'
import { formatEuro, formatMonthName } from '../format'
import { goalOrFirst } from './goalChoice'
import { SavingGoalSelect } from './SavingGoalSelect'
import { ErrorMessage } from './ui/ErrorMessage'

type Leftover = NonNullable<DashboardData['openLeftover']>

/** R93: what was left of the previous month goes to a saving goal; right after it can be undone. */
export function OpenLeftoverCard({ leftover }: { leftover: Leftover | null }) {
  const goals = useSavingGoals().data ?? []
  const close = useCloseMonth()
  const undo = useUndoClosing()
  const [goalId, setGoalId] = useState('')
  // The answered leftover, goalName null for "Nicht zuordnen": the overview no longer has it as open
  const [assigned, setAssigned] = useState<(Leftover & { goalName: string | null }) | null>(null)
  const [error, setError] = useState<string | null>(null)
  const chosen = goalOrFirst(goalId, goals)
  const busy = close.isPending || undo.isPending

  async function run(action: () => Promise<void>) {
    setError(null)
    try {
      await action()
    } catch (e) {
      setError(errorText(e, 'Das hat nicht geklappt.'))
    }
  }

  if (assigned) {
    return (
      <section className="card leftover-card" aria-label="Rest des Vormonats">
        <span role="status">
          {assigned.goalName === null ? (
            `${formatMonthName(assigned.month)} abgeschlossen`
          ) : (
            <>
              <b className="num">{formatEuro(assigned.amount)}</b> aus {formatMonthName(assigned.month)} für {assigned.goalName}
            </>
          )}
        </span>
        <button
          type="button"
          disabled={busy}
          onClick={() =>
            void run(async () => {
              await undo.mutateAsync(assigned.month)
              setAssigned(null)
            })
          }
        >
          Rückgängig
        </button>
        <ErrorMessage>{error}</ErrorMessage>
      </section>
    )
  }
  if (!leftover) {
    return null
  }
  return (
    <section className="card leftover-card" aria-label="Rest des Vormonats">
      <span>
        Im {formatMonthName(leftover.month)} blieben <b className="num">{formatEuro(leftover.amount)}</b> übrig
      </span>
      <span className="goal-actions">
        <SavingGoalSelect value={chosen} onChange={setGoalId} />
        {chosen !== '' && (
          <button
            type="button"
            className="primary"
            disabled={busy}
            onClick={() =>
              void run(async () => {
                await close.mutateAsync({ month: leftover.month, savingGoalId: Number(chosen) })
                setAssigned({ ...leftover, goalName: goals.find((g) => String(g.id) === chosen)?.name ?? '' })
              })
            }
          >
            Zuordnen
          </button>
        )}
        <button
          type="button"
          className="link-button"
          disabled={busy}
          onClick={() =>
            void run(async () => {
              await close.mutateAsync({ month: leftover.month, savingGoalId: null })
              setAssigned({ ...leftover, goalName: null })
            })
          }
        >
          Nicht zuordnen
        </button>
      </span>
      <ErrorMessage>{error}</ErrorMessage>
    </section>
  )
}
