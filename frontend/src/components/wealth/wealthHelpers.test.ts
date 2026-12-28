import { describe, expect, it } from 'vitest'
import { parseDecimal } from '../../format'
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

  it.each([['12,5', 12.5], ['1.234,567', 1234.567], ['6.400', 6400], ['1234', 1234], ['0,00042', 0.00042]])('parses %s', (input, expected) => {
    expect(parseDecimal(input)).toBe(expected)
  })

  // R74: a dot is no decimal point
  it.each(['13.5', '6400.50', '0.500', '1.23', '1234.567', '1.2345', '12,', ',5', ''])('refuses %s', (input) => {
    expect(parseDecimal(input)).toBeNull()
  })
})
