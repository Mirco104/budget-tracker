import { useEffect, useRef, useState } from 'react'
import {
  useAcceptPriceChange,
  useDismissNotification,
  useNotifications,
  type AppNotification,
} from '../api/notifications'
import { errorText } from '../api/client'
import { formatEuro, formatMonth } from '../format'
import { shortageText } from '../labels'
import { ROUTES } from '../router'
import { Icon } from './ui/Icon'

/**
 * 27h (decision 65): the bell with a counter. It lists an account that falls below its lower limit (P12, R103), a price
 * change (P13), a balance to enter (R36) and an overplanned month, each as a card with a heading and "Erledigt".
 */
export function Bell() {
  const notifications = useNotifications().data ?? []
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) {
      return
    }
    function handlePointer(event: MouseEvent) {
      const target = event.target as Element
      // A dialog opened from the bell (decision 66) lies in the body but keeps the bell open
      if (root.current && !root.current.contains(target) && !target.closest?.('.overlay')) {
        setOpen(false)
      }
    }
    function handleKey(event: KeyboardEvent) {
      if (event.key === 'Escape' && !document.querySelector('.overlay')) {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', handlePointer)
    document.addEventListener('keydown', handleKey)
    return () => {
      document.removeEventListener('mousedown', handlePointer)
      document.removeEventListener('keydown', handleKey)
    }
  }, [open])

  const count = notifications.length
  return (
    <div className="bell" ref={root}>
      <button
        type="button"
        className="bell-button"
        aria-label={count === 0 ? 'Benachrichtigungen' : `Benachrichtigungen (${count})`}
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        <Icon name="bell" />
        {count > 0 && (
          <span className="bell-count" aria-hidden="true">
            {count}
          </span>
        )}
      </button>
      {open && (
        <div className="menu bell-menu" role="region" aria-label="Benachrichtigungen">
          {count === 0 ? (
            <p className="hint">Keine Benachrichtigungen.</p>
          ) : (
            <ul className="bell-list">
              {notifications.map((notification) => (
                <li key={notification.key}>
                  <NotificationItem notification={notification} onNavigate={() => setOpen(false)} />
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  )
}

function titleOf(n: AppNotification): string {
  switch (n.kind) {
    case 'LOWER_LIMIT':
      return `Untergrenze: ${n.accountName ?? ''}`
    case 'PRICE_CHANGE':
      return 'Preisänderung'
    case 'BALANCE_DUE':
      return `Kontostand Ende ${formatMonth(n.month ?? '')}`
    default:
      return 'Planung überplant'
  }
}

function NotificationItem({ notification: n, onNavigate }: { notification: AppNotification; onNavigate: () => void }) {
  const dismiss = useDismissNotification()
  const acceptPrice = useAcceptPriceChange()
  const [error, setError] = useState<string | null>(null)

  async function run(action: () => Promise<unknown>) {
    setError(null)
    try {
      await action()
    } catch (e) {
      setError(errorText(e, 'Das hat nicht geklappt.'))
    }
  }

  const done = (
    <button type="button" onClick={() => void run(() => dismiss.mutateAsync(n.key))}>
      Erledigt
    </button>
  )

  let body
  if (n.kind === 'LOWER_LIMIT') {
    body = (
      <>
        <p>{shortageText(n.from ?? '', n.lowest ?? 0, n.limit ?? 0)}</p>
        <div className="bell-actions">
          <a className="button-link" href={ROUTES.accounts} onClick={onNavigate}>
            Zu den Konten
          </a>
          {done}
        </div>
      </>
    )
  } else if (n.kind === 'PRICE_CHANGE') {
    const income = (n.newAmount ?? 0) > 0
    const newAmount = Math.abs(n.newAmount ?? 0)
    body = (
      <>
        <p>
          „{n.itemName}“ {income ? 'bringt' : 'kostet'} jetzt {formatEuro(newAmount)} statt{' '}
          {formatEuro(Math.abs(n.oldAmount ?? 0))}.
        </p>
        <div className="bell-actions">
          <button
            type="button"
            className="primary"
            onClick={() => void run(() => acceptPrice.mutateAsync({ itemId: n.itemId ?? 0, amount: n.newAmount ?? 0 }))}
          >
            Übernehmen
          </button>
          {done}
        </div>
      </>
    )
  } else if (n.kind === 'BALANCE_DUE') {
    // R36: stage 2 needs the balance on the last day of the previous month
    body = (
      <>
        <p>
          Trag den Kontostand von {n.accountName} am letzten Tag im {formatMonth(n.month ?? '')} ein. Danach siehst du auf
          der Übersicht, was du im {formatMonth(n.month ?? '')} variabel ausgegeben hast.
        </p>
        <div className="bell-actions">
          <a className="button-link" href={ROUTES.accounts} onClick={onNavigate}>
            Zu den Konten
          </a>
          {done}
        </div>
      </>
    )
  } else {
    body = (
      <>
        <p>
          Deine Planung für {formatMonth(n.month ?? '')} ist um {formatEuro(n.amount)} überplant.
        </p>
        <div className="bell-actions">
          <a className="button-link" href={ROUTES.planning} onClick={onNavigate}>
            Zur Planung
          </a>
          {done}
        </div>
      </>
    )
  }
  const warn = n.kind === 'LOWER_LIMIT' || n.kind === 'OVERPLANNED'
  return (
    <article className={warn ? 'bell-item warn' : 'bell-item'} aria-label={titleOf(n)}>
      <h3 className="bell-title">{titleOf(n)}</h3>
      {body}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </article>
  )
}
