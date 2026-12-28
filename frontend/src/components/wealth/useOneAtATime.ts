import { useCallback, useRef } from 'react'

/**
 * Runs one action at a time: a second click before the first one is answered does nothing. The state of a mutation only
 * disables the button with the next render, which is too late for a double click.
 */
export function useOneAtATime() {
  const busy = useRef(false)
  return useCallback(async (action: () => Promise<void>) => {
    if (busy.current) {
      return
    }
    busy.current = true
    try {
      await action()
    } finally {
      busy.current = false
    }
  }, [])
}
