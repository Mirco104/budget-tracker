import { useState } from 'react'
import { useSavingGoals } from '../api/goals'
import type { SavingGoal } from '../api/types'
import { SavingGoalDialog } from './SavingGoalDialog'

const NEW_GOAL = 'new'

interface Props {
  /** The chosen goal id as text; '' is the option noneLabel when it is given. */
  value: string
  onChange: (value: string) => void
  /** With this first option for no stored goal (planned item); without it a goal must be chosen (month closing). */
  noneLabel?: string
  /** Only these goals can be chosen; all without it. */
  offers?: (goal: SavingGoal) => boolean
  /** Accessible name, unless labelledBy points to a visible label. */
  label?: string
  labelledBy?: string
}

/**
 * The choice of a saving goal (27h): the goals and, without noneLabel, "+ Neues Sparziel …", which opens the window
 * "Neues Sparziel" (decision 66) and chooses the new goal. Without goals and without noneLabel it offers "Sparziel
 * erstellen" instead.
 */
export function SavingGoalSelect({ value, onChange, noneLabel, offers = () => true, label = 'Sparziel', labelledBy }: Props) {
  const goalsQuery = useSavingGoals()
  const goals = (goalsQuery.data ?? []).filter(offers)
  const [creating, setCreating] = useState(false)

  const dialog = creating && (
    <SavingGoalDialog
      goal={null}
      onSaved={(goal) => {
        onChange(String(goal.id))
        setCreating(false)
      }}
      onClose={() => setCreating(false)}
    />
  )

  if (noneLabel === undefined && goals.length === 0) {
    // Only once the goals are loaded, so it does not flash up while loading
    if (!goalsQuery.isSuccess) {
      return null
    }
    return (
      <p className="hint">
        Noch kein Sparziel.{' '}
        <button type="button" className="link-button" onClick={() => setCreating(true)}>
          Sparziel erstellen
        </button>
        {dialog}
      </p>
    )
  }
  return (
    <>
      <select
        aria-label={labelledBy ? undefined : label}
        aria-labelledby={labelledBy}
        value={value}
        onChange={(e) => (e.target.value === NEW_GOAL ? setCreating(true) : onChange(e.target.value))}
      >
        {noneLabel !== undefined && <option value="">{noneLabel}</option>}
        {goals.map((goal) => (
          <option key={goal.id} value={goal.id}>
            {goal.name}
          </option>
        ))}
        {/* noneLabel is the new goal of the planned item already */}
        {noneLabel === undefined && <option value={NEW_GOAL}>+ Neues Sparziel …</option>}
      </select>
      {dialog}
    </>
  )
}
