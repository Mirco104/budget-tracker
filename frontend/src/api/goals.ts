import { type QueryClient, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import { invalidatePots } from './pots'
import type { GoalEntry, SavedGoal, SavingGoal, SavingGoalInput } from './types'

/** A goal and its Sparrate are saved together (R87), so the plan and its terms change too. */
function invalidateGoals(queryClient: QueryClient) {
  return Promise.all([
    invalidatePots(queryClient),
    ...['plan', 'terms', 'past-terms', 'evaluation', 'transactions', 'month-closing', 'notifications'].map((key) =>
      queryClient.invalidateQueries({ queryKey: [key] }),
    ),
  ])
}

export function useSavingGoals() {
  return useQuery({ queryKey: ['saving-goals'], queryFn: () => request<SavingGoal[]>('/saving-goals') })
}

/** R88: what went in and out of a goal, newest first. */
export function useGoalHistory(id: number) {
  return useQuery({
    queryKey: ['saving-goals', 'history', id],
    queryFn: () => request<GoalEntry[]>(`/saving-goals/${id}/history`),
  })
}

export function useCreateSavingGoal() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: SavingGoalInput) => request<SavedGoal>('/saving-goals', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}

export function useUpdateSavingGoal() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, input }: { id: number; input: SavingGoalInput }) =>
      request<SavedGoal>(`/saving-goals/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}

/** R88 "Stand ändern". */
export function useSetGoalStand() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, amount }: { id: number; amount: number }) =>
      request<unknown>(`/saving-goals/${id}/stand`, { method: 'PUT', body: JSON.stringify({ amount }) }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}

/** R96: its money is free again and its Sparrate ends. */
export function useDeleteSavingGoal() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) =>
      request<{ freed: number; accountName: string | null }>(`/saving-goals/${id}`, { method: 'DELETE' }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}
