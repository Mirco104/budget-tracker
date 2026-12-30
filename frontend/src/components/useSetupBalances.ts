import { useReconcile } from '../api/accounts'
import { errorText } from '../api/client'
import type { AccountRole } from '../api/types'
import { formatAmount, parseAmountInput, todayIso } from '../format'
import { useStateInput } from './wealth/useStateInput'

interface Account {
  id: number
  name: string
  role: AccountRole
}

/** The label of the field: a depot has cash next to its assets. */
export const balanceLabel = (role: AccountRole) => (role === 'DEPOT' ? 'Guthaben heute' : 'Kontostand heute')

/**
 * R110: the balances asked for in the rows of a setup step, as of today. What was typed is saved when the step is left;
 * an empty field is skipped. save says whether the step may be left.
 */
export function useSetupBalances() {
  const reconcile = useReconcile()
  const input = useStateInput()
  const text = (id: number) => input.text(String(id), '')

  async function save(accounts: Account[]): Promise<boolean> {
    for (const account of accounts) {
      const typed = text(account.id)
      if (typed.trim() !== '' && parseAmountInput(typed) === null) {
        input.fail(String(account.id), `Bitte ${account.role === 'DEPOT' ? 'das Guthaben' : 'den Kontostand'} von ${account.name} eintragen, z. B. 1.250,00.`)
        return false
      }
    }
    for (const account of accounts) {
      const amount = parseAmountInput(text(account.id))
      if (amount !== null) {
        try {
          await reconcile.mutateAsync({ accountId: account.id, date: todayIso(), amount })
        } catch (e) {
          input.fail(String(account.id), `${account.name}: ${errorText(e, 'Speichern fehlgeschlagen.')}`)
          return false
        }
      }
    }
    input.clear('')
    return true
  }

  return {
    error: input.error,
    saving: reconcile.isPending,
    /** Whether a readable balance is typed for the account. */
    typed: (id: number) => parseAmountInput(text(id)) !== null,
    /** The props of the field of the account. */
    field: (account: Account & { balance: number }) => ({
      inputMode: 'decimal' as const,
      // The cash of a depot is known from its bookings
      placeholder: formatAmount(account.role === 'DEPOT' ? account.balance : 0),
      'aria-label': `${balanceLabel(account.role)} ${account.name}`,
      ...input.field(String(account.id), ''),
    }),
    save,
  }
}

export type SetupBalances = ReturnType<typeof useSetupBalances>
