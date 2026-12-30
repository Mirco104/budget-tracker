import { type QueryClient, useQuery } from '@tanstack/react-query'
import { request } from './client'
import type { PotChoices } from './types'

/**
 * What reserves money or pays from it changes the stand of the saving goals and reserves, and with it the forecast of the
 * accounts, the page Sparen and the overview. Every change of a booking, a term or the plan calls it.
 */
export function invalidatePots(queryClient: QueryClient) {
  return Promise.all(
    ['saving-goals', 'pots', 'accounts', 'savings-plans', 'dashboard', 'reserves'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })),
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
