import type { Transaction } from './api/types'

const cents = (entry: Transaction) => Math.round(entry.amount * 100)

/** Sum in whole cents, so adding many amounts shows no float noise (display only); only what the backend counts. */
export function sumOf(entries: Transaction[]): number {
  return entries.reduce((sum, entry) => (entry.counted ? sum + cents(entry) : sum), 0) / 100
}

/**
 * Income and expenses of the given entries, as on the Übersicht (P1, R2): the net per month and category, so a refund
 * lowers the expenses; without a category every entry counts by its sign (R37). Which entries count and where comes from the backend (counted, calculationCategoryId).
 */
export function totals(entries: Transaction[]): { income: number; expenses: number } {
  const nets = new Map<string, number>()
  for (const entry of entries.filter((e) => e.counted)) {
    const { calculationCategoryId: category } = entry
    const key = `${entry.date.slice(0, 7)}/${category ?? (entry.amount > 0 ? 'income' : 'expense')}`
    nets.set(key, (nets.get(key) ?? 0) + cents(entry))
  }
  let income = 0
  let expenses = 0
  for (const net of nets.values()) {
    if (net > 0) {
      income += net
    } else {
      expenses -= net
    }
  }
  return { income: income / 100, expenses: expenses / 100 }
}
