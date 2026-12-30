import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import { invalidatePots } from './pots'
import type { AccountForecast, AccountGroup, BalanceLine, LowerLimitMode, ReconcileResult, ReserveMode } from './types'

/** Accounts by role with their app balance (P11). */
export function useAccounts() {
  return useQuery({ queryKey: ['accounts'], queryFn: () => request<AccountGroup[]>('/accounts') })
}

/** R100 to R103: the accounts today and at the end of the month; refreshed with every change of ['accounts']. */
export function useAccountForecast() {
  return useQuery({ queryKey: ['accounts', 'forecast'], queryFn: () => request<AccountForecast>('/accounts/forecast') })
}

/** P11: stores the balance from the bank and returns the difference to the app balance (not booked). */
export function useReconcile() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ accountId, date, amount }: { accountId: number; date: string; amount: number }) =>
      request<ReconcileResult>(`/bank-accounts/${accountId}/balances`, {
        method: 'POST',
        body: JSON.stringify({ date, amount }),
      }),
    // E22: the Auswertung counts from the balances too, and the wealth part (R55)
    onSuccess: () =>
      Promise.all(['accounts', 'evaluation', 'wealth', 'pots', 'saving-goals', 'notifications'].map((key) => queryClient.invalidateQueries({ queryKey: [key] }))),
  })
}

/** P8: links the reserve pot of a rare item to a savings account, or unlinks it with null. */
export function useLinkReserve() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ itemId, accountId, mode }: { itemId: number; accountId: number | null; mode?: ReserveMode }) =>
      request<unknown>(`/planned-items/${itemId}/reserve-account`, {
        method: 'PUT',
        body: JSON.stringify(mode ? { accountId, mode } : { accountId }),
      }),
    onSuccess: () =>
      Promise.all([
        invalidatePots(queryClient),
        queryClient.invalidateQueries({ queryKey: ['plan'] }),
      ]),
  })
}

/** P12 (27h): sets the lower limit of an account; amount only for CUSTOM. */
export function useSetLowerLimit() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ accountId, mode, amount }: { accountId: number; mode: LowerLimitMode; amount: number | null }) =>
      request<unknown>(`/bank-accounts/${accountId}/lower-limit`, {
        method: 'PUT',
        body: JSON.stringify({ mode, amount }),
      }),
    onSuccess: () =>
      Promise.all(['accounts', 'notifications'].map((key) => queryClient.invalidateQueries({ queryKey: [key] }))),
  })
}

/**
 * Ticket #135: the balances from the bank of an account, newest first; refreshed with every change of ['accounts'].
 * Without an account (a new one) nothing is loaded.
 */
export function useBalanceHistory(accountId: number | null) {
  return useQuery({
    queryKey: ['accounts', 'balances', accountId],
    queryFn: () => request<BalanceLine[]>(`/bank-accounts/${accountId}/balances`),
    enabled: accountId !== null,
  })
}

/** Ticket #135: deletes a wrong balance from the bank; the app balance then counts from the one before (P11). */
export function useDeleteBalance() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ accountId, balanceId }: { accountId: number; balanceId: number }) =>
      request<unknown>(`/bank-accounts/${accountId}/balances/${balanceId}`, { method: 'DELETE' }),
    onSuccess: () =>
      Promise.all(
        ['accounts', 'bank-accounts', 'notifications', 'month-closing', 'evaluation', 'wealth', 'pots', 'saving-goals'].map((key) =>
          queryClient.invalidateQueries({ queryKey: [key] }),
        ),
      ),
  })
}

/** R36 (stage 2): variable spending of a month from the balances on its last day; amount null without one. */
export interface VariableFromBalance {
  amount: number | null
  moreThanExpected: boolean
  /** R36: the last balance in the month, null without one */
  date: string | null
  /** R36: the balance before the first one in the month, null without one */
  from: string | null
  accounts: number
  /** R36: the very first balance of an everyday account when it lies in the month (the start), else null */
  start: string | null
}

export function useVariableFromBalance(month: string, enabled: boolean) {
  return useQuery({
    queryKey: ['accounts', 'variable', month],
    queryFn: () => request<VariableFromBalance>(`/accounts/variable?month=${month}`),
    enabled,
  })
}
