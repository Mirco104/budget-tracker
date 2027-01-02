import { usePlan } from '../../api/plan'
import { useSavingsPlans, type SavingRate } from '../../api/wealth'
import { currentMonth, shiftMonth } from '../../format'

/**
 * R80, R98: the Sparraten that stay on an account, so a new savings plan can invest them, with or without a saving goal.
 * They are those of the current month as they are now (#358); one that only starts later comes once it runs, and one that
 * ends this month is not offered. undefined while loading.
 */
export function useAccountRates(): SavingRate[] | undefined {
  const month = currentMonth()
  const plans = useSavingsPlans().data
  const items = usePlan(month).data?.items
  const later = usePlan(shiftMonth(month, 1)).data?.items
  if (!plans || !items || !later) {
    return undefined
  }
  return items
    .filter(
      (item) =>
        item.group === 'SAVING' &&
        later.some((l) => l.itemKey === item.itemKey) &&
        !plans.some((p) => p.itemKey === item.itemKey),
    )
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
      // The backend decides from when a change counts; the window names it only for a savings plan
      changesFrom: null,
      next: null,
    }))
}
