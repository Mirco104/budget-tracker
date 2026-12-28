import { describe, expect, it } from 'vitest'
import { anchorFromDay, dayOfAnchor, nextTerm, weekdayOf } from './planning'

describe('anchorFromDay', () => {
  it('puts a monthly term into the month "Gilt ab"', () => {
    expect(anchorFromDay('2026-11', 15, null)).toBe('2026-11-15')
    expect(anchorFromDay('2026-11', 1, null)).toBe('2026-11-01')
  })

  it('uses the last day of a shorter month', () => {
    expect(anchorFromDay('2026-02', 31, null)).toBe('2026-02-28')
    expect(anchorFromDay('2028-02', 30, null)).toBe('2028-02-29')
    expect(anchorFromDay('2026-11', 31, null)).toBe('2026-11-30')
  })

  it('puts a rare term into its due month in the year of "Gilt ab"', () => {
    expect(anchorFromDay('2026-11', 15, 3)).toBe('2026-03-15')
    expect(anchorFromDay('2026-01', 31, 4)).toBe('2026-04-30')
  })
})

describe('dayOfAnchor', () => {
  it('reads day and month of the first term', () => {
    expect(dayOfAnchor('2026-03-15')).toEqual({ day: 15, month: 3 })
  })
})

describe('nextTerm', () => {
  it('takes the next such day from today on', () => {
    expect(nextTerm('MONTH', 1, 2, '2026-12-28', '2026-12-28')).toBe('2027-01-02')
    expect(nextTerm('MONTH', 1, 28, '2026-12-28', '2026-12-28')).toBe('2026-12-28')
    expect(nextTerm('MONTH', 1, 31, '2027-02-10', '2027-02-10')).toBe('2027-02-28')
    expect(nextTerm('WEEK', 1, 3, '2026-12-28', '2026-12-28')).toBe('2026-12-30')
    expect(nextTerm('WEEK', 1, 1, '2026-12-29', '2026-12-29')).toBe('2027-01-04')
  })

  it('keeps the step of a rhythm over several months or weeks', () => {
    expect(nextTerm('MONTH', 3, 15, '2026-08-01', '2026-12-28')).toBe('2027-02-15')
    expect(nextTerm('WEEK', 2, 5, '2026-12-09', '2026-12-28')).toBe('2027-01-08')
  })

  it('counts the week from Monday to Sunday', () => {
    expect(weekdayOf('2026-12-28')).toBe(1)
    expect(weekdayOf('2026-12-27')).toBe(7)
  })
})
