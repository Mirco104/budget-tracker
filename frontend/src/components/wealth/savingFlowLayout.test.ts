import { describe, expect, it } from 'vitest'
import { flowLayout, type FlowGroup } from './savingFlowLayout'

const leaf = (name: string, value: number) => ({ name, value, color: 'var(--saving)' })

const GROUPS: FlowGroup[] = [
  { name: 'Sparplan ETF', color: 'var(--primary)', leaves: [leaf('Welt-ETF', 250), leaf('Anleihen', 5), leaf('offen', 0)] },
  { name: 'Sparplan Krypto', color: 'var(--primary)', leaves: [leaf('Bitcoin', 108.33)] },
  { name: 'Ohne Betrag', color: 'var(--primary)', leaves: [leaf('nichts', 0)] },
  { name: 'Zur Seite legen', color: 'var(--saving)', leaves: [leaf('Tagesgeld', 150), leaf('Notgroschen', 100)] },
]

describe('flowLayout', () => {
  it.each([300, 1000])('never crosses two bands at a width of %i', (width) => {
    const layout = flowLayout(GROUPS, width)

    for (const column of [layout.bands.filter((b) => b.from[0] < 20), layout.bands.filter((b) => b.from[0] >= 20)]) {
      column.slice(1).forEach((band, i) => {
        // The next band starts and ends below the one before
        expect(band.from[1]).toBeGreaterThanOrEqual(column[i].from[1] + column[i].height - 0.001)
        expect(band.to[1]).toBeGreaterThanOrEqual(column[i].to[1] + column[i].height - 0.001)
      })
    }
  })

  it('leaves out what has no amount and keeps the order', () => {
    const layout = flowLayout(GROUPS, 1000)

    expect(layout.groups.map((g) => g.name)).toEqual(['Sparplan ETF', 'Sparplan Krypto', 'Zur Seite legen'])
    expect(layout.leaves.map((l) => l.name)).toEqual(['Welt-ETF', 'Anleihen', 'Bitcoin', 'Tagesgeld', 'Notgroschen'])
    expect(layout.root.value).toBeCloseTo(613.33)
  })

  it.each([300, 700, 1100])('leaves two lines for every name and stays inside a width of %i', (width) => {
    const layout = flowLayout(GROUPS, width)
    const middles = layout.leaves.map((l) => l.y + l.height / 2)

    middles.slice(1).forEach((y, i) => expect(y - middles[i]).toBeGreaterThanOrEqual(49.9))
    layout.leaves.forEach((l) => expect(l.x + 18 + l.labelWidth).toBeLessThanOrEqual(width))
  })
})
