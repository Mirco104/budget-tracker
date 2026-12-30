import { describe, expect, it } from 'vitest'
import { savingSlices } from './savingPie'

describe('savingSlices', () => {
  it('has a slice per savings plan and Sparrate, the largest first, none without an amount', () => {
    const slices = savingSlices({
      planList: [{ itemKey: 'k-1', name: 'Welt', monthly: 100, parts: [], open: 0 }],
      accountList: [
        { itemKey: 'k-2', itemId: 2, name: 'Tagesgeld', monthly: 150, goalName: 'Auto', fromAccount: 'Girokonto', toAccount: 'Tagesgeld' },
        { itemKey: 'k-3', itemId: 3, name: 'Urlaub', monthly: 50, goalName: 'Urlaub', fromAccount: 'Girokonto', toAccount: 'Tagesgeld' },
        { itemKey: 'k-4', itemId: 4, name: 'Puffer', monthly: 0, goalName: null, fromAccount: 'Girokonto', toAccount: 'Tagesgeld' },
      ],
    })

    expect(slices).toEqual([
      { label: 'Tagesgeld · Auto', value: 150, color: 'var(--alloc-2)' },
      { label: 'Welt', value: 100, color: 'var(--alloc-1)' },
      { label: 'Urlaub', value: 50, color: 'var(--alloc-3)' },
    ])
  })
})
