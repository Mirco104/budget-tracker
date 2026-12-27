import { describe, expect, it } from 'vitest'
import { monthTicks } from './wealthHelpers'

describe('monthTicks', () => {
  it('names each month once, at its first point', () => {
    expect(monthTicks(['2025-12-27', '2025-12-31', '2026-01-31', '2026-02-28', '2026-02-28'])).toEqual([
      '2025-12-27',
      '2026-01-31',
      '2026-02-28',
    ])
  })
})
