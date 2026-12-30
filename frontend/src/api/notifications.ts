import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'

/** 27h (decision 65): a notification of the bell; only the fields of its kind are set. */
export interface AppNotification {
  key: string
  kind: 'LOWER_LIMIT' | 'PRICE_CHANGE' | 'OVERPLANNED' | 'BALANCE_DUE'
  month: string | null
  amount: number | null
  accountId: number | null
  accountName: string | null
  /** R103: from this day on below the limit, lowest is the lowest balance until the account is back above it. */
  from: string | null
  lowest: number | null
  limit: number | null
  itemId: number | null
  itemName: string | null
  oldAmount: number | null
  newAmount: number | null
}

/** P10: a past month with its leftover, the goal it was once assigned to (R99) and the change of each account. */
export interface MonthView {
  month: string
  leftover: number
  savingGoalName: string | null
  accounts: { accountId: number; name: string; change: number }[]
}

export function useNotifications() {
  return useQuery({
    queryKey: ['notifications'],
    queryFn: () => request<AppNotification[]>('/notifications'),
    refetchOnWindowFocus: true,
  })
}

/** What a dismissal or a price change touches. */
function useInvalidateAfterBell() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all(
      ['notifications', 'plan', 'accounts', 'savings-plans', 'dashboard', 'evaluation'].map((key) =>
        queryClient.invalidateQueries({ queryKey: [key] }),
      ),
    )
}

/** "Erledigt": the notification does not come back. */
export function useDismissNotification() {
  const onSuccess = useInvalidateAfterBell()
  return useMutation({
    mutationFn: (key: string) => request<void>('/notifications/done', { method: 'POST', body: JSON.stringify({ key }) }),
    onSuccess,
  })
}

/** P13 "Übernehmen": the item gets the new amount from this month on. */
export function useAcceptPriceChange() {
  const onSuccess = useInvalidateAfterBell()
  return useMutation({
    mutationFn: ({ itemId, amount }: { itemId: number; amount: number }) =>
      request<void>('/notifications/price-change', { method: 'POST', body: JSON.stringify({ itemId, amount }) }),
    onSuccess,
  })
}

export function useMonthView(month: string, enabled: boolean) {
  return useQuery({
    queryKey: ['month-closing', month],
    queryFn: () => request<MonthView>(`/month-closings/${month}`),
    enabled,
  })
}
