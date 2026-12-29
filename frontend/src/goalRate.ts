// Section 30: small input helpers for the live hints of the dialogs; the backend stays the source for saved goals

const cents = (value: number) => Math.round(value * 100)

/**
 * R87: what is needed per month to reach the target by the date, rounded up to a cent; null without a target or date,
 * when nothing is missing or the month of the date is not after this one. today and date are ISO dates.
 */
export function neededMonthly(target: number | null, saved: number, date: string, today: string): number | null {
  if (target === null || date === '') {
    return null
  }
  const index = (iso: string) => Number(iso.slice(0, 4)) * 12 + Number(iso.slice(5, 7))
  const months = index(date) - index(today)
  const missing = cents(target) - cents(saved)
  return months > 0 && missing > 0 ? Math.ceil(missing / months) / 100 : null
}

/** R90: what the goal or reserve pays of an expense, what is left in it and what counts in the budget. */
export function paymentEffect(amount: number, available: number): { pays: number; left: number; budget: number } {
  const pays = Math.max(0, Math.min(cents(amount), cents(available)))
  return { pays: pays / 100, left: (cents(available) - pays) / 100, budget: (cents(amount) - pays) / 100 }
}
