import { useId, useState } from 'react'
import { ApiError, errorText } from '../../api/client'

/** The key of a field and what it belongs to. */
interface Place {
  key: string
  names: string[]
}

/**
 * What the user has typed in a dialog for the state of the depots, by field. A field nobody touched shows the state from
 * the server, so it follows when that changes (another day, or "Fehlenden Kauf nachtragen"). Two inputs with one key are
 * one field, e.g. the price of an asset in two depots (R74).
 */
export function useStateInput() {
  const [typed, setTyped] = useState<Record<string, string>>({})
  const [error, setError] = useState<string | null>(null)
  const prefix = useId()

  function fail(key: string, message: string) {
    setError(message)
    document.getElementsByName(prefix + key)[0]?.focus()
  }

  return {
    error,
    setError,
    touched: (key: string) => key in typed,
    touchedAny: (prefixOfKeys: string) => Object.keys(typed).some((key) => key.startsWith(prefixOfKeys)),
    text: (key: string, known: string) => typed[key] ?? known,
    /** name, value and onChange of the field. */
    field: (key: string, known: string) => ({
      name: prefix + key,
      value: typed[key] ?? known,
      onChange: (event: { target: { value: string } }) => {
        setTyped({ ...typed, [key]: event.target.value })
        setError(null)
      },
    }),
    /** Shows what is wrong with a field and leads there. */
    fail,
    /** An error of the server about "depots[0].holdings[1].units": names the depot and the asset and leads to the field. */
    refuse: (e: unknown, fallback: string, place: (depot: number, holding: number, field: string) => Place) => {
      const message = errorText(e, fallback)
      const field = e instanceof ApiError ? e.problem.errors?.[0]?.field : undefined
      const path = /^depots\[(\d+)\](?:\.holdings\[(\d+)\])?\.(\w+)$/.exec(field ?? '')
      if (path === null) {
        setError(message)
        return
      }
      const { key, names } = place(Number(path[1]), Number(path[2] ?? -1), path[3])
      const missing = names.filter((name) => !message.includes(name))
      fail(key, missing.length > 0 ? `${missing.join(', ')}: ${message}` : message)
    },
    clear: (prefixOfKeys: string) =>
      setTyped(Object.fromEntries(Object.entries(typed).filter(([key]) => !key.startsWith(prefixOfKeys)))),
  }
}

export type StateInput = ReturnType<typeof useStateInput>
