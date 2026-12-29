import { useSavingGoals } from '../../api/goals'
import { usePlan } from '../../api/plan'
import type { SavingRate } from '../../api/wealth'
import { currentMonth } from '../../format'

/** R80, decision 163: the Sparraten of the saving goals that a new savings plan can invest; undefined while loading. */
export function useGoalRates(): SavingRate[] | undefined {
  const goals = useSavingGoals().data
  const items = usePlan(currentMonth()).data?.items
  if (!goals || !items) {
    return undefined
  }
  return goals.flatMap(({ name, rate }) => {
    const item = rate && items.find((i) => i.itemKey === rate.itemKey)
    return item
      ? [
          {
            itemKey: item.itemKey,
            name,
            accountId: item.accountId,
            accountName: item.accountName,
            rate: rate.amount,
            monthly: rate.monthly,
            rhythmUnit: item.rhythmUnit,
            rhythmCount: item.rhythmCount,
            anchorDate: item.anchorDate,
            changesFrom: null,
            next: null,
          },
        ]
      : []
  })
}
