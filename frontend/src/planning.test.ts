import { describe, expect, it } from 'vitest'
import { anchorFromDay, dayOfAnchor } from './planning'

describe('anchorFromDay', () => {
  it('puts a monthly term into the month "Gilt ab"', () => {
    expect(anchorFromDay('2026-11', 15, null)).toBe('2026-11-15')
    expect(anchorFromDay('2026-11', 1, null)).toBe('2026-11-01')
  })

  // R12: the backend derives all terms from this one, so the 31st must not get lost in a shorter month
  it.each([29, 30, 31])('goes back to a month with day %i', (day) => {
    expect(anchorFromDay('2026-02', day, null)).toBe(`2026-01-${day}`)
  })

  it('goes back only when the month is too short', () => {
    expect(anchorFromDay('2028-02', 29, null)).toBe('2028-02-29')
    expect(anchorFromDay('2028-02', 30, null)).toBe('2028-01-30')
    expect(anchorFromDay('2026-11', 31, null)).toBe('2026-10-31')
  })

  it('puts a rare term into its due month in the year of "Gilt ab"', () => {
    expect(anchorFromDay('2026-11', 15, 3, 12)).toBe('2026-03-15')
  })

  it('goes back in the steps of the rhythm for a rare term', () => {
    expect(anchorFromDay('2026-02', 31, 2, 3)).toBe('2025-08-31')
    expect(anchorFromDay('2026-02', 31, 4, 3)).toBe('2026-01-31')
    expect(anchorFromDay('2026-02', 30, 2, 6)).toBe('2025-08-30')
  })

  it('uses the longest month when no due month has the day', () => {
    expect(anchorFromDay('2026-01', 31, 4, 12)).toBe('2026-04-30')
    expect(anchorFromDay('2026-02', 31, 2, 12)).toBe('2024-02-29')
  })

  it('adds no term between "Gilt ab" and the due month', () => {
    expect(anchorFromDay('2026-01', 31, 4, 3)).toBe('2026-04-30')
  })
})

describe('dayOfAnchor', () => {
  it('reads day and month of the first term', () => {
    expect(dayOfAnchor('2026-03-15')).toEqual({ day: 15, month: 3 })
  })
})
