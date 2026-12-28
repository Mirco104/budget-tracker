import { errorText } from '../../api/client'
import { useSaveTax, useSaveTotals, type DepotState, type TaxData } from '../../api/wealth'
import { formatAmount, parseDecimal, todayIso } from '../../format'
import { taxInput } from './taxInput'
import { useStateInput } from './useStateInput'

// The two steps of the setup with fields on the page: what was typed is saved when the step is left. save says whether
// the step may be left.

const shown = (amount: number | null) => (amount === null ? '' : formatAmount(amount))

/**
 * R85: the step Depots with Gesamtwert: one value per depot, as of today (R75); an empty field is not saved. Going on
 * (confirm) also saves the shown values nobody touched, unless today has one already.
 */
export function useSetupTotals(depots: DepotState[]) {
  const totals = useSaveTotals()
  const input = useStateInput()

  async function save(confirm: boolean): Promise<boolean> {
    const changed: { accountId: number; total: number }[] = []
    for (const depot of depots) {
      const key = String(depot.accountId)
      const text = input.text(key, shown(depot.total))
      if ((input.touched(key) || (confirm && depot.totalDate !== todayIso())) && text.trim() !== '') {
        const total = parseDecimal(text)
        if (total === null) {
          input.fail(key, `Bitte den Gesamtwert von ${depot.name} eintragen, z. B. 5.200,00.`)
          return false
        }
        changed.push({ accountId: depot.accountId, total })
      }
    }
    if (changed.length > 0) {
      try {
        await totals.mutateAsync({ date: todayIso(), depots: changed })
      } catch (e) {
        input.refuse(e, 'Der Gesamtwert konnte nicht gespeichert werden.', (i) => ({
          key: String(changed[i].accountId),
          names: depots.filter((d) => d.accountId === changed[i].accountId).map((d) => d.name),
        }))
        return false
      }
    }
    input.clear('')
    return true
  }

  return { error: input.error, field: (depot: DepotState) => input.field(String(depot.accountId), shown(depot.total)), save }
}

const ALLOWANCE = 'allowance'

/** R85: the step Freistellungsauftrag: the allowance and an order per bank (R67); an empty field is no order. */
export function useSetupTax(year: number, data: TaxData | undefined) {
  const tax = useSaveTax(year)
  const input = useStateInput()
  const banks = data?.banks ?? []
  const text = (bank: { bankId: number; order: number | null }) => input.text(String(bank.bankId), shown(bank.order))
  const allowance = Number(input.text(ALLOWANCE, String(data?.allowance ?? 0)))

  async function save(): Promise<boolean> {
    const orders: Record<number, { amount: number | null }> = {}
    for (const bank of banks) {
      if (input.touched(String(bank.bankId))) {
        const amount = parseDecimal(text(bank))
        if (amount === null && text(bank).trim() !== '') {
          input.fail(String(bank.bankId), `Bitte den Auftrag für ${bank.bank} eintragen, z. B. 500,00.`)
          return false
        }
        orders[bank.bankId] = { amount }
      }
    }
    if (data && (input.touched(ALLOWANCE) || Object.keys(orders).length > 0)) {
      try {
        await tax.mutateAsync(taxInput(data, { allowance, orders }))
      } catch (e) {
        input.setError(errorText(e, 'Die Freistellungsaufträge konnten nicht gespeichert werden.'))
        return false
      }
    }
    input.clear('')
    return true
  }

  return {
    error: input.error,
    allowance,
    allowanceField: input.field(ALLOWANCE, String(data?.allowance ?? 0)),
    field: (bank: { bankId: number; order: number | null }) => input.field(String(bank.bankId), shown(bank.order)),
    /** Null while an order is no number. */
    ordered: banks.some((bank) => text(bank).trim() !== '' && parseDecimal(text(bank)) === null)
      ? null
      : Math.round(banks.reduce((sum, bank) => sum + (parseDecimal(text(bank)) ?? 0), 0) * 100) / 100,
    save,
  }
}

export type SetupTotals = ReturnType<typeof useSetupTotals>
export type SetupTax = ReturnType<typeof useSetupTax>
