import { type QueryClient, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import { invalidatePots } from './pots'
import type { SavingGoal, SavingGoalInput, SavingGoalPreview } from './types'

/** The Sparraten name their goal and follow it (R98), so the plan and its terms change too. */
function invalidateGoals(queryClient: QueryClient) {
  return Promise.all([
    invalidatePots(queryClient),
    ...['plan', 'terms', 'evaluation', 'transactions', 'month-closing', 'notifications'].map((key) =>
      queryClient.invalidateQueries({ queryKey: [key] }),
    ),
  ])
}

export function useSavingGoals() {
  return useQuery({ queryKey: ['saving-goals'], queryFn: () => request<SavingGoal[]>('/saving-goals') })
}

/** R98, R102: what the values of the window would leave free and what is needed per month; null asks nothing. */
export function useGoalPreview(input: (Omit<SavingGoalInput, 'name'> & { id: number | null }) | null) {
  return useQuery({
    queryKey: ['saving-goals', 'preview', input],
    enabled: input !== null,
    queryFn: () => request<SavingGoalPreview>('/saving-goals/preview', { method: 'POST', body: JSON.stringify(input) }),
    placeholderData: (previous) => previous,
  })
}

export function useCreateSavingGoal() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: SavingGoalInput) => request<SavingGoal>('/saving-goals', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}

export function useUpdateSavingGoal() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, input }: { id: number; input: SavingGoalInput }) =>
      request<SavingGoal>(`/saving-goals/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}

/** R98: its money is free again; its Sparraten go on without a goal. */
export function useDeleteSavingGoal() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) =>
      request<{ freed: number; accountName: string | null }>(`/saving-goals/${id}`, { method: 'DELETE' }),
    onSuccess: () => invalidateGoals(queryClient),
  })
}
