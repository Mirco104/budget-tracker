import type { ReactNode } from 'react'

/**
 * The error of a form or a field; nothing without one. In a dialog the error of the form belongs into the bar with the
 * buttons (dialog-actions), which always stays in sight; the one of a field stands below its field (useErrorInView).
 */
export function ErrorMessage({ id, children }: { id?: string; children: ReactNode }) {
  if (!children) {
    return null
  }
  return (
    <span className="error" role="alert" id={id}>
      {children}
    </span>
  )
}
