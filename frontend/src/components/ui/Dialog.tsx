import { createContext, useContext, useEffect, useId, useRef, type KeyboardEvent, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { Icon } from './Icon'

interface Props {
  title: string
  onClose: () => void
  children: ReactNode
}

const ALERT = '[role="alert"]'

/** Space between a revealed message and the fixed parts of the dialog. */
const GAP = 12

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea, [href]'

/** Scrolls the dialog just as far as a message is visible between its fixed title and its fixed buttons. */
function reveal(panel: HTMLElement, alert: Element) {
  const box = alert.getBoundingClientRect()
  const top = panel.querySelector('.dialog-top')?.getBoundingClientRect().bottom ?? panel.getBoundingClientRect().top
  const actions = panel.querySelector('.dialog-actions')
  const below = actions !== null && (alert.compareDocumentPosition(actions) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0
  const bottom = (below ? actions : panel).getBoundingClientRect()[below ? 'top' : 'bottom']
  if (box.bottom + GAP > bottom) {
    panel.scrollTop += box.bottom + GAP - bottom
  } else if (box.top - GAP < top) {
    panel.scrollTop -= top - box.top + GAP
  }
}

/** The message that a change of the page added or gave another text, null when it was something else. */
function changedAlert(change: MutationRecord): Element | null {
  for (const node of change.addedNodes) {
    const alert = node instanceof Element ? (node.matches(ALERT) ? node : node.querySelector(ALERT)) : null
    if (alert) {
      return alert
    }
  }
  const target = change.target instanceof Element ? change.target : change.target.parentElement
  return target?.closest(ALERT) ?? null
}

/** The titles of the dialogs this one lies on (decision 66). */
const DialogStack = createContext<string[]>([])

/**
 * Modal dialog; on phones a sheet from the bottom (US27). Escape and the close button close it, Tab stays inside,
 * and the focus goes back to where it was when the dialog closes. It lies in the body, so a dialog opened from another
 * one (decision 66, e.g. "Neue Kategorie" from the booking) lies above it: it shows a layers icon (screen readers hear
 * the dialogs below), sits a bit lower and has a blue frame, so the one below still shows.
 * A message that follows a click is always in sight: the dialog scrolls to it.
 */
export function Dialog({ title, onClose, children }: Props) {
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
    const first = panel.current?.querySelector<HTMLElement>(
      'input:not([type="radio"]):not([disabled]), select, textarea',
    )
    first?.focus()
    return () => opener?.focus?.()
  }, [])

  useEffect(() => {
    if (!panel.current) {
      return
    }
    const element: HTMLElement = panel.current
    // Only a message that answers a click or Enter moves the dialog, never one that comes while typing
    let acted = false
    let revealed = false
    const observer = new MutationObserver((changes) => {
      const alert = acted ? changes.map(changedAlert).find((found) => found !== null) : null
      if (alert && element.contains(alert)) {
        revealed = true
        reveal(element, alert)
      }
    })
    observer.observe(element, { childList: true, characterData: true, subtree: true })

    function handleAction(event: Event) {
      const target = event.target as Element
      if (event.type === 'click' && !target.closest('button')) {
        return
      }
      acted = true
      revealed = false
      // The same message again changes nothing on the page, but the user may have scrolled away from it; one at a field
      // is no alert
      if (event.type === 'submit' || target.closest('.dialog-actions')) {
        window.setTimeout(() => {
          // The message of the dialog, else the first one at a field
          const message = Array.from(element.querySelectorAll('.error[role="alert"]')).pop() ?? element.querySelector('.error')
          if (message && !revealed) {
            reveal(element, message)
          }
        })
      }
    }
    function handleInput() {
      acted = false
    }
    element.addEventListener('click', handleAction)
    element.addEventListener('submit', handleAction)
    element.addEventListener('input', handleInput)
    return () => {
      observer.disconnect()
      element.removeEventListener('click', handleAction)
      element.removeEventListener('submit', handleAction)
      element.removeEventListener('input', handleInput)
    }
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
    if (event.shiftKey && document.activeElement === first) {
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
          className={stacked ? 'dialog stacked' : 'dialog'}
          role="dialog"
          aria-modal="true"
          aria-labelledby={titleId}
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
