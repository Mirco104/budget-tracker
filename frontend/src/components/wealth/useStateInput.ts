import { useId, useState } from 'react'

/**
 * What the user has typed in a dialog for the state of the depots, by field. A field nobody touched shows the last state
 * from the server, so it follows when that changes (e.g. after "Fehlenden Kauf nachtragen").
 */
export function useStateInput() {
  const [typed, setTyped] = useState<Record<string, string>>({})
  const [error, setError] = useState<string | null>(null)
  const prefix = useId()

  return {
    error,
    setError,
    touched: (key: string) => key in typed,
    text: (key: string, known: string) => typed[key] ?? known,
    /** id, value and onChange of the field. */
    field: (key: string, known: string) => ({
      id: prefix + key,
      value: typed[key] ?? known,
      onChange: (event: { target: { value: string } }) => {
        setTyped({ ...typed, [key]: event.target.value })
        setError(null)
      },
    }),
    /** Shows what is wrong with a field and leads there. */
    fail: (key: string, message: string) => {
      setError(message)
      document.getElementById(prefix + key)?.focus()
    },
    clear: (prefixOfKeys: string) =>
      setTyped(Object.fromEntries(Object.entries(typed).filter(([key]) => !key.startsWith(prefixOfKeys)))),
  }
}

export type StateInput = ReturnType<typeof useStateInput>
