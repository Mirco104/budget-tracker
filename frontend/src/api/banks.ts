import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'

/** Decision 130 (R67): a bank of the user; used when an account or an exemption order belongs to it. */
export interface Bank {
  id: number
  name: string
  used: boolean
}

export function useBanks() {
  return useQuery({ queryKey: ['banks'], queryFn: () => request<Bank[]>('/banks') })
}

function useInvalidateBanks() {
  const queryClient = useQueryClient()
  // A bank's name shows on the accounts and on the tax page
  return () =>
    Promise.all(['banks', 'bank-accounts', 'accounts', 'tax'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })))
}

export function useCreateBank() {
  const onSuccess = useInvalidateBanks()
  return useMutation({
    mutationFn: (name: string) => request<Bank>('/banks', { method: 'POST', body: JSON.stringify({ name }) }),
    onSuccess,
  })
}

export function useRenameBank() {
  const onSuccess = useInvalidateBanks()
  return useMutation({
    mutationFn: ({ id, name }: { id: number; name: string }) =>
      request<Bank>(`/banks/${id}`, { method: 'PUT', body: JSON.stringify({ name }) }),
    onSuccess,
  })
}
