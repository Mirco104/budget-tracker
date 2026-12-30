import { useState } from 'react'
import { errorText } from '../../api/client'
import type { Transaction } from '../../api/types'
import { useAssets, useAssignIncome } from '../../api/wealth'
import { useWealthLevel } from '../../useWealthLevel'
import { formatUnits } from './labels'
import { ErrorMessage } from '../ui/ErrorMessage'
import { TradeDialog } from './TradeDialog'

/**
 * Section 28 in the booking dialog: the asset a booking belongs to. An income gets "gehört zu Anlage" (R59), any other
 * booking can become the money side of a buy or sale (R57, R70). Only with assets, and
 * not with Gesamtwert (R83).
 */
export function AssetLink({ entry }: { entry: Transaction }) {
  const assets = useAssets().data ?? []
  const level = useWealthLevel()
  const assign = useAssignIncome()
  const [trading, setTrading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  if (assets.length === 0 || level === 'TOTAL') {
    return null
  }
  const income = entry.amount > 0 && !entry.transfer
  if (entry.assetId != null && !income) {
    return (
      <p className="hint">
        Gehört zu {entry.assetName}
        {entry.units != null ? ` · ${formatUnits(entry.units)} Stück` : ''}
      </p>
    )
  }
  if (income) {
    return (
      <label className="field">
        Ausschüttung? Gehört zu Anlage
        <select
          value={entry.assetId ?? ''}
          onChange={(e) =>
            void assign
              .mutateAsync({ transactionId: entry.id, assetId: e.target.value === '' ? null : Number(e.target.value) })
              .catch((err: unknown) => setError(errorText(err, 'Speichern fehlgeschlagen.')))
          }
        >
          <option value="">keiner Anlage</option>
          {assets.map((a) => (
            <option key={a.id} value={a.id}>
              {a.name}
            </option>
          ))}
        </select>
        <ErrorMessage>{error}</ErrorMessage>
      </label>
    )
  }
  return (
    <>
      <button type="button" className="link-button" onClick={() => setTrading(true)}>
        Wertpapierkauf? Anlage und Stück ergänzen
      </button>
      {trading && <TradeDialog booking={entry} onClose={() => setTrading(false)} />}
    </>
  )
}
