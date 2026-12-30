import type { SavingsFlow } from '../../api/wealth'
import { limitSlices, seriesColor, type RingSlice } from './wealthHelpers'

/**
 * R106 "Kuchen": what is saved in the month by savings plan and Sparrate, a Sparrate with its goal if it has one;
 * reserves are not saved, so they are left out.
 */
export function savingSlices(flow: Pick<SavingsFlow, 'planList' | 'accountList'>): RingSlice[] {
  const rates = flow.accountList.map(({ name, goalName, monthly }) => ({
    name: goalName === null || goalName === name ? name : `${name} · ${goalName}`,
    monthly,
  }))
  const slices = [...flow.planList, ...rates]
    .map((item, index) => ({ label: item.name, value: item.monthly, color: seriesColor(index) }))
    .sort((a, b) => b.value - a.value)
  return limitSlices(slices, 'Sparraten')
}
