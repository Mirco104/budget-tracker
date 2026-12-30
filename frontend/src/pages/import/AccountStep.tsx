import { useId, useState } from 'react'
import type { ImportPreview, ImportSource } from '../../api/imports'
import type { BankAccount, IstStage } from '../../api/types'
import { AccountDialog } from '../../components/AccountDialog'
import { Icon } from '../../components/ui/Icon'
import { formatDate, formatEuro, parseAmountInput } from '../../format'
import { bookings, importable, NEW_ACCOUNT, NEW_NAMED_ACCOUNT, skippedGroups } from './importRows'

/**
 * Decisions 104 and 110: the step Konto. Stage 1 shows only the account and the balance of the file as a folded option;
 * stage 2 is about the balance as well (from the file or, optionally, entered by hand); stage 3 and 4 show the numbers
 * of the file as a bar with a sentence per part, the account of each source and the balance of the file (decision 92).
 */
export function AccountStep({
  preview,
  accounts,
  stage,
  recognized,
  sourceAccounts,
  onSourceAccount,
  balances,
  onBalance,
  manualBalances,
  onManualBalance,
  lastDates,
}: {
  preview: ImportPreview
  accounts: BankAccount[]
  stage: IstStage
  /** The account the app knew itself per source, null without one. */
  recognized: Record<string, number | null>
  sourceAccounts: Record<string, string>
  onSourceAccount: (key: string, value: string) => void
  balances: Record<string, boolean>
  onBalance: (key: string, checked: boolean) => void
  manualBalances: Record<string, string>
  onManualBalance: (key: string, text: string) => void
  /** The day of the last booking of each source in the file, null without one. */
  lastDates: Record<string, string | null>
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
  const several = preview.sources.length > 1

  function fileBalance(source: ImportSource, hint: string) {
    return (
      <label key={`balance-${source.key}`} className="check-field import-balance">
        <input type="checkbox" checked={balances[source.key] ?? false} onChange={(e) => onBalance(source.key, e.target.checked)} />
        <span>
          <strong>
            Kontostand aus der Datei übernehmen: {formatEuro(source.balanceAmount as number)} am{' '}
            {formatDate(source.balanceDate as string)}
          </strong>
          {several && <span className="hint"> ({source.name})</span>}
          <span className="hint import-balance-hint">{hint}</span>
        </span>
      </label>
    )
  }

  // Decision 110: stage 2 asks for a balance by hand when the file has none; it is optional
  function manualBalance(source: ImportSource) {
    const date = lastDates[source.key]
    if (!date) {
      return null
    }
    const text = manualBalances[source.key] ?? ''
    const invalid = text.trim() !== '' && parseAmountInput(text.trim()) === null
    const id = `import-balance-${source.key}`
    return (
      <div key={`manual-${source.key}`} className="import-balance-field">
        <label htmlFor={id}>
          <strong>Kontostand am {formatDate(date)}</strong>
          {several && ` (${source.name})`} <span className="hint">(Tag der letzten Buchung in der Datei)</span>
        </label>
        <span className="import-balance-input">
          <input
            id={id}
            inputMode="decimal"
            placeholder="z. B. 1.284,37"
            value={text}
            aria-invalid={invalid}
            onChange={(e) => onManualBalance(source.key, e.target.value)}
          />
          <span>€</span>
        </span>
        {invalid && (
          <span className="error" role="alert">
            Bitte einen Kontostand wie 1.234,56 eingeben.
          </span>
        )}
        <span className="hint">
          Daraus rechnet die App, wie viel du variabel ausgegeben hast. Die Datei deiner Bank enthält keinen Kontostand; du
          kannst ihn auch später unter Konten eintragen.
        </span>
      </div>
    )
  }

  const nothingNew = fresh === 0 && (
    <p className="import-nothing-new" role="status">
      <strong>
        {total > 0 && preview.duplicates === total
          ? 'Diese Datei ist schon vollständig importiert.'
          : 'In dieser Datei gibt es keine Buchungen, die noch nicht angelegt sind.'}
      </strong>{' '}
      Es wird keine Buchung übernommen.
    </p>
  )

  const accountsCard = preview.sources.length > 0 && (
    <section className="card import-sources" aria-labelledby="import-accounts-title">
      <h2 id="import-accounts-title">{several ? 'Zu welchen Konten gehört die Datei?' : 'Zu welchem Konto gehört die Datei?'}</h2>
      {preview.sources.map((source) => (
        <SourceAccount
          key={source.key}
          source={source}
          recognized={recognized[source.key]}
          accounts={accounts}
          value={sourceAccounts[source.key]}
          onChange={(value) => onSourceAccount(source.key, value)}
        />
      ))}
      {/* Decision 110: in stage 1 the balance is an option, folded and unticked */}
      {stage === 1 && balanceSources.length > 0 && (
        <details className="import-balance-option">
          <summary>
            Kontostand übernehmen <span className="hint">(optional)</span>
          </summary>
          {balanceSources.map((source) => fileBalance(source, 'So stimmt der Kontostand in der App mit deiner Bank überein.'))}
        </details>
      )}
      {stage >= 3 &&
        balanceSources.map((source) => fileBalance(source, 'So stimmt der Kontostand in der App mit deiner Bank überein.'))}
    </section>
  )

  if (stage === 1) {
    return (
      <>
        <section className="card import-file" aria-label="Datei">
          <h2>{preview.profileLabel}</h2>
          <p>
            {/* Ticket #207: the import names the stage and what it means for the import */}
            In <strong>Stufe 1: Nur Plan</strong> liest die App aus der Datei nur die regelmäßigen Buchungen für deine
            Planung. Es wird keine Buchung gespeichert.
          </p>
        </section>
        {accountsCard}
      </>
    )
  }

  if (stage === 2) {
    return (
      <>
        <section className="card import-file" aria-label="Datei">
          <h2>{preview.profileLabel}</h2>
          <p>
            In <strong>Stufe 2: Kontostand</strong> übernimmt die App aus der Datei die regelmäßigen Buchungen und, wenn
            du willst, den Kontostand. Die übrigen Ausgaben zählen als variable Ausgaben.
          </p>
          {nothingNew}
        </section>
        {accountsCard}
        {preview.sources.length > 0 && (
          <section className="card import-balance-card" aria-labelledby="import-balance-title">
            <h2 id="import-balance-title">
              Kontostand <span className="hint">(optional)</span>
            </h2>
            {preview.sources.map((source) =>
              source.balanceAmount !== null
                ? fileBalance(source, 'Daraus rechnet die App, wie viel du variabel ausgegeben hast.')
                : manualBalance(source),
            )}
          </section>
        )}
      </>
    )
  }

  return (
    <>
      <section className="card import-file" aria-label="Datei">
        <h2>{preview.profileLabel}</h2>
        <p>
          Die Datei enthält <strong>{bookings(total)}</strong>. Davon {fresh === 1 ? 'ist' : 'sind'}{' '}
          <strong>{fresh} neu</strong>.
        </p>
        {nothingNew}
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
      {accountsCard}
    </>
  )
}

/**
 * The account of a source of the file: an own account, a new one with the suggested name (created when the rows are
 * taken over) or, since 08.11.2026, a new one with an own name, which is created right away and then chosen.
 */
function SourceAccount({
  source,
  recognized,
  accounts,
  value,
  onChange,
}: {
  source: ImportSource
  recognized: number | null
  accounts: BankAccount[]
  value: string
  onChange: (value: string) => void
}) {
  const labelId = useId()
  const [creating, setCreating] = useState(false)
  const known = recognized !== null && value === String(recognized)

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
