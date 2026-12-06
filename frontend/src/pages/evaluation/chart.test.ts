import { describe, expect, it } from 'vitest'
import { chartTicks, valueAxis } from './chart'

describe('chartTicks', () => {
  it('uses round steps instead of a fifth of the largest value', () => {
    expect(chartTicks(2700)).toEqual([0, 1000, 2000, 3000])
    expect(chartTicks(250)).toEqual([0, 50, 100, 150, 200, 250])
    expect(chartTicks(26000)).toEqual([0, 10000, 20000, 30000])
  })

  it('reaches below zero for a negative value', () => {
    expect(chartTicks(1500, -42.5)).toEqual([-500, 0, 500, 1000, 1500])
  })

  it('has a single tick without values', () => {
    expect(chartTicks(0)).toEqual([0])
  })
})

describe('valueAxis', () => {
  it('leaves room above a value that sits on a tick, so a budget line stays visible', () => {
    expect(valueAxis([192, 205, 250, null])).toEqual({ ticks: [0, 100, 200, 300], domain: [0, 300] })
  })
})
