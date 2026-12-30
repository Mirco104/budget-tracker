import { useEffect, useRef, useState } from 'react'
import { useAccounts } from '../api/accounts'
import type { AccountLine } from '../api/types'
import { AccountDialog } from './AccountDialog'

/**
 * R110: the accounts whose balance nobody entered, so the sum next to it leaves them out. Opens the first one at its
 * balance. Keep it mounted without missing ones, the window shows the result of the last one.
 */
export function MissingBalances() {
  const accounts = (useAccounts().data ?? []).flatMap((group) => group.accounts)
  const missing = accounts.filter((account) => account.balanceMissing)
  const [open, setOpen] = useState<AccountLine | null>(null)
  // After the last one the button is gone; the focus stays here instead of falling back to the start of the page
  const place = useRef<HTMLSpanElement>(null)
  const entering = useRef(false)
  const [entered, setEntered] = useState(false)
  useEffect(() => {
    if (open !== null) {
      entering.current = true
    } else if (entering.current) {
      entering.current = false
      if (document.activeElement === null || document.activeElement === document.body) {
        place.current?.focus()
      }
    }
  }, [open])
  function close() {
    setEntered(true)
    setOpen(null)
  }
  return (
    <span ref={place} tabIndex={-1} className="missing-balances">
      {missing.length === 0 && entered && <span className="visually-hidden">Alle Kontostände sind eingetragen.</span>}
      {missing.length > 0 && (
        <button type="button" className="link-button missing-balance" onClick={() => setOpen(missing[0])}>
          {missing.length === 1 ? '1 Kontostand fehlt' : `${missing.length} Kontostände fehlen`}
        </button>
      )}
      {open && <AccountDialog key={open.id} account={open} askBalance onClose={close} />}
    </span>
  )
}
