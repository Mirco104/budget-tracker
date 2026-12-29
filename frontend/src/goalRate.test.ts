import { describe, expect, it } from 'vitest'
import { neededMonthly, paymentEffect } from './goalRate'

describe('neededMonthly (R87)', () => {
  const today = '2026-12-29'

  it.each([
    [1800, 680, '2027-07-01', 160],
    // Rounded up, so the target is reached
    [100, 0, '2027-03-31', 33.34],
    [0.3, 0.1, '2027-02-01', 0.1],
  ])('needs for %f with %f saved until %s', (target, saved, date, needed) => {
    expect(neededMonthly(target, saved, date, today)).toBe(needed)
  })

  it('needs nothing without target or date, when it is reached or the date is not after this month', () => {
    expect(neededMonthly(null, 0, '2027-07-01', today)).toBeNull()
    expect(neededMonthly(100, 0, '', today)).toBeNull()
    expect(neededMonthly(100, 100, '2027-07-01', today)).toBeNull()
    expect(neededMonthly(100, 0, '2026-12-31', today)).toBeNull()
  })
})

describe('paymentEffect (R90)', () => {
  it('pays at most what is there', () => {
    expect(paymentEffect(480, 680)).toEqual({ pays: 480, left: 200, budget: 0 })
    expect(paymentEffect(700.1, 680)).toEqual({ pays: 680, left: 0, budget: 20.1 })
    expect(paymentEffect(50, 0)).toEqual({ pays: 0, left: 0, budget: 50 })
  })
})
