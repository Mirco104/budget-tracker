import { describe, expect, it } from 'vitest'
import { paymentEffect } from './goalRate'

describe('paymentEffect (R90)', () => {
  it('pays at most what is there', () => {
    expect(paymentEffect(480, 680)).toEqual({ pays: 480, left: 200, budget: 0 })
    expect(paymentEffect(700.1, 680)).toEqual({ pays: 680, left: 0, budget: 20.1 })
    expect(paymentEffect(50, 0)).toEqual({ pays: 0, left: 0, budget: 50 })
  })
})
