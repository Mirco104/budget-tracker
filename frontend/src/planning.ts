import type { RhythmUnit } from './api/types'
import { shiftMonth } from './format'

// Input helpers for the planning page (CLAUDE.md: input helpers are allowed). The backend stores the rhythm as unit,
// count and the date of the first term (section 19.3); the dialog asks for "Am Tag" and "Fällig im" instead.

/** Days in a month ("YYYY-MM"). */
function daysIn(month: string): number {
  const [year, m] = month.split('-').map(Number)
  return new Date(year, m, 0).getDate()
}

function pad(value: number): string {
  return String(value).padStart(2, '0')
}

/** Every leap day pattern repeats within 8 years, also around 2100. */
const MONTHS_BACK = 96

/**
 * The first term from "Am Tag" (1–31) and, for a rhythm over one month, "Fällig im" (1–12), in the year of the month
 * "Gilt ab". The backend derives all terms from it (P5), so when that month does not have the day, the first term lies
 * some rhythm steps earlier, in a month that has it: the 31st then returns after a shorter month (R12). Terms before
 * "Gilt ab" do not count. If no due month has the day, the longest one is used.
 */
export function anchorFromDay(validFrom: string, day: number, dueMonth: number | null, count = 1): string {
  let month = dueMonth === null ? validFrom : `${validFrom.slice(0, 4)}-${pad(dueMonth)}`
  let best = month
  for (let back = count; day > daysIn(best) && back <= MONTHS_BACK; back += count) {
    month = shiftMonth(month, -count)
    if (month >= validFrom) {
      // An earlier first term would add a term between "Gilt ab" and "Fällig im"
      break
    }
    if (daysIn(month) > daysIn(best)) {
      best = month
    }
  }
  return `${best}-${pad(Math.min(day, daysIn(best)))}`
}

/** "Am Tag" and "Fällig im" of a stored first term, for the dialog. */
export function dayOfAnchor(anchor: string): { day: number; month: number } {
  return { day: Number(anchor.slice(8, 10)), month: Number(anchor.slice(5, 7)) }
}

/** The local date as "YYYY-MM-DD". */
function iso(date: Date): string {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function dateOf(isoDate: string): Date {
  const [year, month, day] = isoDate.split('-').map(Number)
  return new Date(year, month - 1, day)
}

/** 1 (Monday) to 7 (Sunday). */
export function weekdayOf(isoDate: string): number {
  return dateOf(isoDate).getDay() || 7
}

/**
 * The first term from today on for a day of the month (1–31) or a weekday (1–7). from is the first term so far, or
 * today for a new item: a rhythm over several months or weeks stays in its step. If its month does not have the day,
 * the term lies earlier so that the day returns (P5), unless that would add a term to the current month.
 */
export function nextTerm(unit: RhythmUnit, count: number, day: number, from: string, today: string): string {
  if (unit === 'WEEK') {
    const term = dateOf(from)
    term.setDate(term.getDate() + day - weekdayOf(from))
    while (iso(term) < today) {
      term.setDate(term.getDate() + 7 * count)
    }
    return iso(term)
  }
  let month = from.slice(0, 7)
  const termIn = (m: string) => `${m}-${pad(Math.min(day, daysIn(m)))}`
  while (termIn(month) < today) {
    month = shiftMonth(month, count)
  }
  return shiftMonth(month, -count) < today.slice(0, 7) ? anchorFromDay(month, day, null, count) : termIn(month)
}
