import { useState } from 'react'
import { useAddBank, useBanks } from '../api/banks'
import { errorText } from '../api/client'

const NEW = 'new'

interface Props {
  /** The chosen bank id; null is none. */
  value: number | null
  onChange: (value: number | null) => void
  /** The name typed for a new bank; null while the user chooses from the list. The dialog saves it with the account. */
  newBank: string | null
  onNewBank: (name: string | null) => void
}

/**
 * Decision 130 (R67): the bank of an account, chosen from the user's banks. "+ Neue Bank …" adds one in place; a name
 * that exists already in another spelling chooses the existing bank.
 */
export function BankSelect({ value, onChange, newBank, onNewBank }: Props) {
  const banks = useBanks().data ?? []
  const { add: addBank, isPending } = useAddBank()
  const [error, setError] = useState<string | null>(null)

  async function add(name: string) {
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    setError(null)
    try {
      onChange(await addBank(name))
      onNewBank(null)
    } catch (e) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
    }
  }

  if (newBank !== null) {
    return (
      <>
        <div className="new-bank">
          <input
            aria-label="Name der Bank"
            value={newBank}
            maxLength={50}
            autoComplete="off"
            autoFocus
            onChange={(e) => onNewBank(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault()
                void add(newBank)
              }
            }}
          />
          <div className="dialog-buttons">
            <button
              type="button"
              onClick={() => {
                setError(null)
                onNewBank(null)
              }}
            >
              Abbrechen
            </button>
            <button type="button" className="primary" onClick={() => void add(newBank)} disabled={isPending}>
              Anlegen
            </button>
          </div>
        </div>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </>
    )
  }

  return (
    <select
      aria-label="Bank"
      value={value === null ? '' : String(value)}
      onChange={(e) =>
        e.target.value === NEW ? onNewBank('') : onChange(e.target.value === '' ? null : Number(e.target.value))
      }
    >
      <option value="">Keine</option>
      {banks.map((b) => (
        <option key={b.id} value={b.id}>
          {b.name}
        </option>
      ))}
      <option value={NEW}>+ Neue Bank …</option>
    </select>
  )
}
