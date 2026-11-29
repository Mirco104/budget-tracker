import { useState } from 'react'
import { useLogout } from '../api/auth'
import { errorText } from '../api/client'
import { useDevices, useSignOutDevice, useSignOutOtherDevices } from '../api/devices'
import type { Device } from '../api/types'
import { formatDateTime } from '../format'

function DeviceRow({ device }: { device: Device }) {
  const signOut = useSignOutDevice()
  const logout = useLogout()
  const [error, setError] = useState<string | null>(null)

  async function handleSignOut() {
    setError(null)
    try {
      // This device signs out like the account menu does
      if (device.current) {
        await logout.mutateAsync()
      } else {
        await signOut.mutateAsync(device.id)
      }
    } catch (e) {
      setError(errorText(e, 'Abmelden fehlgeschlagen.'))
    }
  }

  return (
    <li className="account-entry">
      <div className="account-row">
        <span className="account-value">
          {device.label}
          {device.current && <span className="device-current"> · Dieses Gerät</span>}
          <span className="hint passkey-meta">
            angemeldet seit {formatDateTime(device.createdAt)} · zuletzt genutzt {formatDateTime(device.lastUsedAt)} ·
            läuft ab am {formatDateTime(device.expiresAt)}
          </span>
        </span>
        <span className="form-buttons">
          <button
            type="button"
            aria-label={`${device.label} abmelden`}
            disabled={signOut.isPending || logout.isPending}
            onClick={() => void handleSignOut()}
          >
            Abmelden
          </button>
        </span>
      </div>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </li>
  )
}

/**
 * Settings › Konto: the devices that stay signed in (US45, decision 102). Signing out a device ends its session at
 * once; "everywhere else" also ends the sessions without the box.
 */
export function DeviceSettings() {
  const devices = useDevices()
  const signOutOthers = useSignOutOtherDevices()
  const [message, setMessage] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  async function handleSignOutOthers() {
    if (!window.confirm('Auf allen anderen Geräten abmelden? Dort musst du dich danach neu anmelden.')) {
      return
    }
    setError(null)
    setMessage(null)
    try {
      await signOutOthers.mutateAsync()
      setMessage('Alle anderen Geräte sind abgemeldet.')
    } catch (e) {
      setError(errorText(e, 'Abmelden fehlgeschlagen.'))
    }
  }

  return (
    <div className="stacked-form passkey-settings">
      <h4>Angemeldete Geräte</h4>
      <p className="hint">
        Geräte, auf denen du „Auf diesem Gerät angemeldet bleiben“ gewählt hast. Sie bleiben bis zu 14 Tage ohne Nutzung
        und höchstens 30 Tage angemeldet.
      </p>
      {devices.isError && <p className="error">{errorText(devices.error, 'Laden fehlgeschlagen.')}</p>}
      {devices.data && devices.data.length > 0 && (
        <ul className="passkey-list" aria-label="Angemeldete Geräte">
          {devices.data.map((device) => (
            <DeviceRow key={device.id} device={device} />
          ))}
        </ul>
      )}
      {devices.data?.length === 0 && <p className="hint">Kein Gerät bleibt angemeldet.</p>}
      <button type="button" disabled={signOutOthers.isPending} onClick={() => void handleSignOutOthers()}>
        Auf allen anderen Geräten abmelden
      </button>
      {message && (
        <p className="hint" role="status">
          {message}
        </p>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </div>
  )
}
