import type { SavingGoal } from '../../api/types'
import { formatEuro, formatMonth } from '../../format'
import { Icon } from '../ui/Icon'
import { GoalStand } from './GoalDetails'
import { goalHint, rateLater } from './savingLabels'

function status(goal: SavingGoal) {
  if (goal.reached) {
    return <span className="w-badge green">erreicht</span>
  }
  if (goal.neededMonthly !== null && goal.targetDate !== null) {
    return (
      <span className="goal-needed">
        {formatEuro(goal.neededMonthly)} im Monat nötig bis {formatMonth(goal.targetDate.slice(0, 7))}
      </span>
    )
  }
  return goal.reachedMonth === null ? null : <span>erreicht {formatMonth(goal.reachedMonth)}</span>
}

/** R87: the saving goals as cards; a click shows the history and what can be done. */
export function GoalCards({ goals, onOpen }: { goals: SavingGoal[]; onOpen: (goal: SavingGoal) => void }) {
  return (
    <div className="goals">
      {goals.map((goal) => (
        <button key={goal.id} type="button" className="goal" onClick={() => onOpen(goal)}>
          <strong className="goal-name">{goal.name}</strong>
          <GoalStand goal={goal} />
          <span className="goal-foot">
            <span>{goalHint(goal)}</span>
            {rateLater(goal) !== null && <span>{rateLater(goal)}</span>}
            {status(goal)}
          </span>
        </button>
      ))}
    </div>
  )
}

const EXAMPLES = ['Notgroschen', 'Urlaub', 'Auto']

/** Without a goal: examples that open the window with their name. */
export function NoGoals({ onCreate }: { onCreate: (name: string) => void }) {
  return (
    <section className="card goals-empty">
      <span className="goals-empty-icon">
        <Icon name="planning" />
      </span>
      <h3>Wofür sparst du?</h3>
      <p className="hint">Zum Beispiel</p>
      <div className="goal-actions">
        {EXAMPLES.map((name) => (
          <button key={name} type="button" onClick={() => onCreate(name)}>
            {name}
          </button>
        ))}
      </div>
    </section>
  )
}
