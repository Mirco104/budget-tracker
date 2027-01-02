import { useEffect, useRef } from 'react'

/** A confirmation, with a link when it leads somewhere (#322). */
export type ToastMessage = string | { text: string; link: { label: string; href: string } }

/** A short confirmation at the bottom of the screen (US27); it disappears after a few seconds, later with a link. */
export function Toast({ message, onDone }: { message: ToastMessage; onDone: () => void }) {
  const done = useRef(onDone)

  useEffect(() => {
    done.current = onDone
  }, [onDone])

  useEffect(() => {
    const timer = window.setTimeout(() => done.current(), typeof message === 'string' ? 3000 : 10000)
    return () => window.clearTimeout(timer)
  }, [message])

  return (
    <div className="toast" role="status">
      {typeof message === 'string' ? (
        message
      ) : (
        <>
          {message.text} <a href={message.link.href}>{message.link.label}</a>
        </>
      )}
    </div>
  )
}
