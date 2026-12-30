import { usePlan } from '../../api/plan'
import { useSavingsPlans, type SavingRate } from '../../api/wealth'
import { currentMonth, shiftMonth } from '../../format'

/**
 * R80, R98: the Sparraten that stay on an account, so a new savings plan can invest them, with or without a saving goal.
 * They are read as they are next month, so one that starts or changes then shows its new terms; undefined while loading.
 */
export function useAccountRates(): SavingRate[] | undefined {
  const plans = useSavingsPlans().data
  const items = usePlan(shiftMonth(currentMonth(), 1)).data?.items
  if (!plans || !items) {
    return undefined
  }
  return items
    .filter((item) => item.group === 'SAVING' && !plans.some((p) => p.itemKey === item.itemKey))
    .map((item) => ({
      itemKey: item.itemKey,
      name: item.name,
      accountId: item.accountId,
      accountName: item.accountName,
      rate: Math.abs(item.amount),
      monthly: item.monthlyShare,
      rhythmUnit: item.rhythmUnit,
      rhythmCount: item.rhythmCount,
      anchorDate: item.anchorDate,
      changesFrom: item.validFrom.slice(0, 7) > currentMonth() ? item.validFrom.slice(0, 7) : null,
      next: null,
    }))
}
