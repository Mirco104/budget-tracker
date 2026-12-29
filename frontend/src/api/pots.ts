import { type QueryClient, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import type { PotAccount, PotChoices } from './types'

/**
 * Section 30: what sets money aside or pays from it changes the stand of the saving goals and reserves, and with it the
 * page Sparen and the overview. Every change of a booking, a term or the plan calls it.
 */
export function invalidatePots(queryClient: QueryClient) {
  return Promise.all(
    ['saving-goals', 'pots', 'savings-plans', 'dashboard', 'reserves'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })),
  )
}

/** R90, R91: the choices of "Bezahlt aus" and "Für" on a day; available leaves the named booking out. */
export function usePotChoices(date: string, transactionId: number | null, enabled = true) {
  return useQuery({
    queryKey: ['pots', 'choices', date, transactionId],
    enabled: enabled && date !== '',
    queryFn: () => {
      const params = new URLSearchParams({ date })
      if (transactionId !== null) {
        params.set('transactionId', String(transactionId))
      }
      return request<PotChoices>(`/pots/choices?${params}`)
    },
    // The choices of the day before stay until the new ones are there, so a chosen one does not flicker
    placeholderData: (previous) => previous,
  })
}

/** R94, R95: per account the parts set aside on it, and what another account has paid already. */
export function usePotAccounts(enabled = true) {
  return useQuery({ enabled, queryKey: ['pots', 'accounts'], queryFn: () => request<PotAccount[]>('/pots/accounts') })
}

/** R95: a refund goes from the account of the pots to the one that paid, a leftover to the account of its goal. */
export type PotSettlement =
  | { fromAccountId: number; toAccountId: number; book: boolean }
  | { accountId: number; action: 'TRANSFER' | 'KEEP'; kind: 'LEFTOVER' }

/** R95: "Umbuchung eintragen" or "Nicht nötig". */
export function useSettleRefund() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: PotSettlement) =>
      request<PotAccount[]>('/pots/refunds', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () =>
      Promise.all([
        invalidatePots(queryClient),
        ...['transactions', 'accounts', 'wealth', 'evaluation'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })),
      ]),
  })
}
