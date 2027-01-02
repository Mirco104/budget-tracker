import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, request } from './client'

/** Decision 130 (R67): a bank of the user; used when an account or an exemption order belongs to it. */
export interface Bank {
  id: number
  name: string
  /** R112: up to three characters and one of six colors (0 to 5). */
  shortName: string
  color: number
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

/** Decision 130: creates a bank and gives its id; a name that exists in another spelling gives the existing one. */
export function useAddBank() {
  const create = useCreateBank()
  async function add(name: string): Promise<number> {
    try {
      return (await create.mutateAsync(name.trim())).id
    } catch (e) {
      if (e instanceof ApiError && e.problem.status === 409 && e.problem.existingId != null) {
        return e.problem.existingId
      }
      throw e
    }
  }
  return { add, isPending: create.isPending }
}

/** What is missing stays; an empty short name goes by the name again (R112). */
export function useUpdateBank() {
  const onSuccess = useInvalidateBanks()
  return useMutation({
    mutationFn: ({ id, ...input }: { id: number; name: string; shortName?: string; color?: number }) =>
      request<Bank>(`/banks/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess,
  })
}
