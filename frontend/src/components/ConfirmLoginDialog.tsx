import { useEffect, useRef, useState, type FormEvent } from 'react'
import { confirmWithPassword } from '../api/auth'
import { errorText, setConfirmHandler } from '../api/client'
import { confirmWithPasskey, passkeyErrorText, passkeysSupported, usePasskeys } from '../api/passkeys'
import { Dialog } from './ui/Dialog'
import { PasswordInput } from './ui/PasswordInput'

interface Props {
  onConfirmed: () => void
  onCancel: () => void
}

/**
 * US45: after a sign-in with the device token, the export and the admin actions ask once for the password or a
 * passkey (decision 102 (7)). The call that asked runs again afterwards.
 */
export function ConfirmLoginDialog({ onConfirmed, onCancel }: Props) {
  const passkeys = usePasskeys()
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [pending, setPending] = useState(false)
  const withPasskey = passkeysSupported() && (passkeys.data?.length ?? 0) > 0

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (password === '') {
      setError('Bitte dein Passwort eingeben.')
      return
    }
    setError(null)
    setPending(true)
    try {
      await confirmWithPassword(password)
      onConfirmed()
    } catch (e) {
      setPassword('')
      setError(errorText(e, 'Bestätigen fehlgeschlagen.'))
    } finally {
      setPending(false)
    }
  }

  async function handlePasskey() {
    setError(null)
    setPending(true)
    try {
      await confirmWithPasskey()
      onConfirmed()
    } catch (e) {
      setError(passkeyErrorText(e, 'Bestätigen fehlgeschlagen.'))
    } finally {
      setPending(false)
    }
  }

  return (
    <Dialog title="Bitte bestätige, dass du es bist" onClose={onCancel}>
      <form className="stacked-form" aria-label="Anmeldung bestätigen" noValidate onSubmit={handleSubmit}>
        <p className="hint">
          Du bist über „Auf diesem Gerät angemeldet bleiben“ angemeldet. Für diese Aktion brauchen wir noch einmal dein
          Passwort{withPasskey ? ' oder deinen Passkey' : ''}.
        </p>
        <label>
          Passwort
          <PasswordInput
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            aria-invalid={error ? true : undefined}
          />
        </label>
        <span className="form-buttons">
          <button type="submit" disabled={pending}>
            Bestätigen
          </button>
          {withPasskey && (
            <button type="button" disabled={pending} onClick={() => void handlePasskey()}>
              Mit Passkey bestätigen
            </button>
          )}
          <button type="button" onClick={onCancel}>
            Abbrechen
          </button>
        </span>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </form>
    </Dialog>
  )
}

/** Registers the dialog for every call that needs a confirmation (api/client) and shows it while one waits. */
export function ConfirmLoginHost() {
  const [open, setOpen] = useState(false)
  // Calls that wait for the same dialog, e.g. two at once; all go on after one confirmation
  const waiting = useRef<((confirmed: boolean) => void)[]>([])

  useEffect(() => {
    setConfirmHandler(
      () =>
        new Promise<boolean>((resolve) => {
          waiting.current.push(resolve)
          setOpen(true)
        }),
    )
    return () => setConfirmHandler(null)
  }, [])

  function finish(confirmed: boolean) {
    const resolves = waiting.current
    waiting.current = []
    setOpen(false)
    resolves.forEach((resolve) => resolve(confirmed))
  }

  return open ? <ConfirmLoginDialog onConfirmed={() => finish(true)} onCancel={() => finish(false)} /> : null
}
