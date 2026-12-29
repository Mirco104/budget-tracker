import { errorText } from '../../api/client'
import { useSettleRefund, type PotSettlement } from '../../api/pots'
import type { PotAccount } from '../../api/types'
import { formatEuro } from '../../format'
import { ErrorMessage } from '../ui/ErrorMessage'
import { RESERVE_COLOR } from './savingLabels'
import { useOneAtATime } from './useOneAtATime'

/**
 * R94: per account the balance with the saving goals and reserves on it and what is free or missing. R95: what another
 * account has paid from them already can be transferred there.
 */
export function MoneyPlaces({ accounts, colorOf, onDone }: {
  accounts: PotAccount[]
  colorOf: (goalId: number) => string
  onDone: (message: string) => void
}) {
  const settle = useSettleRefund()
  const oneAtATime = useOneAtATime()

  function answer(input: PotSettlement, message: string) {
    void oneAtATime(async () => {
      try {
        await settle.mutateAsync(input)
        onDone(message)
      } catch {
        // The error stands below the accounts
      }
    })
  }

  return (
    <section className="card">
      {accounts.map((account) => {
        const { refund, toMove, missing } = account
        const hints = [
          toMove && {
            amount: toMove.amount,
            text: `liegen noch auf dem ${toMove.fromAccountName}`,
            direction: `${toMove.fromAccountName} → ${account.name}`,
            input: (book: boolean): PotSettlement => ({ accountId: account.accountId, action: book ? 'TRANSFER' : 'KEEP', kind: 'LEFTOVER' }),
          },
          refund && {
            amount: refund.amount,
            text: `sind schon vom ${refund.toName} bezahlt`,
            direction: `${account.name} → ${refund.toName}`,
            input: (book: boolean): PotSettlement => ({ fromAccountId: account.accountId, toAccountId: refund.toAccountId, book }),
          },
        ].filter((hint) => hint !== null)
        const parts = account.parts
          .filter((p) => p.amount > 0)
          .map((p) => ({ ...p, color: p.kind === 'GOAL' && p.id !== null ? colorOf(p.id) : RESERVE_COLOR }))
        return (
          <section key={account.accountId} className="money-place" aria-label={account.name}>
            <div className="w-row">
              <strong>{account.name}</strong>
              <b className="num">{formatEuro(account.balance)}</b>
            </div>
            <div className="w-saving-bar" aria-hidden="true">
              {parts.map((p) => (
                <i key={`${p.kind}-${p.id}`} style={{ flex: p.amount, background: p.color }} />
              ))}
              {account.free > 0 && missing <= 0 && <i style={{ flex: account.free, background: 'var(--surface-3)' }} />}
            </div>
            <div className="w-saving-keys">
              {parts.map((p) => (
                <span key={`${p.kind}-${p.id}`}>
                  <span className="w-pdot" style={{ background: p.color }} />
                  {p.name} <span className="num">{formatEuro(p.amount)}</span>
                </span>
              ))}
              {missing > 0 ? (
                <b className="neg">es fehlen {formatEuro(missing)}</b>
              ) : (
                <span>
                  <span className="w-pdot" style={{ background: 'var(--line-strong)' }} />
                  frei <span className="num">{formatEuro(account.free)}</span>
                </span>
              )}
            </div>
            {hints.map(({ amount, text, direction, input }) => (
              <div key={text} className="money-refund">
                <span>
                  {formatEuro(amount)} {text}
                  <small className="money-direction">{direction}</small>
                </span>
                <span className="goal-actions">
                  <button type="button" disabled={settle.isPending} onClick={() => answer(input(false), 'Erledigt.')}>
                    Nicht nötig
                  </button>
                  <button type="button" className="primary" disabled={settle.isPending} onClick={() => answer(input(true), `${formatEuro(amount)} umgebucht.`)}>
                    Umbuchung eintragen
                  </button>
                </span>
              </div>
            ))}
          </section>
        )
      })}
      <ErrorMessage>{settle.isError && errorText(settle.error, 'Das hat nicht geklappt.')}</ErrorMessage>
    </section>
  )
}
