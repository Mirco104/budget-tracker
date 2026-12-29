import type { BankAccount, SavingGoal } from '../api/types'

/** The goal of a choice without "ohne Sparziel" (month closing): the chosen one, else the first. */
export function goalOrFirst(value: string, goals: SavingGoal[]): string {
  return value !== '' ? value : goals[0] ? String(goals[0].id) : ''
}

/** Where the money of a new goal lies: the first savings account that is not the source; '' for "nicht in der App". */
export function defaultGoalAccount(accounts: BankAccount[], source: string): string {
  return String(accounts.find((a) => a.role === 'SAVINGS' && !a.archived && String(a.id) !== source)?.id ?? '')
}
