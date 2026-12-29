import { useState } from 'react'
import { useBankAccounts } from '../api/bankAccounts'
import type { AccountRole } from '../api/types'
import { AccountDialog } from './AccountDialog'

const NEW = 'new'

interface Props {
  /** The chosen account id as string; '' is the default account, or the empty option when one is given. */
  value: string
  onChange: (value: string) => void
  /** An option before the accounts, e.g. "nicht in der App". */
  empty?: string
  /** The value of the empty option; '' unless '' already means the default account (ticket #234: "Von Konto"). */
  emptyValue?: string
  /** An account that may not be chosen here, e.g. the source of a transfer. */
  exclude?: string
  /** Only accounts of these kinds (and the chosen one); a new account starts with the first of them. */
  roles?: AccountRole[]
  ariaLabel?: string
  labelledBy?: string
  invalid?: boolean
}

/**
 * 27f4: the one account selection of the app. It hides archived accounts (except the chosen one) and ends with
 * "+ Neues Konto …", which opens the window "Neues Konto" and chooses the new account (decision 66).
 */
export function AccountSelect({
  value,
  onChange,
  empty,
  emptyValue = '',
  exclude,
  roles,
  ariaLabel,
  labelledBy,
  invalid,
}: Props) {
  const accounts = useBankAccounts().data ?? []
  const [creating, setCreating] = useState(false)
  const defaultAccount = accounts.find((a) => a.defaultAccount)
  const shown = value === '' && (empty === undefined || emptyValue !== '') ? String(defaultAccount?.id ?? '') : value
  const options = accounts.filter(
    (a) =>
      String(a.id) !== exclude &&
      (String(a.id) === shown || (!a.archived && (roles === undefined || (a.role !== undefined && roles.includes(a.role))))),
  )

  return (
    <>
      <select
        aria-label={ariaLabel}
        aria-labelledby={labelledBy}
        value={shown}
        aria-invalid={invalid ? true : undefined}
        onChange={(e) => (e.target.value === NEW ? setCreating(true) : onChange(e.target.value))}
      >
        {empty !== undefined && <option value={emptyValue}>{empty}</option>}
        {options.map((a) => (
          <option key={a.id} value={a.id}>
            {a.archived ? `${a.name} (archiviert)` : a.name}
          </option>
        ))}
        <option value={NEW}>+ Neues Konto …</option>
      </select>
      {creating && (
        <AccountDialog
          account={null}
          initialRole={roles?.[0]}
          onCreated={(id) => onChange(String(id))}
          onClose={() => setCreating(false)}
        />
      )}
    </>
  )
}
