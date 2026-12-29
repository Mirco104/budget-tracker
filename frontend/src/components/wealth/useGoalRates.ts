import { useSavingGoals } from '../../api/goals'
import { usePlan } from '../../api/plan'
import type { SavingRate } from '../../api/wealth'
import { currentMonth } from '../../format'
import { anchorFromDay } from '../../planning'

/**
 * R80, decision 163: the Sparraten of the saving goals that a new savings plan can invest, without those that are
 * invested later already; undefined while loading.
 */
export function useGoalRates(): SavingRate[] | undefined {
  const goals = useSavingGoals().data
  const items = usePlan(currentMonth()).data?.items
  if (!goals || !items) {
    return undefined
  }
  return goals.flatMap(({ name, rate }) => {
    if (rate === null || rate.investedFrom !== null) {
      return []
    }
    // One that starts or changes later is not in the plan of this month, or with other terms
    const item = rate.changesFrom === null ? items.find((i) => i.itemKey === rate.itemKey) : undefined
    const monthly = rate.changesFrom !== null && rate.rhythmUnit === 'MONTH' && rate.rhythmCount === 1 && rate.day !== null
    return [
      {
        itemKey: rate.itemKey,
        name,
        accountId: rate.fromAccountId,
        accountName: item?.accountName ?? '',
        rate: rate.amount,
        monthly: rate.monthly,
        rhythmUnit: rate.rhythmUnit,
        rhythmCount: rate.rhythmCount,
        anchorDate: item?.anchorDate ?? (monthly ? anchorFromDay(rate.changesFrom!, rate.day!, null, 1) : null),
        changesFrom: rate.changesFrom,
        next: null,
      },
    ]
  })
}
