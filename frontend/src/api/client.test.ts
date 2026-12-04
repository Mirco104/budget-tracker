import { afterEach, describe, expect, it, vi } from 'vitest'
import { request, SERVER_ERROR, setConfirmHandler } from './client'

function respond(status: number, body: unknown) {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(body), { status })))
}

describe('request', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    setConfirmHandler(null)
  })

  // US45: a session from the device token confirms, then the call runs once more
  it('asks for a confirmation and repeats the call', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ status: 403, code: 'confirm-required', detail: 'Bitte bestätige, dass du es bist.' }), {
          status: 403,
        }),
      )
      .mockResolvedValueOnce(new Response(JSON.stringify({ ok: true }), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    const handler = vi.fn().mockResolvedValue(true)
    setConfirmHandler(handler)

    await expect(request('/account/export')).resolves.toEqual({ ok: true })
    expect(handler).toHaveBeenCalledTimes(1)
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('keeps the error when the confirmation is cancelled', async () => {
    respond(403, { status: 403, code: 'confirm-required', detail: 'Bitte bestätige, dass du es bist.' })
    setConfirmHandler(() => Promise.resolve(false))

    await expect(request('/account/export')).rejects.toThrow('Bitte bestätige, dass du es bist.')
  })

  it('does not ask for other forbidden calls', async () => {
    respond(403, { status: 403, detail: 'Die Anfrage ist nicht erlaubt.' })
    const handler = vi.fn().mockResolvedValue(true)
    setConfirmHandler(handler)

    await expect(request('/users')).rejects.toThrow('Die Anfrage ist nicht erlaubt.')
    expect(handler).not.toHaveBeenCalled()
  })

  it('shows an understandable text for an unexpected server error', async () => {
    respond(500, { timestamp: '2026-11-21T10:00:00Z', status: 500, error: 'Internal Server Error', path: '/api/auth/login' })
    await expect(request('/auth/login')).rejects.toThrow(SERVER_ERROR)
  })

  it('ignores the English title of a server error', async () => {
    respond(500, { title: 'Internal Server Error', status: 500 })
    await expect(request('/auth/login')).rejects.toThrow(SERVER_ERROR)
  })

  it('keeps the detail of the backend', async () => {
    respond(409, { title: 'Konflikt', status: 409, detail: 'Die Kategorie gibt es schon.' })
    await expect(request('/categories')).rejects.toThrow('Die Kategorie gibt es schon.')
  })
})
