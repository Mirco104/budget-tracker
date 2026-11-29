import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import type { Device } from './types'

/** US45: the devices that stay signed in; current is this one. */
export function fetchDevices(): Promise<Device[]> {
  return request<Device[]>('/account/devices')
}

export function signOutDevice(id: number): Promise<void> {
  return request<void>(`/account/devices/${id}`, { method: 'DELETE' })
}

export function signOutOtherDevices(): Promise<void> {
  return request<void>('/account/devices/sign-out-others', { method: 'POST' })
}

export function useDevices() {
  return useQuery({ queryKey: ['devices'], queryFn: fetchDevices })
}

function useInvalidateDevices() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: ['devices'] })
}

export function useSignOutDevice() {
  const onSuccess = useInvalidateDevices()
  return useMutation({ mutationFn: signOutDevice, onSuccess })
}

export function useSignOutOtherDevices() {
  const onSuccess = useInvalidateDevices()
  return useMutation({ mutationFn: signOutOtherDevices, onSuccess })
}
