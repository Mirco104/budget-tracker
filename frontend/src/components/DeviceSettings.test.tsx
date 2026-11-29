import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Device } from '../api/types'
import { DeviceSettings } from './DeviceSettings'

const DEVICES: Device[] = [
  {
    id: 1,
    label: 'Chrome · Windows',
    createdAt: '2026-11-20T08:00:00Z',
    lastUsedAt: '2026-11-25T08:00:00Z',
    expiresAt: '2026-12-09T08:00:00Z',
    current: true,
  },
  {
    id: 2,
    label: 'Safari · iPhone',
    createdAt: '2026-11-10T08:00:00Z',
    lastUsedAt: '2026-11-24T08:00:00Z',
    expiresAt: '2026-12-08T08:00:00Z',
    current: false,
  },
]

function renderSettings(devices: Device[]) {
  const fetchMock = vi.fn<(url: string, init?: RequestInit) => Promise<Response>>((url, init) =>
    Promise.resolve(
      init?.method && init.method !== 'GET'
        ? new Response(null, { status: 204 })
        : new Response(JSON.stringify(url === '/api/account/devices' ? devices : []), { status: 200 }),
    ),
  )
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient()}>
      <DeviceSettings />
    </QueryClientProvider>,
  )
  return fetchMock
}

describe('DeviceSettings', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('lists the devices and marks this one', async () => {
    renderSettings(DEVICES)

    expect(await screen.findByText('Safari · iPhone')).toBeInTheDocument()
    expect(screen.getByText('Chrome · Windows')).toBeInTheDocument()
    expect(screen.getByText(/Dieses Gerät/)).toBeInTheDocument()
    expect(screen.getAllByText(/läuft ab am/)).toHaveLength(2)
  })

  it('signs out another device', async () => {
    const fetchMock = renderSettings(DEVICES)

    fireEvent.click(await screen.findByRole('button', { name: 'Safari · iPhone abmelden' }))

    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith('/api/account/devices/2', expect.objectContaining({ method: 'DELETE' })),
    )
  })

  it('signs out this device like the account menu', async () => {
    const fetchMock = renderSettings(DEVICES)

    fireEvent.click(await screen.findByRole('button', { name: 'Chrome · Windows abmelden' }))

    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith('/api/auth/logout', expect.objectContaining({ method: 'POST' })),
    )
  })

  it('signs out everywhere else after asking', async () => {
    const fetchMock = renderSettings(DEVICES)
    vi.spyOn(window, 'confirm').mockReturnValue(true)

    fireEvent.click(await screen.findByRole('button', { name: 'Auf allen anderen Geräten abmelden' }))

    expect(await screen.findByText('Alle anderen Geräte sind abgemeldet.')).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/account/devices/sign-out-others',
      expect.objectContaining({ method: 'POST' }),
    )
  })

  it('says when no device stays signed in', async () => {
    renderSettings([])

    expect(await screen.findByText('Kein Gerät bleibt angemeldet.')).toBeInTheDocument()
  })
})
