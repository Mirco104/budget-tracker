import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import { invalidatePots } from './pots'
import type { Transaction, TransactionInput } from './types'

export function fetchTransactions(month: string): Promise<Transaction[]> {
  return request<Transaction[]>(`/transactions?month=${encodeURIComponent(month)}`)
}

/** Entries from one day to another, both included ("YYYY-MM-DD", US26). */
export function fetchTransactionsBetween(from: string, to: string): Promise<Transaction[]> {
  return request<Transaction[]>(`/transactions?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`)
}

/** Ticket #238: one booking, e.g. the counterpart of a transfer. */
export function fetchTransaction(id: number): Promise<Transaction> {
  return request<Transaction>(`/transactions/${id}`)
}

export function createTransaction(input: TransactionInput): Promise<Transaction> {
  return request<Transaction>('/transactions', { method: 'POST', body: JSON.stringify(input) })
}

export function updateTransaction(id: number, input: TransactionInput): Promise<Transaction> {
  return request<Transaction>(`/transactions/${id}`, { method: 'PUT', body: JSON.stringify(input) })
}

export function deleteTransaction(id: number): Promise<void> {
  return request<void>(`/transactions/${id}`, { method: 'DELETE' })
}

export function useTransactions(month: string) {
  return useQuery({ queryKey: ['transactions', month], queryFn: () => fetchTransactions(month) })
}

/** 27f4: the first and the last day of the user's bookings (null without one), for the quick choice "Gesamt". */
export function useTransactionRange(enabled = true) {
  return useQuery({
    // Under 'transactions', so every change of a booking refreshes it
    queryKey: ['transactions', 'range'],
    queryFn: () => request<{ from: string | null; to: string | null }>('/transactions/range'),
    enabled,
  })
}

export function useTransactionsBetween(from: string, to: string, enabled = true) {
  return useQuery({
    queryKey: ['transactions', 'period', from, to],
    queryFn: () => fetchTransactionsBetween(from, to),
    enabled,
  })
}

// A change can move a transaction between months, so all months are refreshed.
function useInvalidateAfterChange() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: ['transactions'] }),
      // A booking may fulfil a term, bring money to a depot or change the stand of a goal or reserve
      queryClient.invalidateQueries({ queryKey: ['terms'] }),
      invalidatePots(queryClient),
    ])
}

export function useCreateTransaction() {
  const onSuccess = useInvalidateAfterChange()
  return useMutation({ mutationFn: createTransaction, onSuccess })
}

export function useUpdateTransaction() {
  const onSuccess = useInvalidateAfterChange()
  return useMutation({
    mutationFn: ({ id, input }: { id: number; input: TransactionInput }) => updateTransaction(id, input),
    onSuccess,
  })
}

export function useDeleteTransaction() {
  const onSuccess = useInvalidateAfterChange()
  return useMutation({ mutationFn: deleteTransaction, onSuccess })
}

/** Ticket #136: one category for several bookings; transfers and Sparen cannot be chosen (R27). */
export function categorizeTransactions(ids: number[], categoryId: number): Promise<Transaction[]> {
  return request<Transaction[]>('/transactions/categorize', {
    method: 'POST',
    body: JSON.stringify({ ids, categoryId }),
  })
}

export function useCategorizeTransactions() {
  const onSuccess = useInvalidateAfterChange()
  return useMutation({
    mutationFn: ({ ids, categoryId }: { ids: number[]; categoryId: number }) => categorizeTransactions(ids, categoryId),
    onSuccess,
  })
}

/** R102: a saving goal that gets smaller because the free money of its account is not enough. */
export interface GoalEffect {
  name: string
  amount: number
}

/** What saving the booking takes from the saving goals; transactionId null for a new one, input null asks nothing. */
export function useBookingEffect(transactionId: number | null, input: TransactionInput | null) {
  return useQuery({
    queryKey: ['pots', 'effect', transactionId, input],
    enabled: input !== null,
    queryFn: () =>
      request<GoalEffect[]>(`/transactions/effect${transactionId === null ? '' : `?transactionId=${transactionId}`}`, {
        method: 'POST',
        body: JSON.stringify(input),
      }),
    retry: false,
  })
}
