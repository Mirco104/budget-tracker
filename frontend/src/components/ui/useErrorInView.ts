import { useEffect, useRef } from 'react'

/**
 * Scrolls a form to the first error at a field when a submit or the server sets the errors, also the same ones again:
 * every time they are a new object. Typing leaves them alone, so it moves nothing.
 */
export function useErrorInView(errors: object) {
  const form = useRef<HTMLFormElement>(null)
  useEffect(() => {
    form.current?.querySelector('.error')?.scrollIntoView?.({ block: 'nearest' })
  }, [errors])
  return form
}
