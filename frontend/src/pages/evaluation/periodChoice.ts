import { useState } from 'react'
import { currentMonth, formatMonth, shiftMonth } from '../../format'

type Preset = 'last3' | 'last6' | 'last12' | 'lastYear' | 'thisYear' | 'custom'

export interface MonthPeriod {
  from: string
  to: string
}

const MONTH_PATTERN = /^\d{4}-(0[1-9]|1[0-2])$/

/** The quick choices around the current month; the period always ends before it (R14). */
function presets(current: string): { value: Preset; label: string; period: MonthPeriod | null }[] {
  const last = shiftMonth(current, -1)
  const year = Number(current.slice(0, 4))
  const list: { value: Preset; label: string; period: MonthPeriod | null }[] = [
    { value: 'last3', label: 'Letzte 3 Monate', period: { from: shiftMonth(current, -3), to: last } },
    { value: 'last6', label: 'Letzte 6 Monate', period: { from: shiftMonth(current, -6), to: last } },
    { value: 'last12', label: 'Letzte 12 Monate', period: { from: shiftMonth(current, -12), to: last } },
    { value: 'lastYear', label: `Jahr ${year - 1}`, period: { from: `${year - 1}-01`, to: `${year - 1}-12` } },
  ]
  // In January this year has no completed month yet
  if (current.slice(5) !== '01') {
    list.push({ value: 'thisYear', label: `${year} bisher`, period: { from: `${year}-01`, to: last } })
  }
  list.push({ value: 'custom', label: 'Zeitraum …', period: null })
  return list
}

/** Months from one month to another, both included (display only). */
export function monthCount(period: MonthPeriod): number {
  const [fromYear, fromMonth] = period.from.split('-').map(Number)
  const [toYear, toMonth] = period.to.split('-').map(Number)
  return (toYear - fromYear) * 12 + (toMonth - fromMonth) + 1
}

export function periodLabel(period: MonthPeriod): string {
  return period.from === period.to ? formatMonth(period.from) : `${formatMonth(period.from)} – ${formatMonth(period.to)}`
}

export type PeriodChoice = ReturnType<typeof usePeriodChoice>

/** R41: the chosen period of Rückblick, Ausgaben and Kategorien; it stays while switching between them. */
export function usePeriodChoice() {
  const current = currentMonth()
  const choices = presets(current)
  const [preset, setPreset] = useState<Preset>('last12')
  const [custom, setCustom] = useState<MonthPeriod>(() => choices[2].period as MonthPeriod)
  const period = preset === 'custom' ? custom : (choices.find((c) => c.value === preset)?.period as MonthPeriod)
  const complete = MONTH_PATTERN.test(period.from) && MONTH_PATTERN.test(period.to)

  function choose(next: Preset) {
    if (next === 'custom' && preset !== 'custom') {
      // Starts with the period shown so far
      setCustom(period)
    }
    setPreset(next)
  }

  return { current, choices, preset, custom, setCustom, period, complete, choose }
}

/** The counted months of the period, the newest first: the last n months up to "Bis" (display only). */
export function countedMonths(period: MonthPeriod, months: number): string[] {
  return Array.from({ length: months }, (_, index) => shiftMonth(period.to, -index))
}
