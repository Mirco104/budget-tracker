import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import { invalidatePots } from './pots'
import type { Term, Transaction } from './types'

/** Terms with their planned date from and to (ISO dates), with status (P5); due automatic entries are made first. */
export function fetchTerms(from: string, to: string): Promise<Term[]> {
  return request<Term[]>(`/terms?from=${from}&to=${to}`)
}

export function useTerms(from: string, to: string) {
  return useQuery({ queryKey: ['terms', from, to], queryFn: () => fetchTerms(from, to) })
}

/** R90: what a new expense is, for the preselection of "Bezahlt aus". */
export interface TermProbe {
  date: string
  amount: number
  description: string
  categoryId: number | null
}

/** R90: the term a new expense with these values would fulfil (P5); null without one. */
export function useTermMatch(probe: TermProbe | null) {
  return useQuery({
    queryKey: ['term-match', probe],
    enabled: probe !== null,
    queryFn: async () => {
      const p = probe as TermProbe
      const params = new URLSearchParams({ date: p.date, amount: String(p.amount), description: p.description })
      if (p.categoryId !== null) {
        params.set('categoryId', String(p.categoryId))
      }
      return (await request<Term | undefined>(`/terms/match?${params}`)) ?? null
    },
  })
}

/** P7: the term, optionally with another amount (without sign) and booking date. */
export interface PayInput {
  itemId: number
  date: string
  amount?: number
  bookingDate?: string
}

function termQuery(itemId: number, date: string): string {
  return `itemId=${itemId}&date=${date}`
}

// A tick-off books, so the lists and sums refresh as well
function useRefresh() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all([
      invalidatePots(queryClient),
      ...['terms', 'transactions'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })),
    ])
}

export function usePayTerm() {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: (input: PayInput) =>
      request<Transaction>('/terms/paid', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: refresh,
  })
}

export function useUnpayTerm() {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: ({ itemId, date }: { itemId: number; date: string }) =>
      request<void>(`/terms/paid?${termQuery(itemId, date)}`, { method: 'DELETE' }),
    onSuccess: refresh,
  })
}

export function useSkipTerm() {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: ({ itemId, date }: { itemId: number; date: string }) =>
      request<void>('/terms/skip', { method: 'POST', body: JSON.stringify({ itemId, date }) }),
    onSuccess: refresh,
  })
}

export function useUnskipTerm() {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: ({ itemId, date }: { itemId: number; date: string }) =>
      request<void>(`/terms/skip?${termQuery(itemId, date)}`, { method: 'DELETE' }),
    onSuccess: refresh,
  })
}
