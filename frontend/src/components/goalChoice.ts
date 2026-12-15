import type { SavingGoal } from '../api/types'

/** The goal of a choice without "ohne Sparziel" (month closing): the chosen one, else the first. */
export function goalOrFirst(value: string, goals: SavingGoal[]): string {
  return value !== '' ? value : goals[0] ? String(goals[0].id) : ''
}

/** The accountId to send: only for a goal without an account, null for the default account. */
export function closingAccountId(goalId: string, goals: SavingGoal[], value: string): number | null {
  const goal = goals.find((g) => String(g.id) === goalId)
  return goal === undefined || goal.accountId != null || value === '' ? null : Number(value)
}
