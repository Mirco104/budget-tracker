import type { SavingsFlow } from '../../api/wealth'
import { limitSlices, seriesColor, type RingSlice } from './wealthHelpers'

/** R106 "Kuchen": what is saved in the month by savings plan and Sparrate; reserves are not saved, so they are left out. */
export function savingSlices(flow: Pick<SavingsFlow, 'planList' | 'goalList'>): RingSlice[] {
  const slices = [...flow.planList, ...flow.goalList]
    .map((item, index) => ({ label: item.name, value: item.monthly, color: seriesColor(index) }))
    .sort((a, b) => b.value - a.value)
  return limitSlices(slices, 'Sparraten')
}
