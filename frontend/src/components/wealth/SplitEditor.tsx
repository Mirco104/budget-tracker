import { useState } from 'react'
import { formatAmount, formatEuro, parseDecimal } from '../../format'
import { ErrorMessage } from '../ui/ErrorMessage'
import { formatUnits } from './labels'
import { NewAsset } from './NewAsset'
import { SriBadge } from './SriBadge'
import type { Split } from './useSplit'

const NEW = 'new'

/** "Aufteilung" of an amount to assets, with "+ Neue Anlage" inside (R80, R82). */
export function SplitEditor({ split, total, about, onAdded }: {
  split: Split
  /** The amount to distribute, null while it is not entered. */
  total: number | null
  /** About how many units an amount is, null when unknown. */
  about?: (assetId: number) => number | null
  /** An asset was added, so an error about it is over. */
  onAdded?: () => void
}) {
  const { assets, rows, setRows } = split
  const [error, setError] = useState<string | null>(null)
  const [added, setAdded] = useState<number | null>(null)
  const rest = total === null ? null : split.rest(total)

  function add(assetId: number) {
    setError(null)
    split.setAdding(false)
    setAdded(assetId)
    onAdded?.()
    if (!rows.some((r) => r.assetId === assetId)) {
      setRows([...rows, { assetId, amount: rest !== null && rest > 0 ? formatAmount(rest) : '' }])
    }
  }

  async function saveNew() {
    const saved = await split.newAsset.save()
    if ('error' in saved) {
      setError(saved.error)
      return
    }
    add(saved.id)
    setError(saved.notice)
  }

  return (
    <div className="w-split" role="group" aria-label="Aufteilung">
      <strong>Aufteilung</strong>
      {rows.map((row, index) => {
        const asset = assets.find((a) => a.id === row.assetId)
        const name = asset?.name ?? 'Anlage'
        const units = about?.(row.assetId) ?? null
        return (
          <div key={row.assetId} className="w-split-row">
            <span>
              {name} {asset && <SriBadge sri={asset.sri} />}
              {units !== null && (
                <>
                  <br />
                  <span className="hint">ca. {formatUnits(units)} Stück</span>
                </>
              )}
            </span>
            <input
              inputMode="decimal"
              // The amount of the asset just added is next to type
              autoFocus={row.assetId === added}
              aria-label={`Betrag ${name}`}
              aria-invalid={row.amount.trim() !== '' && parseDecimal(row.amount) === null ? true : undefined}
              placeholder="0,00"
              value={row.amount}
              onChange={(e) => setRows(rows.map((r, i) => (i === index ? { ...r, amount: e.target.value } : r)))}
            />
            <button
              type="button"
              className="w-x"
              aria-label={`${name} entfernen`}
              onClick={() => setRows(rows.filter((_, i) => i !== index))}
            >
              ×
            </button>
          </div>
        )
      })}
      {split.formOpen ? (
        <NewAsset
          newAsset={split.newAsset}
          onSave={() => void saveNew()}
          onCancel={
            assets.length > 0
              ? () => {
                  split.newAsset.reset()
                  split.setAdding(false)
                  setError(null)
                }
              : undefined
          }
        />
      ) : (
        <select
          aria-label="Anlage hinzufügen"
          value=""
          onChange={(e) => (e.target.value === NEW ? split.setAdding(true) : add(Number(e.target.value)))}
        >
          <option value="">+ Anlage hinzufügen</option>
          {/* R108: a chosen asset stays in the list, so nobody searches for it */}
          {assets.map((a) => {
            const chosen = rows.some((r) => r.assetId === a.id)
            return (
              <option key={a.id} value={a.id} disabled={chosen}>
                {chosen ? `${a.name} · schon dabei` : a.name}
              </option>
            )
          })}
          <option value={NEW}>+ Neue Anlage</option>
        </select>
      )}
      <ErrorMessage>{error}</ErrorMessage>
      {split.wrong !== null && (
        <div className="w-effect out" role="status">
          <b>{split.wrong}</b>
        </div>
      )}
      {rest !== null && (
        <div className={rest < 0 ? 'w-effect out' : rest === 0 ? 'w-effect save' : 'w-effect neutral'} role="status">
          <b>{rest < 0 ? `${formatEuro(-rest)} zu viel verteilt` : rest === 0 ? 'Ganz verteilt' : `Offen: ${formatEuro(rest)}`}</b>
        </div>
      )}
    </div>
  )
}
