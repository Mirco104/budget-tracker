import { useId, useState } from 'react'
import type { ImportPreview, ImportSource } from '../../api/imports'
import type { BankAccount, IstStage } from '../../api/types'
import { AccountDialog } from '../../components/AccountDialog'
import { Icon } from '../../components/ui/Icon'
import { formatDate, formatEuro } from '../../format'
import { bookings, importable, NEW_ACCOUNT, NEW_NAMED_ACCOUNT, skippedGroups } from './importRows'

/**
 * Decision 104: the step Konto. The numbers of the file as a bar with a sentence per part, the account of each source
 * and the balance of the file (decision 92).
 */
export function AccountStep({
  preview,
  accounts,
  stage,
  sourceAccounts,
  onSourceAccount,
  balances,
  onBalance,
}: {
  preview: ImportPreview
  accounts: BankAccount[]
  stage: IstStage
  sourceAccounts: Record<string, string>
  onSourceAccount: (key: string, value: string) => void
  balances: Record<string, boolean>
  onBalance: (key: string, checked: boolean) => void
}) {
  const fresh = preview.entries.filter(importable).length
  const groups = skippedGroups(preview.entries)
  const total = preview.entries.length
  const parts = [
    { key: 'new', label: `${fresh} neu`, sentence: 'Die gehst du in den nächsten Schritten durch.', count: fresh },
    ...groups.map((group) => ({
      key: group.key,
      label: `${group.entries.length} ${group.label}`,
      sentence: group.sentence,
      count: group.entries.length,
    })),
  ]
  const balanceSources = preview.sources.filter((source) => source.balanceAmount !== null)

  return (
    <>
      <section className="card import-file" aria-label="Datei">
        <h2>{preview.profileLabel}</h2>
        <p>
          Die Datei enthält <strong>{bookings(total)}</strong>. Davon {fresh === 1 ? 'ist' : 'sind'}{' '}
          <strong>{fresh} neu</strong>.
        </p>
        {fresh === 0 && (
          <p className="import-nothing-new" role="status">
            <strong>
              {total > 0 && preview.duplicates === total
                ? 'Diese Datei ist schon vollständig importiert.'
                : 'In dieser Datei gibt es keine Buchungen, die noch nicht angelegt sind.'}
            </strong>{' '}
            Es wird keine Buchung übernommen.
          </p>
        )}
        {total > 0 && (
          <div className="import-file-bar" aria-hidden="true">
            {parts
              .filter((part) => part.count > 0)
              .map((part, i) => (
                <span key={part.key} className={`import-file-part part-${i}`} style={{ flexGrow: part.count }} />
              ))}
          </div>
        )}
        <ul className="import-file-legend">
          {parts
            .filter((part) => part.count > 0)
            .map((part, i) => (
              <li key={part.key}>
                <span className="import-file-key">
                  <span className={`import-file-dot part-${i}`} aria-hidden="true" />
                  {part.label}
                </span>
                <span className="hint">{part.sentence}</span>
              </li>
            ))}
        </ul>
      </section>

      {preview.sources.length > 0 && (
        <section className="card import-sources" aria-labelledby="import-accounts-title">
          <h2 id="import-accounts-title">
            {preview.sources.length === 1 ? 'Zu welchem Konto gehört die Datei?' : 'Zu welchen Konten gehört die Datei?'}
          </h2>
          {preview.sources.map((source) => (
            <SourceAccount
              key={source.key}
              source={source}
              accounts={accounts}
              value={sourceAccounts[source.key]}
              onChange={(value) => onSourceAccount(source.key, value)}
            />
          ))}
          {balanceSources.map((source) => (
            <label key={`balance-${source.key}`} className="check-field import-balance">
              <input
                type="checkbox"
                checked={balances[source.key] ?? false}
                onChange={(e) => onBalance(source.key, e.target.checked)}
              />
              <span>
                <strong>
                  Kontostand aus der Datei übernehmen: {formatEuro(source.balanceAmount as number)} am{' '}
                  {formatDate(source.balanceDate as string)}
                </strong>
                {balanceSources.length > 1 && <span className="hint"> ({source.name})</span>}
                <span className="hint import-balance-hint">
                  {stage === 2
                    ? 'Wichtig in Stufe 2: Kontostand: Aus dem Kontostand rechnet die App, wie viel du variabel ausgegeben hast.'
                    : 'So stimmt der Kontostand in der App mit deiner Bank überein.'}
                </span>
              </span>
            </label>
          ))}
        </section>
      )}
    </>
  )
}

/**
 * The account of a source of the file: an own account, a new one with the suggested name (created when the rows are
 * taken over) or, since 08.11.2026, a new one with an own name, which is created right away and then chosen.
 */
function SourceAccount({
  source,
  accounts,
  value,
  onChange,
}: {
  source: ImportSource
  accounts: BankAccount[]
  value: string
  onChange: (value: string) => void
}) {
  const labelId = useId()
  const [creating, setCreating] = useState(false)
  const known = source.accountId !== null && value === String(source.accountId)

  return (
    <div className="field">
      <span id={labelId}>„{source.name}“ in der Datei</span>
      <select
        aria-labelledby={labelId}
        value={value}
        onChange={(e) => (e.target.value === NEW_NAMED_ACCOUNT ? setCreating(true) : onChange(e.target.value))}
      >
        <option value={NEW_ACCOUNT}>+ Neues Konto anlegen: {source.suggestedName}</option>
        {accounts.map((account) => (
          <option key={account.id} value={account.id}>
            {account.name}
          </option>
        ))}
        <option value={NEW_NAMED_ACCOUNT}>+ Neues Konto mit eigenem Namen …</option>
      </select>
      {known && (
        <span className="import-recognized">
          <Icon name="check" size={16} /> Wie beim letzten Import erkannt
        </span>
      )}
      {creating && (
        <AccountDialog
          account={null}
          initialName={source.suggestedName}
          onCreated={(id) => onChange(String(id))}
          onClose={() => setCreating(false)}
        />
      )}
    </div>
  )
}
