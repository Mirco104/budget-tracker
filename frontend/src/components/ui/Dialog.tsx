import { createContext, useContext, useEffect, useId, useRef, type KeyboardEvent, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { Icon } from './Icon'

interface Props {
  title: string
  onClose: () => void
  /** Two columns side by side on a wide screen. */
  wide?: boolean
  children: ReactNode
}

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea, [href]'

/** The titles of the dialogs this one lies on (decision 66). */
const DialogStack = createContext<string[]>([])

/**
 * Modal dialog; on phones a sheet from the bottom (US27). Escape and the close button close it, Tab stays inside,
 * and the focus goes back to where it was when the dialog closes. It lies in the body, so a dialog opened from another
 * one (decision 66, e.g. "Neue Kategorie" from the booking) lies above it: it shows a layers icon (screen readers hear
 * the dialogs below), sits a bit lower and has a blue frame, so the one below still shows.
 */
export function Dialog({ title, onClose, wide = false, children }: Props) {
  const titleId = useId()
  const panel = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  const below = useContext(DialogStack)
  const stacked = below.length > 0

  useEffect(() => {
    close.current = onClose
  }, [onClose])

  useEffect(() => {
    const opener = document.activeElement as HTMLElement | null
    // The first field, not the close button, so typing can start right away
    // A dialog that starts with a choice marks its first option
    const first =
      panel.current?.querySelector<HTMLElement>('[data-first-focus]') ??
      panel.current?.querySelector<HTMLElement>('input:not([type="radio"]):not([disabled]), select, textarea')
    first?.focus()
    return () => opener?.focus?.()
  }, [])

  // A focused button that is locked while saving, or that is gone, loses the focus to the page: then Escape and Tab no
  // longer reach the dialog. The panel takes the focus, and the button gets it back when it can be used again.
  const lost = useRef<HTMLElement | null>(null)
  useEffect(() => {
    const element = panel.current
    if (!element) {
      return
    }
    const keep = () => {
      const active = document.activeElement as HTMLElement | null
      if (Array.from(document.querySelectorAll('[role="dialog"][aria-modal="true"]')).at(-1) !== element) {
        return
      }
      if (active === element) {
        if (lost.current?.isConnected && !lost.current.matches(':disabled')) {
          lost.current.focus({ preventScroll: true })
        }
      } else if (!active || active === document.body || (element.contains(active) && active.matches(':disabled'))) {
        const from = lost.current
        element.focus({ preventScroll: true })
        lost.current = from
      }
    }
    const observer = new MutationObserver(keep)
    observer.observe(element, { subtree: true, childList: true, attributes: true, attributeFilter: ['disabled'] })
    return () => observer.disconnect()
  }, [])

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    // The dialog below must not react to keys of this one
    event.stopPropagation()
    if (event.key === 'Escape') {
      close.current()
      return
    }
    if (event.key !== 'Tab' || !panel.current) {
      return
    }
    const items = Array.from(panel.current.querySelectorAll<HTMLElement>(FOCUSABLE))
    if (items.length === 0) {
      return
    }
    const first = items[0]
    const last = items[items.length - 1]
    if (event.shiftKey && (document.activeElement === first || document.activeElement === panel.current)) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault()
      first.focus()
    }
  }

  return createPortal(
    <DialogStack.Provider value={[...below, title]}>
      <div
        className={stacked ? 'overlay stacked' : 'overlay'}
        onMouseDown={(event) => {
          event.stopPropagation()
          // A click on the dimmed background closes, a click inside does not
          if (event.target === event.currentTarget) {
            close.current()
          }
        }}
        // React passes events up the component tree, not the page: a form here must not submit the dialog below
        onSubmit={(event) => event.stopPropagation()}
        onClick={(event) => event.stopPropagation()}
      >
        <div
          ref={panel}
          className={`dialog${stacked ? ' stacked' : ''}${wide ? ' wide' : ''}`}
          role="dialog"
          aria-modal="true"
          aria-labelledby={titleId}
          tabIndex={-1}
          // Remembers where the focus was; a click on the empty dialog forgets it
          onFocus={(event) => {
            lost.current = event.target === event.currentTarget ? null : event.target
          }}
          onKeyDown={handleKeyDown}
        >
          {/* Stays at the top while the content scrolls, so the title and the close button are always in reach */}
          <div className="dialog-top">
            <div className="grabber" aria-hidden="true" />
            <div className="dialog-head">
              <div className="dialog-title">
                {stacked && (
                  <span className="dialog-trail">
                    <Icon name="layers" size={18} />
                    <span className="visually-hidden">über {below.join(' › ')}</span>
                  </span>
                )}
                <h2 id={titleId}>{title}</h2>
              </div>
              <button type="button" className="icon-button" aria-label="Schließen" onClick={() => close.current()}>
                <Icon name="close" />
              </button>
            </div>
          </div>
          {children}
        </div>
      </div>
    </DialogStack.Provider>,
    document.body,
  )
}
