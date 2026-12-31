import type { WealthLevel } from '../../api/types'
import type { FlowRate, NextState, PlanRun, SavingsPlan } from '../../api/wealth'
import { formatEuro } from '../../format'
import { rhythmLabel } from '../../labels'
import { dayOfAnchor, weekdayOf } from '../../planning'

// Section 29: the German texts of the page Sparen that several of its parts use

export const WEEKDAYS = ['Montag', 'Dienstag', 'Mittwoch', 'Donnerstag', 'Freitag', 'Samstag', 'Sonntag']

export function buyLabel(count: number): string {
  return count === 1 ? 'Kauf eintragen' : 'Käufe eintragen'
}

export function boughtMessage(count: number): string {
  return count === 1 ? 'Kauf eingetragen.' : `${count} Käufe eingetragen.`
}

/** The state of a run (R79); an open one says whether its money is in the depot already. Below Käufe only the transfer counts. */
export function runLabel(run: PlanRun, level: WealthLevel): string {
  if (run.state === 'SKIPPED') {
    return 'ausgesetzt'
  }
  if (level !== 'TRADES' && run.transferred !== null) {
    return 'umgebucht'
  }
  if (run.state === 'DONE') {
    return 'gekauft'
  }
  return run.inDepot ? 'im Depot' : 'zu bestätigen'
}

/**
 * R80: only what is different from the next month on, e.g. "400,00 € monatlich · am 28."; null when that is only the
 * split and the precision shows none (R83).
 */
export function nextLabel(plan: SavingsPlan, next: NextState, showsSplit: boolean): string | null {
  const rhythm = rhythmLabel(next.rhythmUnit, next.rhythmCount)
  const parts: string[] = []
  if (next.rate !== plan.rate || rhythm !== rhythmLabel(plan.rhythmUnit, plan.rhythmCount)) {
    parts.push(`${formatEuro(next.rate)} ${rhythm}`)
  }
  const day = dayLabel(next)
  if (day !== '' && day !== dayLabel(plan)) {
    parts.push(day)
  }
  if (next.accountId !== plan.accountId || next.depotAccountId !== plan.depotAccountId) {
    parts.push(next.depotName ? `${next.accountName} → ${next.depotName}` : next.accountName)
  }
  return parts.length > 0 ? parts.join(' · ') : showsSplit ? 'andere Aufteilung' : null
}

/** The reserves are grey next to the colors of the saving goals and savings plans. */
export const RESERVE_COLOR = 'var(--alloc-10)'

/** R106: "Girokonto → Tagesgeld · Auto" for a Sparrate that stays on an account. */
export function accountRateHint({ fromAccount, toAccount, goalName }: FlowRate): string {
  const way = `${fromAccount} → ${toAccount ?? 'nicht in der App'}`
  return goalName === null ? way : `${way} · ${goalName}`
}

/** "am 2." or "am Montag", empty without a rhythm. */
export function dayLabel({ rhythmUnit, anchorDate }: Pick<NextState, 'rhythmUnit' | 'anchorDate'>): string {
  if (anchorDate === null) {
    return ''
  }
  return rhythmUnit === 'WEEK' ? `am ${WEEKDAYS[weekdayOf(anchorDate) - 1]}` : `am ${dayOfAnchor(anchorDate).day}.`
}
