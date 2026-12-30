import type { TaxData, TaxInput } from '../../api/wealth'

/**
 * The whole input of a year with the allowance or some orders changed (by bank); the backend stores all orders of a year
 * at once.
 */
export function taxInput(data: TaxData, change: { allowance?: number; orders?: Record<number, Partial<TaxInput['orders'][number]>> }): TaxInput {
  return {
    allowance: change.allowance ?? data.allowance,
    orders: data.banks.map((b) => ({ bankId: b.bankId, amount: b.order, brokerUsed: b.broker, brokerDate: b.brokerDate, ...change.orders?.[b.bankId] })),
  }
}
