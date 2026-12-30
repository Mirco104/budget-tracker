import { useState } from 'react'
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
  return (
    <>
      {missing.length > 0 && (
        <button type="button" className="link-button missing-balance" onClick={() => setOpen(missing[0])}>
          {missing.length === 1 ? '1 Kontostand fehlt' : `${missing.length} Kontostände fehlen`}
        </button>
      )}
      {open && <AccountDialog key={open.id} account={open} askBalance onClose={() => setOpen(null)} />}
    </>
  )
}
