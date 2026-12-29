import { errorText } from '../../api/client'
import type { WealthLevel } from '../../api/types'
import { useUndoSkip, type SavingsPlan } from '../../api/wealth'
import { formatDate, formatEuro, formatMonth, formatPercent } from '../../format'
import { rhythmLabel } from '../../labels'
import { ErrorMessage } from '../ui/ErrorMessage'
import { nextLabel, runLabel } from './savingLabels'
import { SriBadge } from './SriBadge'

const RUNS_SHOWN = 4

/**
 * One savings plan with its split and its last terms: with Käufe the purchases (R79), else the transfers. With Gesamtwert
 * it ends in its depot (R81, R83).
 */
export function SavingsPlanCard({ level, plan, colorOf, onEdit }: {
  level: WealthLevel
  plan: SavingsPlan
  colorOf: (assetId: number) => string
  onEdit: () => void
}) {
  const undo = useUndoSkip()
  const runs = [...plan.runs].sort((a, b) => a.date.localeCompare(b.date)).slice(-RUNS_SHOWN)
  const next = plan.next === null ? null : nextLabel(plan, plan.next, level !== 'TOTAL')
  const share = (amount: number) => (plan.rate > 0 ? (amount / plan.rate) * 100 : 0)
  return (
    <section className="card">
      <div className="w-plan-head">
        <span>
          <h3>{plan.name}</h3>
          <span className="hint">
            {formatEuro(plan.rate)} {rhythmLabel(plan.rhythmUnit, plan.rhythmCount)} · {plan.accountName}
            {plan.depotName ? ` → ${plan.depotName}` : ''}
          </span>
          {plan.startsFrom !== null && <span className="hint">ab {formatMonth(plan.startsFrom)}</span>}
          {plan.until !== null && <span className="hint">bis {formatMonth(plan.until)}</span>}
          {plan.next !== null && next !== null && (
            <span className="hint">
              ab {formatMonth(plan.next.from)} {next}
            </span>
          )}
        </span>
        <button type="button" aria-label={`${plan.name} ändern`} onClick={onEdit}>
          Ändern
        </button>
      </div>
      {level !== 'TOTAL' && (
        <ul className="w-parts">
          {plan.split.map((s) => (
            <li key={s.assetId}>
              <span>
                {s.assetName} <SriBadge sri={s.sri} />
              </span>
              <span className="num">
                <b>{formatEuro(s.amount)}</b> <span className="hint">{formatPercent(share(s.amount))}</span>
              </span>
              <span className="w-prog">
                <b style={{ width: `${share(s.amount)}%`, background: colorOf(s.assetId) }} />
              </span>
            </li>
          ))}
          {plan.open > 0 && (
            <li>
              <span className="hint">offen</span>
              <span className="num">
                <b>{formatEuro(plan.open)}</b> <span className="hint">{formatPercent(share(plan.open))}</span>
              </span>
              <span className="w-prog">
                <b style={{ width: `${share(plan.open)}%`, background: 'var(--plan-rest)' }} />
              </span>
            </li>
          )}
        </ul>
      )}
      {(plan.nextDate !== null || runs.length > 0) && (
        <div className="w-runs">
          {plan.nextDate !== null && <span className="hint">Nächste Ausführung {formatDate(plan.nextDate)}</span>}
          {runs.map((run) => (
            <span key={run.date} className={`w-badge${run.state === 'SKIPPED' ? '' : run.state === 'DONE' || level !== 'TRADES' ? ' green' : ' blue'}`}>
              {formatDate(run.date).slice(0, 6)} {runLabel(run, level)}
              {run.state === 'SKIPPED' && (
                <button
                  type="button"
                  className="link-button"
                  aria-label={`Ausgesetzt am ${formatDate(run.date)} rückgängig machen`}
                  disabled={undo.isPending}
                  onClick={() => undo.mutate({ itemKey: plan.itemKey, date: run.date })}
                >
                  Rückgängig
                </button>
              )}
            </span>
          ))}
        </div>
      )}
      <ErrorMessage>{undo.isError && errorText(undo.error, 'Das hat nicht geklappt.')}</ErrorMessage>
    </section>
  )
}
