import { useState, type FormEvent } from 'react'
import { useLogin } from '../api/auth'
import { passkeyErrorText, passkeysSupported, useSignInWithPasskey } from '../api/passkeys'
import { PasswordInput } from '../components/ui/PasswordInput'

interface Props {
  /** Called after a successful sign-in, e.g. to leave the invitation page (ticket #133). */
  onSignedIn?: () => void
}

/**
 * US14: sign in with e-mail and password. The backend gives one text for a wrong e-mail or password. US44: or with a
 * passkey of this device.
 */
export function LoginPage({ onSignedIn }: Props = {}) {
  const login = useLogin()
  const passkeyLogin = useSignInWithPasskey()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [forgotten, setForgotten] = useState(false)
  // US45: off unless ticked
  const [remember, setRemember] = useState(false)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (email.trim() === '' || password === '') {
      setError('Bitte E-Mail und Passwort eingeben.')
      return
    }
    setError(null)
    try {
      await login.mutateAsync({ email: email.trim(), password, remember })
      onSignedIn?.()
    } catch (e) {
      setPassword('')
      setError(e instanceof Error ? e.message : 'Anmeldung fehlgeschlagen.')
    }
  }

  // US44: the browser shows the passkeys it has for this domain; no e-mail needed
  async function handlePasskey() {
    setError(null)
    try {
      await passkeyLogin.mutateAsync(remember)
      onSignedIn?.()
    } catch (e) {
      setError(passkeyErrorText(e, 'Anmeldung fehlgeschlagen.'))
    }
  }

  return (
    <section>
      <h2>Anmelden</h2>
      <form className="stacked-form" noValidate onSubmit={handleSubmit}>
        <label>
          E-Mail
          <input
            type="email"
            autoComplete="username"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            aria-invalid={error ? true : undefined}
          />
        </label>
        <label>
          Passwort
          <PasswordInput
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            aria-invalid={error ? true : undefined}
          />
        </label>
        <label className="check-field">
          <input type="checkbox" checked={remember} onChange={(e) => setRemember(e.target.checked)} />
          Auf diesem Gerät angemeldet bleiben
        </label>
        <span className="hint">Nicht auf fremden oder geteilten Geräten. Gilt bis zu 30 Tage.</span>
        <button type="submit" disabled={login.isPending}>
          Anmelden
        </button>
        {passkeysSupported() && (
          <button
            type="button"
            className="passkey-login"
            disabled={passkeyLogin.isPending}
            onClick={() => void handlePasskey()}
          >
            Mit Passkey anmelden
          </button>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </form>
      {/* US36: the app sends no e-mail (decision 19), an admin creates a link for a new password */}
      <button type="button" className="link-button" aria-expanded={forgotten} onClick={() => setForgotten(!forgotten)}>
        Passwort vergessen?
      </button>
      {forgotten && (
        <p className="hint">
          Bitte deinen Admin um einen Link für ein neues Passwort. Er erzeugt ihn unter Einstellungen › Nutzer; der Link
          ist einmal nutzbar und 24 Stunden gültig.
        </p>
      )}
    </section>
  )
}
