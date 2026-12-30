import type { BankAccount } from '../api/types'

/** Where the money of a new goal lies: the first savings account, else the default one; '' for "nicht in der App". */
export function defaultGoalAccount(accounts: BankAccount[]): string {
  const own = accounts.filter((a) => !a.archived)
  return String((own.find((a) => a.role === 'SAVINGS') ?? own.find((a) => a.defaultAccount))?.id ?? '')
}
