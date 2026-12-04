import type { ProblemDetail } from './types'

export const SERVER_ERROR = 'Etwas ist schiefgelaufen. Bitte versuche es noch einmal.'

export class ApiError extends Error {
  readonly problem: ProblemDetail

  constructor(problem: ProblemDetail) {
    // Ticket #147: an unexpected server error has no German text of its own
    const serverError = (problem.status ?? 0) >= 500 ? SERVER_ERROR : undefined
    super(problem.detail ?? serverError ?? problem.title ?? 'Unbekannter Fehler')
    this.problem = problem
  }
}

/** The token the backend puts in the XSRF-TOKEN cookie; writing calls send it back as a header (section 15). */
function csrfToken(): string | undefined {
  const cookie = document.cookie.split('; ').find((entry) => entry.startsWith('XSRF-TOKEN='))
  return cookie ? decodeURIComponent(cookie.slice('XSRF-TOKEN='.length)) : undefined
}

/**
 * US45: after a sign-in with the device token, sensitive calls answer 403 "confirm-required". The app registers a
 * handler that asks for the password or a passkey; true means confirmed, so the call is sent once more.
 */
type ConfirmHandler = () => Promise<boolean>
let confirmHandler: ConfirmHandler | null = null

export function setConfirmHandler(handler: ConfirmHandler | null): void {
  confirmHandler = handler
}

export const CONFIRM_REQUIRED = 'confirm-required'

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  try {
    return await send<T>(path, init)
  } catch (e) {
    if (e instanceof ApiError && e.problem.code === CONFIRM_REQUIRED && confirmHandler && (await confirmHandler())) {
      return send<T>(path, init)
    }
    throw e
  }
}

async function send<T>(path: string, init?: RequestInit): Promise<T> {
  const method = init?.method ?? 'GET'
  const token = method === 'GET' ? undefined : csrfToken()
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
      ...init,
      headers: {
        // A file upload sets its own multipart content type with the boundary
        ...(init?.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
        ...(token ? { 'X-XSRF-TOKEN': token } : {}),
        ...init?.headers,
      },
    })
  } catch {
    throw new ApiError({ detail: 'Der Server ist nicht erreichbar.' })
  }

  if (!response.ok) {
    const problem = (await response.json().catch(() => ({}))) as ProblemDetail
    throw new ApiError({ status: response.status, ...problem })
  }
  if (response.status === 204) {
    return undefined as T
  }
  return (await response.json()) as T
}

/** First field message of a 400, otherwise the problem detail (e.g. the 409 and 410 texts). */
export function errorText(error: unknown, fallback: string): string {
  if (error instanceof ApiError && error.problem.errors?.length) {
    return error.problem.errors[0].message
  }
  return error instanceof Error ? error.message : fallback
}
