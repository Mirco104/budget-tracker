/** Display helpers shared by the charts of the Auswertung; nothing here is a business rule. */

/**
 * Round ticks for a value axis from 0 (or a lower negative value) to max: steps of 1, 2, 2.5 or 5 times a power of ten,
 * at most five steps, e.g. 0, 500, 1.000, … 3.000 instead of 0, 700, 1.400, … 2.800.
 */
export function chartTicks(max: number, min = 0): number[] {
  const low = Math.min(0, min)
  const high = Math.max(0, max)
  const span = high - low
  if (span <= 0) {
    return [0]
  }
  const raw = span / 5
  const power = 10 ** Math.floor(Math.log10(raw))
  const step = [1, 2, 2.5, 5, 10].map((f) => f * power).find((s) => s >= raw) ?? 10 * power
  const ticks: number[] = []
  for (let t = Math.floor(low / step) * step; t < high + step; t += step) {
    ticks.push(Math.round(t * 100) / 100)
  }
  return ticks
}

/** The value axis of a chart with round ticks for the values given. */
export function valueAxis(values: (number | null | undefined)[]): { ticks: number[]; domain: [number, number] } {
  const numbers = values.filter((v): v is number => typeof v === 'number')
  // A little room above the largest value, so a line at it (e.g. a budget) does not vanish in the top grid line
  const ticks = chartTicks(Math.max(0, ...numbers) * 1.04, Math.min(0, ...numbers) * 1.04)
  return { ticks, domain: [ticks[0], ticks[ticks.length - 1]] }
}

/**
 * Tooltip "Einnahmen: 1.800,00 €" in the order of the bars, not sorted by name; colors from the theme, so the month
 * stays readable in light and dark mode (the default box is white and takes the page's text color).
 */
export const TOOLTIP = {
  separator: ': ',
  itemSorter: () => 0,
  contentStyle: {
    background: 'var(--surface)',
    border: '1px solid var(--line)',
    borderRadius: 12,
    boxShadow: 'var(--shadow)',
    fontSize: '0.85rem',
  },
  labelStyle: { color: 'var(--ink)', fontWeight: 600, marginBottom: 2 },
  cursor: { fill: 'var(--surface-2)', stroke: 'var(--line-strong)' },
} as const
