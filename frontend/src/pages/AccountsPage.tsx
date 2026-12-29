import { useState } from 'react'
import { useAccounts } from '../api/accounts'
import { usePotAccounts } from '../api/pots'
import type { AccountLine } from '../api/types'
import { ROLE_HINTS, ROLE_NAMES } from '../accountRoles'
import { AccountDialog } from '../components/AccountDialog'
import { InfoTip } from '../components/ui/InfoTip'
import { Loading } from '../components/ui/Loading'
import { PageHeader } from '../components/ui/PageHeader'
import { formatDate, formatEuro } from '../format'
import { ROUTES } from '../router'

/**
 * Konten (concept 4.4, replaces Einstellungen › Bankkonten): accounts by role with their app balance (P11), the
 * balance from the bank with the difference, what is set aside on them (R94) and the account management.
 */
export function AccountsPage() {
  const accounts = useAccounts()
  const places = usePotAccounts().data ?? []
  // 27f4 (decision 60): the account in the window; 'new' for a new one
  const [editAccount, setEditAccount] = useState<AccountLine | 'new' | null>(null)
  const [archivedOpen, setArchivedOpen] = useState(false)

  if (accounts.isPending) {
    return <Loading text="Lade Konten …" />
  }
  if (accounts.error) {
    return <p className="error">Konten konnten nicht geladen werden: {accounts.error.message}</p>
  }
  const all = accounts.data.flatMap((g) => g.accounts)
  const archived = all.filter((a) => a.archived)

  return (
    <section>
      <PageHeader title="Konten" />
      {/* 27f4 (decision 60): one card with the accounts by Kontoart; a row opens the window of the account */}
      <section className="card account-group" aria-label="Bankkonten">
        <div className="plan-group-head">
          <h2>Bankkonten</h2>
          <button type="button" className="link-button" onClick={() => setEditAccount('new')}>
            + Neues Konto
          </button>
        </div>
        {accounts.data
          .map((group) => ({ ...group, accounts: group.accounts.filter((a) => !a.archived) }))
          .filter((group) => group.accounts.length > 0)
          .map((group) => (
            <div key={group.role} className="account-role" role="group" aria-label={ROLE_NAMES[group.role]}>
              <div className="account-role-head">
                <div className="account-role-title">
                  <h3>{ROLE_NAMES[group.role]}</h3>
                  <InfoTip label={`Was bedeutet ${ROLE_NAMES[group.role]}?`}>{ROLE_HINTS[group.role]}</InfoTip>
                </div>
                <span className="account-role-total">{formatEuro(group.total)}</span>
              </div>
              <ul className="item-list">
                {group.accounts.map((account) => (
                  <AccountRow
                    key={account.id}
                    account={account}
                    setAside={places.find((p) => p.accountId === account.id)?.setAside}
                    onOpen={() => setEditAccount(account)}
                  />
                ))}
              </ul>
            </div>
          ))}
        {/* 27f4: the total of all accounts, like the total row of the budget */}
        <div className="account-total budget-total">
          <span>Gesamt</span>
          <span>{formatEuro(totalOf(accounts.data))}</span>
        </div>
        {archived.length > 0 && (
          <div className="account-role">
            <button
              type="button"
              className="link-button"
              aria-expanded={archivedOpen}
              onClick={() => setArchivedOpen((v) => !v)}
            >
              Archiviert ({archived.length}) {archivedOpen ? '▴' : '▾'}
            </button>
            {archivedOpen && (
              <ul className="item-list">
                {archived.map((account) => (
                  <AccountRow key={account.id} account={account} onOpen={() => setEditAccount(account)} />
                ))}
              </ul>
            )}
          </div>
        )}
      </section>

      {editAccount && (
        <AccountDialog account={editAccount === 'new' ? null : editAccount} onClose={() => setEditAccount(null)} />
      )}
    </section>
  )
}

/** The balance of all accounts, added in whole cents (display only). */
function totalOf(groups: { total: number }[]): number {
  return groups.reduce((sum, group) => sum + Math.round(group.total * 100), 0) / 100
}

/** 27f4 (decision 60): name, hint and the app balance (P11); the whole row opens the window of the account. */
/** Also used by the setup wizard (decision 82). */
export function AccountRow({ account, setAside = 0, onOpen }: { account: AccountLine; setAside?: number; onOpen: () => void }) {
  return (
    <li>
      <button type="button" className="account-row account-open" onClick={onOpen} aria-label={`Konto ${account.name} bearbeiten`}>
        <span className="item-main">
          <span className="item-name">
            {account.name}
            {account.defaultAccount && <span className="badge">Standard</span>}
          </span>
          <span className="tx-meta">
            {account.statementDate
              ? `Bank am ${formatDate(account.statementDate)}: ${formatEuro(account.statementAmount)}`
              : 'noch kein Kontostand eingetragen'}
            {/* P12: an own limit is named, 0 € only when the balance is below it */}
            {account.lowerLimit !== null && (account.belowLimit || account.lowerLimitMode === 'CUSTOM') && (
              <span className={account.belowLimit ? 'below-limit' : undefined}>
                {' '}
                · {account.belowLimit ? 'unter ' : ''}Untergrenze {formatEuro(account.lowerLimit)}
              </span>
            )}
          </span>
        </span>
        <span className={account.belowLimit ? 'item-amount below-limit' : 'item-amount'}>
          {formatEuro(account.balance)}
        </span>
      </button>
      {/* R94: the parts stand on the page Sparen */}
      {setAside > 0 && (
        <a className="set-aside" href={ROUTES.saving}>
          davon {formatEuro(setAside)} zurückgelegt
        </a>
      )}
    </li>
  )
}
