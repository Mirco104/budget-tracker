// Display helpers of the wealth part (section 28, as in the mockup); no business rules.

import type { Depot } from '../../api/wealth'
import { formatDate, formatEuro } from '../../format'

export interface RingSlice {
  label: string
  value: number
  color: string
}

/** Series colors of the wealth part: the first ten, then a hue per further position. */
export function seriesColor(index: number): string {
  return index < 10 ? `var(--alloc-${index + 1})` : `hsl(${(index * 47 + 20) % 360} 42% 55%)`
}

/** As in the mockup: a class keeps its color, a risk class the color of its level, else the series colors. */
export const CLASS_COLORS: Record<string, string> = {
  'C:ETF': 'var(--alloc-1)',
  'C:STOCK': 'var(--alloc-5)',
  'C:BOND': 'var(--alloc-2)',
  'C:CRYPTO': 'var(--alloc-4)',
  'C:FUND': 'var(--alloc-8)',
  'C:COMMODITY': 'var(--alloc-7)',
  'C:PRIVATE_EQUITY': 'var(--alloc-6)',
  'C:OTHER': 'var(--alloc-9)',
  K: 'var(--alloc-10)',
  // Without a risk class (decision 141)
  N: 'var(--alloc-10)',
  'I:PROPERTY': 'var(--alloc-3)',
  'I:VEHICLE': 'var(--alloc-7)',
  'I:OTHER': 'var(--alloc-9)',
}

/** The largest slices and one grey "Weitere n …" for the rest, as in the mockup (at most 10). */
export function limitSlices(slices: RingSlice[], noun: string, limit = 10): RingSlice[] {
  const positive = slices.filter((s) => s.value > 0)
  if (positive.length <= limit) {
    return positive
  }
  const rest = positive.slice(limit)
  return [
    ...positive.slice(0, limit),
    { label: `Weitere ${rest.length} ${noun}`, value: rest.reduce((sum, s) => sum + s.value, 0), color: 'var(--line-strong)' },
  ]
}

/** The days ("YYYY-MM-DD", in order) that name a month on a time axis: the first of each month. */
export function monthTicks(days: string[]): string[] {
  return days.filter((day, index) => index === 0 || day.slice(0, 7) !== days[index - 1].slice(0, 7))
}

/** Positive values in the income color, negative ones in the warning color (as in the mockup). */
export function toneClass(value: number | null): string {
  return value === null || value >= 0 ? 'pos' : 'neg'
}

/** #300: without any price there is no performance to show (R60: the cost counts as value). */
export function withoutPrice(depots: Depot[]): boolean {
  const positions = depots.flatMap((d) => d.positions)
  return positions.length > 0 && !depots.some((d) => d.whole) && positions.every((p) => p.position.priceMissing)
}

/** #300: the day of the oldest price (R61) with the quote sources that are on; undefined without a price. */
export function priceNote(depots: Depot[], today: string, sources: string[]): string | undefined {
  const dates = depots.flatMap((d) => d.positions.flatMap((p) => p.position.priceDate ?? []))
  if (dates.length === 0) {
    return withoutPrice(depots) ? 'Kurs fehlt' : undefined
  }
  const oldest = dates.reduce((a, b) => (b < a ? b : a))
  return [`Kurse ${oldest === today ? 'von heute' : `vom ${formatDate(oldest)}`}`, ...sources].join(' · ')
}

/** What a depot consists of, on Vermögen and Konten: with Gesamtwert one value, else positions without the cash. */
export function depotContent(depot: Depot): string {
  return depot.whole
    ? 'Gesamtwert'
    : `${depot.positions.length} ${depot.positions.length === 1 ? 'Position' : 'Positionen'} · Guthaben ${formatEuro(depot.cash)} separat`
}
