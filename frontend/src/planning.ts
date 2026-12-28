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

/**
 * The first term from "Am Tag" (1–31) and, for a rhythm over one month, "Fällig im" (1–12), in the year of the month
 * "Gilt ab". A day after the end of the month becomes its last day, as the backend does for the 31st (R12).
 */
export function anchorFromDay(validFrom: string, day: number, dueMonth: number | null): string {
  const year = Number(validFrom.slice(0, 4))
  const month = dueMonth === null ? validFrom : `${year}-${pad(dueMonth)}`
  return `${month}-${pad(Math.min(day, daysIn(month)))}`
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
 * today for a new item: a rhythm over several months or weeks stays in its step.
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
  while (anchorFromDay(month, day, null) < today) {
    month = shiftMonth(month, count)
  }
  return anchorFromDay(month, day, null)
}
