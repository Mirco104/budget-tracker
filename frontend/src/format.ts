// Display formatting and input parsing only. No business rules here (see CLAUDE.md).

const EMPTY = '–'

const euro = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' })


/** Intl writes a negative number with a hyphen; the app uses the minus sign everywhere, like formatSigned. */
function withMinus(text: string): string {
  return text.replace('-', '−')
}

export function formatEuro(value: number | null): string {
  return value === null ? EMPTY : withMinus(euro.format(value))
}


/** "+12,00 €" for income, "−12,00 €" for expenses, "0,00 €" without a sign (e.g. a day of transfers, R27). */
export function formatSigned(value: number): string {
  if (value === 0) {
    return euro.format(0)
  }
  return `${value > 0 ? '+' : '−'}${euro.format(Math.abs(value))}`
}

const decimal = new Intl.NumberFormat('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** For table cells: the unit (€) is in the column header, which saves width on narrow screens. */
export function formatAmount(value: number | null): string {
  return value === null ? EMPTY : decimal.format(value)
}

const wholeNumber = new Intl.NumberFormat('de-DE', { maximumFractionDigits: 0 })

/** For chart axes: whole numbers without unit ("1.914"). */
export function formatWholeNumber(value: number): string {
  return withMinus(wholeNumber.format(value))
}


const monthName = new Intl.DateTimeFormat('de-DE', { month: 'long', year: 'numeric' })

/** "2026-11" -> "November 2026" */
export function formatMonth(month: string): string {
  const [year, monthNumber] = month.split('-').map(Number)
  return monthName.format(new Date(year, monthNumber - 1, 1))
}

const shortMonthName = new Intl.DateTimeFormat('de-DE', { month: 'short', year: 'numeric' })

/** "2026-09" -> "Sept. 2026", for narrow table columns */
export function formatMonthShort(month: string): string {
  const [year, monthNumber] = month.split('-').map(Number)
  return shortMonthName.format(new Date(year, monthNumber - 1, 1))
}

const monthOnly = new Intl.DateTimeFormat('de-DE', { month: 'long' })
const shortMonthOnly = new Intl.DateTimeFormat('de-DE', { month: 'short' })

/** "2026-10" -> "Oktober", or "Okt." with short, where the year is clear from the page */
export function formatMonthName(month: string, short = false): string {
  const [year, monthNumber] = month.split('-').map(Number)
  return (short ? shortMonthOnly : monthOnly).format(new Date(year, monthNumber - 1, 1))
}

export function formatDate(isoDate: string): string {
  const [year, month, day] = isoDate.split('-')
  return `${day}.${month}.${year}`
}

const dayName = new Intl.DateTimeFormat('de-DE', { day: 'numeric', month: 'long' })

/** "2026-12-15" -> "15. Dezember", where the year is clear from the page */
export function formatDayName(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  return dayName.format(new Date(year, month - 1, day))
}

/** An ISO instant in local time, e.g. "08.11.2026, 18:12". */
export function formatDateTime(isoInstant: string): string {
  return new Intl.DateTimeFormat('de-DE', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(isoInstant))
}

/**
 * R74: digits with an optional decimal part after a comma. A dot only separates thousands, before exactly three digits,
 * so "13.5" and "0.500" are no numbers.
 */
const GERMAN_NUMBER = /^(\d+|[1-9]\d{0,2}(\.\d{3})+)(,\d+)?$/

/** "1.234,567" -> 1234.567, also with "€" as in a copied amount; null for anything else, also below 0. */
export function parseDecimal(input: string): number | null {
  const text = input.trim().replace(/\s*€$/, '')
  return GERMAN_NUMBER.test(text) ? Number(text.replace(/\./g, '').replace(',', '.')) : null
}

/** Parses German amount input ("12,50", "1.234,5") into a number, or null if the format is invalid. */
export function parseAmountInput(input: string): number | null {
  // The app shows "−120,50 €", so a copied amount is read too
  const trimmed = input.trim().replace('−', '-')
  const value = /,\d{3}/.test(trimmed) ? null : parseDecimal(trimmed.replace(/^-/, ''))
  return value !== null && trimmed.startsWith('-') ? -value : value
}

function toMonthString(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`
}

export function currentMonth(): string {
  return toMonthString(new Date())
}

/** Date for a new booking: today in the current month, otherwise the first day of the month. */
export function bookingDateFor(month: string): string {
  const today = todayIso()
  return today.startsWith(month) ? today : `${month}-01`
}

/** E22: the day for a balance of a "YYYY-MM" month: its last day, today in the current month. */
export function balanceDateFor(month: string): string {
  const [year, m] = month.split('-').map(Number)
  const last = `${month}-${String(new Date(year, m, 0).getDate()).padStart(2, '0')}`
  const today = todayIso()
  return last > today ? today : last
}

/** Today as "YYYY-MM-DD" in local time. */
export function todayIso(): string {
  const today = new Date()
  return `${toMonthString(today)}-${String(today.getDate()).padStart(2, '0')}`
}

/** Moves a "YYYY-MM" month by delta months, across year boundaries. */
export function shiftMonth(month: string, delta: number): string {
  const [year, monthNumber] = month.split('-').map(Number)
  return toMonthString(new Date(year, monthNumber - 1 + delta, 1))
}

/** "DE89 3704 0044 0532 0130 00": an IBAN in groups of four, for display only. */
export function formatIban(iban: string): string {
  return iban.replace(/(.{4})(?=.)/g, '$1 ')
}

const percent = new Intl.NumberFormat('de-DE', { minimumFractionDigits: 0, maximumFractionDigits: 1 })

/** 28.7 -> "28,7 %", 5 -> "5 %"; the value is already a percentage from the backend. */
export function formatPercent(value: number | null): string {
  return value === null ? EMPTY : `${percent.format(value)} %`
}

const euroWhole = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR', maximumFractionDigits: 0 })

/** Section 28, as in the mockup: tiles and charts of the wealth part show whole euros ("12.345 €"). */
export function formatEuroWhole(value: number | null): string {
  return value === null ? EMPTY : withMinus(euroWhole.format(value))
}

/** "+1.234 €" or "−1.234 €" in whole euros, "0 €" without a sign. */
export function formatSignedWhole(value: number): string {
  if (Math.round(value) === 0) {
    return euroWhole.format(0)
  }
  return `${value > 0 ? '+' : '−'}${euroWhole.format(Math.abs(value))}`
}

/** "+6,8 %" or "−2,1 %"; the value is already a percentage from the backend. */
export function formatSignedPercent(value: number | null): string {
  if (value === null) {
    return EMPTY
  }
  return `${value >= 0 ? '+' : '−'}${percent.format(Math.abs(value))} %`
}
