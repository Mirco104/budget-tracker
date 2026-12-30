import { errorText } from '../../api/client'
import type { WealthLevel } from '../../api/types'
import { useSaveRun, type PlanRun, type SavingsPlan } from '../../api/wealth'
import { currentMonth, formatDate, formatEuro, formatMonthName } from '../../format'
import { STATE_ACTIONS, wealthLevelName } from '../../wealthLevels'
import { ErrorMessage } from '../ui/ErrorMessage'
import { useOneAtATime } from './useOneAtATime'

/**
 * R78: "Noch offen" with a line for the state of the depots that is missing this month (below Käufe), per run to confirm
 * (R79, only with Käufe) and per savings plan with an open rest (not with Gesamtwert).
 */
export function OpenTasks({ level, plans, state, open, onToggle, onState, onConfirm, onSplit, onDone }: {
  level: WealthLevel
  plans: SavingsPlan[]
  /** The state of the depots is due; lastDate is the last one. */
  state: { lastDate: string | null } | null
  open: boolean
  onToggle: (open: boolean) => void
  onState: () => void
  onConfirm: (plan: SavingsPlan, run: PlanRun) => void
  onSplit: (plan: SavingsPlan) => void
  onDone: (message: string) => void
}) {
  const save = useSaveRun()
  const oneAtATime = useOneAtATime()
  const due = (level === 'TRADES' ? plans : [])
    .flatMap((plan) => plan.runs.filter((r) => r.state === 'OPEN').map((run) => ({ plan, run })))
    .sort((a, b) => a.run.date.localeCompare(b.run.date))
  // R80: a savings plan that ends asks no more, one that changes asks for what is open then
  const openOf = (plan: SavingsPlan) => (plan.next ?? plan).open
  const unsplit = plans.filter((p) => level !== 'TOTAL' && p.until === null && openOf(p) > 0)
  const count = (state ? 1 : 0) + due.length + unsplit.length
  if (count === 0) {
    return null
  }

  function skip(plan: SavingsPlan, run: PlanRun) {
    void oneAtATime(async () => {
      try {
        await save.mutateAsync({ itemKey: plan.itemKey, date: run.date, state: 'SKIPPED', buys: [] })
        onDone(run.inDepot ? 'Ausgesetzt. Das Geld bleibt als Guthaben im Depot.' : 'Ausgesetzt.')
      } catch {
        // The error stands below the list
      }
    })
  }

  return (
    <section className="card w-todo">
      <details className="w-fold" open={open} onToggle={(e) => onToggle(e.currentTarget.open)}>
        <summary>
          <h2>
            Noch offen <span className="w-count">{count}</span>
          </h2>
        </summary>
        <ul>
          {state && (
            <li>
              <span className="main">
                <strong>
                  {wealthLevelName(level)} im {formatMonthName(currentMonth())}
                </strong>
                {state.lastDate !== null && <span className="hint">zuletzt am {formatDate(state.lastDate)}</span>}
              </span>
              <span className="dialog-buttons">
                <button type="button" className="primary" onClick={onState}>
                  {STATE_ACTIONS[level]}
                </button>
              </span>
            </li>
          )}
          {due.map(({ plan, run }) => (
            <li key={`${plan.itemKey}-${run.date}`}>
              <span className="main">
                <strong>
                  {plan.name} vom {formatDate(run.date)}
                </strong>
                <span className="hint">
                  {run.transferred !== null ? (
                    <b className="w-done">✓ {formatEuro(run.transferred)} umgebucht</b>
                  ) : (
                    formatEuro(run.shares.reduce((sum, s) => sum + s.amount, 0))
                  )}{' '}
                  → <b className="w-next">Kauf bestätigen</b>
                </span>
                {run.shortfall !== null && <span className="warning">Im Depot fehlen {formatEuro(run.shortfall)}</span>}
              </span>
              <span className="dialog-buttons">
                <button type="button" disabled={save.isPending} onClick={() => skip(plan, run)}>
                  Ausgesetzt
                </button>
                <button type="button" className="primary" onClick={() => onConfirm(plan, run)}>
                  Kauf bestätigen
                </button>
              </span>
            </li>
          ))}
          {unsplit.map((plan) => (
            <li key={plan.itemKey}>
              <span className="main">
                <strong>{plan.name}</strong>
                <span className="hint">{formatEuro(openOf(plan))} sind keiner Anlage zugeteilt</span>
              </span>
              <span className="dialog-buttons">
                <button type="button" onClick={() => onSplit(plan)}>
                  Aufteilen
                </button>
              </span>
            </li>
          ))}
        </ul>
      </details>
      <ErrorMessage>{save.isError && errorText(save.error, 'Das hat nicht geklappt.')}</ErrorMessage>
    </section>
  )
}
