import { describe, expect, it } from 'vitest'
import { savingSlices } from './savingPie'

describe('savingSlices', () => {
  it('has a slice per savings plan and Sparrate, the largest first, none without an amount', () => {
    const slices = savingSlices({
      planList: [{ itemKey: 'k-1', name: 'Welt', monthly: 100, parts: [], open: 0 }],
      goalList: [{ id: 1, name: 'Tagesgeld', monthly: 150 }, { id: 2, name: 'Urlaub', monthly: 0 }],
    })

    expect(slices).toEqual([
      { label: 'Tagesgeld', value: 150, color: 'var(--alloc-2)' },
      { label: 'Welt', value: 100, color: 'var(--alloc-1)' },
    ])
  })
})
