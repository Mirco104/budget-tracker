import type { ForecastTerm } from '../../api/types'
import { formatEuro, formatMonth, todayIso } from '../../format'

// Section 31: small helpers of the forecast of the accounts; every number comes from the backend

/** A term ticked off on the page Konten: it stays struck through until the page changes (R104). */
export interface TickedTerm {
  accountId: number
  side: 'incoming' | 'outgoing'
  term: ForecastTerm
}

export function sameTerm(a: ForecastTerm, b: ForecastTerm): boolean {
  return a.itemId !== null && a.itemId === b.itemId && a.date === b.date
}

/** R98 "monatlich erforderlich"; without an amount no whole month is left. */
export function neededText(needed: number | null, targetDate: string): string {
  const until = `bis ${formatMonth(targetDate.slice(0, 7))}`
  return needed !== null ? `${formatEuro(needed)} monatlich erforderlich ${until}` : targetDate < todayIso() ? 'Zieldatum überschritten' : until
}
