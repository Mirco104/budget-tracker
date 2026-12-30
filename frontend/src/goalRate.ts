// Section 30: a small helper for the live hint of the dialog Buchung; the backend stays the source for what is saved

const cents = (value: number) => Math.round(value * 100)

/** R90: what the goal or reserve pays of an expense, what is left in it and what counts in the budget. */
export function paymentEffect(amount: number, available: number): { pays: number; left: number; budget: number } {
  const pays = Math.max(0, Math.min(cents(amount), cents(available)))
  return { pays: pays / 100, left: (cents(available) - pays) / 100, budget: (cents(amount) - pays) / 100 }
}
