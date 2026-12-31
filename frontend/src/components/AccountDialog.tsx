import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useBalanceHistory, useReconcile, useSetLowerLimit } from '../api/accounts'
import {
  useBankAccounts,
  useCreateBankAccount,
  useDeleteBankAccount,
  useMergeBankAccount,
  useUpdateBankAccount,
} from '../api/bankAccounts'
import { errorText } from '../api/client'
import type { AccountIconName, AccountLine, AccountRole, LowerLimitMode } from '../api/types'
import { AccountIcon } from './accounts/AccountIcon'
import { ACCOUNT_ICONS, iconOf } from './accounts/accountIcons'
import { BankSelect } from './BankSelect'
import { formatDate, formatEuro, formatSigned, parseAmountInput, todayIso } from '../format'
import { ROLE_HINTS, ROLE_NAMES } from '../accountRoles'
import { BalanceHistoryDialog } from './BalanceHistoryDialog'
import { Dialog } from './ui/Dialog'
import { ErrorMessage } from './ui/ErrorMessage'
import { InfoTip } from './ui/InfoTip'

function toAmountText(amount: number | null): string {
  return amount === null ? '' : amount.toFixed(2).replace('.', ',')
}

/**
 * 27f4 (decision 60): one window per account on the page Konten, for a new account (account null) and for editing
 * one: name, IBAN, Kontoart, default account, lower limit (P12, 27h), the balance from the bank (P11, books nothing),
 * archive and delete (US30), and since ticket #139 merge into another account.
 */
export function AccountDialog({
  account,
  initialName = '',
  initialRole = 'EVERYDAY',
  initialDate,
  onCreated,
  askBank = false,
  askBalance = false,
  onClose,
}: {
  account: AccountLine | null
  /** E22: the day the balance from the bank starts with, e.g. the end of the month clicked in the Auswertung. */
  initialDate?: string
  /** Decision 66: the name a new account starts with, e.g. the suggestion of the import. */
  initialName?: string
  /** Decision 126: the Kontoart a new account starts with, e.g. Depot from "Depot anlegen". */
  initialRole?: AccountRole
  /** Decision 66: gets the id of a new account, e.g. to choose it in the selection that opened the window. */
  onCreated?: (id: number) => void
  /** Decision 141: opened to choose the bank, so the field is marked and has the focus. */
  askBank?: boolean
  /** R110: opened to enter the missing balance, so the window starts there. */
  askBalance?: boolean
  onClose: () => void
}) {
  const create = useCreateBankAccount()
  const update = useUpdateBankAccount()
  const remove = useDeleteBankAccount()
  const reconcile = useReconcile()
  // Ticket #135: the history only when there is a balance; it reloads after a new or deleted one
  const balances = useBalanceHistory(account?.id ?? null).data ?? []
  // Field test after 0.3.0: the last balance stands next to the field, so a new one is entered with its date in mind
  const lastBalance = balances.reduce<(typeof balances)[number] | null>(
    (latest, line) => (latest === null || line.date > latest.date ? line : latest),
    null,
  )
  const setLowerLimit = useSetLowerLimit()
  const merge = useMergeBankAccount()
  const bankAccounts = useBankAccounts().data ?? []
  const used = bankAccounts.find((a) => a.id === account?.id)?.used ?? true
  // Ticket #139: an archived account takes over nothing
  const mergeTargets = bankAccounts.filter((a) => a.id !== account?.id && !a.archived)

  const [name, setName] = useState(account?.name ?? initialName)
  const [iban, setIban] = useState(account?.iban ?? '')
  const [role, setRole] = useState<AccountRole>(account?.role ?? initialRole)
  // R113: null goes by the kind of the account
  const [icon, setIcon] = useState<AccountIconName | null>(account?.icon ?? null)
  const [bankId, setBankId] = useState<number | null>(account?.bankId ?? null)
  // Decision 130: the name typed for a new bank, null while none is typed
  const [newBank, setNewBank] = useState<string | null>(null)
  const [defaultAccount, setDefaultAccount] = useState(account?.defaultAccount ?? false)
  // P12: a new everyday account starts at 0 €, a savings or depot account without a limit
  const initialMode: LowerLimitMode | null = account?.lowerLimitMode ?? null
  const [limitMode, setLimitMode] = useState<LowerLimitMode | null>(initialMode)
  const mode: LowerLimitMode = limitMode ?? (role === 'EVERYDAY' ? 'ZERO' : 'OFF')
  const initialLimit = account?.lowerLimitMode === 'CUSTOM' ? toAmountText(account.lowerLimit) : ''
  const [limitText, setLimitText] = useState(initialLimit)
  const [date, setDate] = useState(initialDate ?? todayIso())
  const [balance, setBalance] = useState('')
  // On a phone the focused field would stop behind the buttons of the window; "Zusammenführen …" adds a row to them once
  // the accounts are loaded
  const canMerge = mergeTargets.length > 0
  const balanceEntry = useRef<HTMLFieldSetElement>(null)
  useEffect(() => {
    if (askBalance) {
      balanceEntry.current?.scrollIntoView?.({ block: 'center' })
    }
  }, [askBalance, canMerge])
  const [error, setError] = useState<string | null>(null)
  const [confirmingDelete, setConfirmingDelete] = useState(false)
  const [merging, setMerging] = useState(false)
  const [mergeTarget, setMergeTarget] = useState('')
  const [historyOpen, setHistoryOpen] = useState(false)
  const busy =
    create.isPending ||
    update.isPending ||
    remove.isPending ||
    reconcile.isPending ||
    setLowerLimit.isPending ||
    merge.isPending

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    const limitValue = mode === 'CUSTOM' ? parseAmountInput(limitText.trim()) : null
    if (mode === 'CUSTOM' && limitValue === null) {
      setError('Bitte eine Untergrenze wie 500,00 eingeben.')
      return
    }
    // Negative balances are allowed: "-12,50"
    const parsed = parseAmountInput(balance)
    if (balance.trim() !== '' && parsed === null) {
      setError('Bitte einen Kontostand wie 1.234,56 eingeben.')
      return
    }
    setError(null)
    const ibanValue = iban.trim() === '' ? null : iban.trim()
    try {
      // A typed bank without "Anlegen" is saved with the account, both or none
      const typedBank = newBank?.trim() || undefined
      let id = account?.id
      if (account === null) {
        id = (await create.mutateAsync({ name: name.trim(), iban: ibanValue, role, icon: icon ?? undefined, bankId: bankId ?? undefined, newBank: typedBank })).id
        onCreated?.(id)
      } else if (
        name.trim() !== account.name ||
        ibanValue !== account.iban ||
        role !== account.role ||
        icon !== (account.icon ?? null) ||
        typedBank !== undefined ||
        bankId !== (account.bankId ?? null) ||
        defaultAccount !== account.defaultAccount
      ) {
        const saved = await update.mutateAsync({
          id: account.id,
          input: { name: name.trim(), iban: ibanValue, archived: account.archived, defaultAccount, role, icon, bankId, newBank: typedBank },
        })
        setBankId(saved.bankId ?? null)
        setNewBank(null)
      }
      const limitChanged = account === null ? limitMode !== null : mode !== initialMode || limitText.trim() !== initialLimit
      if (id !== undefined && limitChanged) {
        await setLowerLimit.mutateAsync({ accountId: id, mode, amount: limitValue })
      }
      if (id !== undefined && parsed !== null) {
        await reconcile.mutateAsync({ accountId: id, date, amount: parsed })
        if (account === null) {
          // Field test after 0.3.0: the first balance of a new account is its start (P11); nothing to compare
          onClose()
          return
        }
        // The window stays open and shows the difference to the app balance
        setBalance('')
      } else {
        onClose()
      }
    } catch (e) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
    }
  }

  async function archive(archived: boolean) {
    if (account === null) {
      return
    }
    setError(null)
    try {
      await update.mutateAsync({
        id: account.id,
        input: { name: account.name, iban: account.iban, archived, defaultAccount: false, role: account.role, icon: account.icon ?? null, bankId: account.bankId ?? null },
      })
      onClose()
    } catch (e) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
    }
  }

  async function handleDelete() {
    if (account === null) {
      return
    }
    try {
      await remove.mutateAsync(account.id)
      onClose()
    } catch (e) {
      setError(errorText(e, 'Löschen fehlgeschlagen.'))
      setConfirmingDelete(false)
    }
  }

  async function handleMerge() {
    if (account === null || mergeTarget === '') {
      return
    }
    setError(null)
    try {
      await merge.mutateAsync({ id: account.id, targetId: Number(mergeTarget) })
      onClose()
    } catch (e) {
      setError(errorText(e, 'Zusammenführen fehlgeschlagen.'))
    }
  }

  const targetName = mergeTargets.find((a) => String(a.id) === mergeTarget)?.name
  const result = reconcile.data
  return (
    <Dialog title={account ? `Konto ${account.name}` : 'Neues Konto'} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={(e) => void handleSubmit(e)}>
        <div className="field-row">
          <label className="field">
            Name
            <input value={name} maxLength={50} onChange={(e) => setName(e.target.value)} />
          </label>
          <label className="field">
            Kontoart
            <select value={role} onChange={(e) => setRole(e.target.value as AccountRole)}>
              {(Object.keys(ROLE_NAMES) as AccountRole[]).map((r) => (
                <option key={r} value={r}>
                  {ROLE_NAMES[r]}
                </option>
              ))}
            </select>
          </label>
        </div>
        <span className="hint">{ROLE_HINTS[role]}</span>
        <label className="field">
          IBAN (optional)
          <input
            value={iban}
            maxLength={42}
            placeholder="DE00 0000 0000 0000 0000 00"
            autoComplete="off"
            onChange={(e) => setIban(e.target.value)}
          />
        </label>
        <span className="hint">Mit IBAN erkennt der Import Umbuchungen auf dieses Konto.</span>
        <div className={askBank ? 'field asked' : 'field'}>
          <span>Bank (optional)</span>
          <BankSelect firstFocus={askBank} value={bankId} onChange={setBankId} newBank={newBank} onNewBank={setNewBank} onError={setError} />
        </div>
        <div className="field">
          <span id="account-icon-label">Symbol</span>
          <div className="choice-row" role="group" aria-labelledby="account-icon-label">
            {ACCOUNT_ICONS.map(({ name: option, label }) => (
              <button
                key={option}
                type="button"
                aria-label={label}
                aria-pressed={iconOf({ icon, role }) === option}
                // The one of the Kontoart is no choice, so it changes with the Kontoart
                onClick={() => setIcon(option === iconOf({ role }) ? null : option)}
              >
                <AccountIcon name={option} />
              </button>
            ))}
          </div>
        </div>
        {account !== null && !account.archived && (
          <label className="check-field">
            <input
              type="checkbox"
              checked={defaultAccount}
              disabled={account.defaultAccount}
              onChange={(e) => setDefaultAccount(e.target.checked)}
            />
            Standardkonto (Buchungen ohne Auswahl landen hier)
          </label>
        )}
        {/* P12 (27h, decision 65): replaces the comfort amount */}
        <div className="field">
          <span id="account-limit-label">
            Untergrenze{' '}
            <InfoTip label="Was löst die Untergrenze aus?">
              Unter der Grenze wird der Kontostand orange. Fällt er voraussichtlich darunter, weil noch Zahlungen erwartet
              werden, erscheint eine Benachrichtigung (Glocke).
            </InfoTip>
          </span>
          <div className="field-row limit-row">
            <select
              aria-labelledby="account-limit-label"
              value={mode}
              onChange={(e) => setLimitMode(e.target.value as LowerLimitMode)}
            >
              <option value="OFF">Aus</option>
              <option value="ZERO">0 €</option>
              <option value="CUSTOM">Eigener Betrag</option>
            </select>
            {mode === 'CUSTOM' && (
              <input
                inputMode="decimal"
                aria-label="Eigene Untergrenze"
                placeholder="z. B. 500,00"
                value={limitText}
                onChange={(e) => setLimitText(e.target.value)}
              />
            )}
          </div>
        </div>
        {/* Field test after 0.3.0: amount and day of a balance are one entry, in one box, also for a new account */}
        <fieldset ref={balanceEntry} className={askBalance ? 'balance-entry asked' : 'balance-entry'}>
          <legend>Kontostand laut Bank (optional)</legend>
          <div className="balance-entry-row">
            <input
              inputMode="decimal"
              placeholder="0,00"
              aria-label="Kontostand laut Bank (optional)"
              data-first-focus={askBalance || undefined}
              value={balance}
              onChange={(e) => setBalance(e.target.value)}
            />
            <span aria-hidden="true">€ am</span>
            <input
              type="date"
              aria-label="Stichtag des Kontostands"
              value={date}
              max={todayIso()}
              onChange={(e) => setDate(e.target.value)}
            />
          </div>
          {lastBalance && (
            <span className="hint">
              Zuletzt: {formatEuro(lastBalance.amount)} am {formatDate(lastBalance.date)}.{' '}
              {/* Ticket #135: the history in its own window, it can get long; only with at least one balance */}
              <button type="button" className="link-button balance-history-open" onClick={() => setHistoryOpen(true)}>
                Verlauf ansehen
              </button>
            </span>
          )}
          {account === null && <span className="hint">Der erste Kontostand ist der Startwert des Kontos.</span>}
        </fieldset>
        {/* Review 23.11.2026: the first balance of an account is its start (P11); a difference to it says nothing */}
        {result && result.start && (
          <p className="plan-done" role="status">
            ✓ Kontostand gespeichert. Er ist der Startwert dieses Kontos.
          </p>
        )}
        {result && !result.start && (
          <p className={result.difference === 0 ? 'plan-done' : 'hint'} role="status">
            {result.difference === 0
              ? '✓ Stimmt mit der App überein.'
              : `Die App hatte ${formatEuro(result.appBalance)}. Differenz ${formatSigned(result.difference)}: fehlt eine Buchung?`}
          </p>
        )}
        {merging ? (
          <div className="dialog-actions confirm merge-confirm" role="group" aria-label="Zusammenführen">
            <ErrorMessage>{error}</ErrorMessage>
            <label className="field">
              In Konto
              <select value={mergeTarget} onChange={(e) => setMergeTarget(e.target.value)}>
                <option value="">Konto wählen …</option>
                {mergeTargets.map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.name}
                  </option>
                ))}
              </select>
            </label>
            <p className="hint">
              Alle Buchungen, geplanten Posten und Rücklagen von „{account?.name}“ gehen auf{' '}
              {targetName ? `„${targetName}“` : 'das gewählte Konto'} über. Umbuchungen zwischen den beiden Konten werden
              gelöscht, ebenso die Kontostände von „{account?.name}“. Danach wird „{account?.name}“ gelöscht
              {account?.defaultAccount ? ' und das Zielkonto wird Standardkonto' : ''}.
            </p>
            <div className="dialog-buttons">
              <button type="button" onClick={() => setMerging(false)} disabled={busy}>
                Abbrechen
              </button>
              <button
                type="button"
                className="primary"
                onClick={() => void handleMerge()}
                disabled={busy || mergeTarget === ''}
              >
                Zusammenführen
              </button>
            </div>
          </div>
        ) : confirmingDelete ? (
          <div className="dialog-actions confirm" role="group" aria-label="Löschen bestätigen">
            <ErrorMessage>{error}</ErrorMessage>
            <span>„{account?.name}“ löschen?</span>
            <div className="dialog-buttons">
              <button type="button" onClick={() => setConfirmingDelete(false)} disabled={busy}>
                Abbrechen
              </button>
              <button type="button" className="danger" onClick={() => void handleDelete()} disabled={busy}>
                Endgültig löschen
              </button>
            </div>
          </div>
        ) : (
          <div className="dialog-actions">
            <ErrorMessage>{error}</ErrorMessage>
            <div className="dialog-buttons">
              {account !== null && !account.defaultAccount && (
                <button type="button" disabled={busy} onClick={() => void archive(!account.archived)}>
                  {account.archived ? 'Wiederherstellen' : 'Archivieren'}
                </button>
              )}
              {account !== null && mergeTargets.length > 0 && (
                <button type="button" disabled={busy} onClick={() => setMerging(true)}>
                  Zusammenführen …
                </button>
              )}
              {account !== null && !used && (
                <button type="button" className="danger" disabled={busy} onClick={() => setConfirmingDelete(true)}>
                  Löschen
                </button>
              )}
            </div>
            <div className="dialog-buttons">
              <button type="button" onClick={onClose}>
                Schließen
              </button>
              <button type="submit" disabled={busy}>
                Speichern
              </button>
            </div>
          </div>
        )}
      </form>
      {historyOpen && account !== null && (
        <BalanceHistoryDialog accountId={account.id} accountName={account.name} onClose={() => setHistoryOpen(false)} />
      )}
    </Dialog>
  )
}
