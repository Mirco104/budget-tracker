import type { SavingGoal } from '../api/types'
import { AccountSelect } from './AccountSelect'

/**
 * E39: the month closing moves the leftover into the goal on an account. A goal with an account uses it; for a goal
 * without one the user chooses the account the money lies on ('' is the default account).
 */
export function ClosingAccountSelect({
  goalId,
  goals,
  value,
  onChange,
}: {
  goalId: string
  goals: SavingGoal[]
  value: string
  onChange: (value: string) => void
}) {
  const goal = goals.find((g) => String(g.id) === goalId)
  if (goal === undefined || goal.accountId != null) {
    return null
  }
  return <AccountSelect value={value} onChange={onChange} ariaLabel="Auf welchem Konto liegt das Geld?" />
}

