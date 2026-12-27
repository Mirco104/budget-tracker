import { useState } from 'react'
import { useBanks, useCreateBank } from '../api/banks'
import { ApiError, errorText } from '../api/client'

const NEW = 'new'

interface Props {
  /** The chosen bank id; null is none. */
  value: number | null
  onChange: (value: number | null) => void
}

/**
 * Decision 129 (R67): the bank of an account, chosen from the user's banks. "+ Neue Bank …" adds one in place; a name
 * that exists already in another spelling chooses the existing bank.
 */
export function BankSelect({ value, onChange }: Props) {
  const banks = useBanks().data ?? []
  const create = useCreateBank()
  const [adding, setAdding] = useState(false)
  const [name, setName] = useState('')
  const [error, setError] = useState<string | null>(null)

  async function add() {
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    setError(null)
    try {
      onChange((await create.mutateAsync(name.trim())).id)
    } catch (e) {
      if (e instanceof ApiError && e.problem.status === 409 && e.problem.existingId != null) {
        onChange(e.problem.existingId)
      } else {
        setError(errorText(e, 'Speichern fehlgeschlagen.'))
        return
      }
    }
    setAdding(false)
    setName('')
  }

  if (adding) {
    return (
      <>
        <div className="field-row">
          <input
            aria-label="Name der Bank"
            value={name}
            maxLength={50}
            autoComplete="off"
            autoFocus
            onChange={(e) => setName(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault()
                void add()
              }
            }}
          />
          <button type="button" onClick={() => setAdding(false)}>
            Abbrechen
          </button>
          <button type="button" className="primary" onClick={() => void add()} disabled={create.isPending}>
            Anlegen
          </button>
        </div>
        {error && <p className="error">{error}</p>}
      </>
    )
  }

  return (
    <select
      aria-label="Bank"
      value={value === null ? '' : String(value)}
      onChange={(e) =>
        e.target.value === NEW ? setAdding(true) : onChange(e.target.value === '' ? null : Number(e.target.value))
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
