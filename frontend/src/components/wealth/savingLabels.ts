import type { WealthLevel } from '../../api/types'
import type { AsideRate, NextState, PlanRun, SavingsPlan } from '../../api/wealth'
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

/** R69: how often and between which accounts a Sparrate that is only set aside moves its money. */
export function asideLabel(rate: AsideRate): string {
  return `${rhythmLabel(rate.rhythmUnit, rate.rhythmCount)} · ${rate.accountName} → ${rate.targetAccountName ?? 'nicht in der App'}`
}

function dayLabel({ rhythmUnit, anchorDate }: Pick<NextState, 'rhythmUnit' | 'anchorDate'>): string {
  if (anchorDate === null) {
    return ''
  }
  return rhythmUnit === 'WEEK' ? `am ${WEEKDAYS[weekdayOf(anchorDate) - 1]}` : `am ${dayOfAnchor(anchorDate).day}.`
}
