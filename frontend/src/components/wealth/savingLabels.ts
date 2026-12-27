import type { PlanRun } from '../../api/wealth'

// Section 29: the German texts of the page Sparen that several of its parts use

export function buyLabel(count: number): string {
  return count === 1 ? 'Kauf eintragen' : 'Käufe eintragen'
}

export function boughtMessage(count: number): string {
  return count === 1 ? 'Kauf eingetragen.' : `${count} Käufe eingetragen.`
}

/** The state of a run (R79); an open one says whether its money is in the depot already. */
export function runLabel(run: PlanRun): string {
  if (run.state === 'DONE') {
    return 'gekauft'
  }
  if (run.state === 'SKIPPED') {
    return 'ausgesetzt'
  }
  return run.inDepot ? 'im Depot' : 'zu bestätigen'
}
