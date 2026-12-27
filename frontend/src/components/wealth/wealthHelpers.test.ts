import { describe, expect, it } from 'vitest'
import { parseDecimal } from './labels'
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

describe('parseDecimal', () => {
  it('reads a copied amount and refuses anything else', () => {
    expect(parseDecimal('150,00 €')).toBe(150)
    expect(parseDecimal('1.000,00\u00a0€')).toBe(1000)
    expect(parseDecimal('−150,00 €')).toBeNull()
    expect(parseDecimal('150 EUR')).toBeNull()
  })
})
