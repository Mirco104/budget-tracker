import { describe, expect, it } from 'vitest'
import type { Transaction } from './api/types'
import { sumOf, totals } from './sums'

const entry = (date: string, amount: number, calculationCategoryId: number | null, counted = true) =>
  ({ date, amount, calculationCategoryId, counted }) as Transaction

describe('totals', () => {
  // P1, R2: like the Übersicht, the net per category and month
  it('nets the bookings of a category in a month', () => {
    const entries = [entry('2026-10-01', 2000, 1), entry('2026-10-05', -100.1, 2), entry('2026-10-09', 30, 2)]
    expect(totals(entries)).toEqual({ income: 2000, expenses: 70.1 })
  })

  it('nets each month on its own', () => {
    const entries = [entry('2026-10-05', -100, 2), entry('2026-11-02', 30, 2)]
    expect(totals(entries)).toEqual({ income: 30, expenses: 100 })
  })

  // R37: nothing says which expense a refund without a category belongs to
  it('counts every booking without a category by its sign', () => {
    const entries = [entry('2026-12-01', 2000, null), entry('2026-12-04', -300, null), entry('2026-12-06', 25, null)]
    expect(totals(entries)).toEqual({ income: 2025, expenses: 300 })
  })

  it('leaves out what does not count', () => {
    const entries = [entry('2026-10-05', 5.5, 1, false), entry('2026-10-05', -500, null, false)]
    expect(totals(entries)).toEqual({ income: 0, expenses: 0 })
    expect(sumOf(entries)).toBe(0)
  })
})
