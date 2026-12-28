import { useState } from 'react'
import { errorText } from '../../api/client'
import type { WealthLevel } from '../../api/types'
import { useAssets, useSaveHoldings, type DepotState, type HoldingsInput, type PriceMode } from '../../api/wealth'
import { formatAmount, parseAmountInput, todayIso } from '../../format'
import { STATE_ACTIONS } from '../../wealthLevels'
import { ErrorMessage } from '../ui/ErrorMessage'
import { parseDecimal, toInput, toPriceInput } from './labels'
import { NewAsset } from './NewAsset'
import { StateDialog } from './StateDialog'
import { useNewAsset } from './useNewAsset'
import { useOneAtATime } from './useOneAtATime'
import { useStateInput } from './useStateInput'

const NEW = 'new'

interface Row {
  assetId: number
  name: string
  priceMode: PriceMode
  /** The last state; null for an asset added here. */
  units: number | null
  average: number | null
  price: number | null
  added: boolean
}

/**
 * R74: units, average price and price of every asset and the cash of every depot on a day. With level it also switches
 * the precision (R84), both or none.
 */
export function HoldingsDialog({ level, accountId, onClose, onDone }: {
  level?: WealthLevel
  /** Only this depot (R85); the others stay as they are. */
  accountId?: number
  onClose: () => void
  onDone: (message: string) => void
}) {
  const assets = useAssets().data ?? []
  const save = useSaveHoldings()
  const input = useStateInput()
  const newAsset = useNewAsset()
  const oneAtATime = useOneAtATime()
  const [date, setDate] = useState(todayIso())
  const [added, setAdded] = useState<{ accountId: number; assetId: number }[]>([])
  /** The depot "+ Neue Anlage" is open in, and what went wrong there. */
  const [adding, setAdding] = useState<number | null>(null)
  const [addError, setAddError] = useState<string | null>(null)

  function rowsOf(depot: DepotState): Row[] {
    const held = depot.holdings.map((h) => ({
      assetId: h.assetId,
      name: h.name,
      priceMode: h.priceMode,
      units: h.units,
      average: h.averagePrice,
      price: h.price,
      added: false,
    }))
    const extra = added
      .filter((a) => a.accountId === depot.accountId && !depot.holdings.some((h) => h.assetId === a.assetId))
      .flatMap((a) => assets.filter((asset) => asset.id === a.assetId))
      .map((asset) => ({
        assetId: asset.id,
        name: asset.name,
        priceMode: asset.priceMode,
        units: null,
        average: null,
        price: asset.price,
        added: true,
      }))
    return [...held, ...extra]
  }

  const keyOf = (depot: DepotState, row: Row) => `${depot.accountId}.${row.assetId}.`

  function add(depot: DepotState, assetId: number) {
    setAdding(null)
    setAddError(null)
    input.setError(null)
    if (!rowsOf(depot).some((r) => r.assetId === assetId)) {
      setAdded([...added, { accountId: depot.accountId, assetId }])
    }
  }

  async function saveNew(depot: DepotState) {
    const saved = await newAsset.save()
    if ('error' in saved) {
      setAddError(saved.error)
      return
    }
    add(depot, saved.id)
    setAddError(saved.notice)
  }

  /** The request, or null when a field is wrong; the dialog then says which one. */
  function read(depots: DepotState[]): HoldingsInput['depots'] | null {
    const result: HoldingsInput['depots'] = []
    for (const depot of depots) {
      const cashKey = `${depot.accountId}.cash`
      const cash = parseAmountInput(input.text(cashKey, formatAmount(depot.cash)))
      if (cash === null) {
        input.fail(cashKey, `Bitte das Guthaben von ${depot.name} eintragen, z. B. 120,00.`)
        return null
      }
      const holdings: HoldingsInput['depots'][number]['holdings'] = []
      for (const row of rowsOf(depot)) {
        const key = keyOf(depot, row)
        // The field may show a rounded price; what nobody touched is saved as it was
        const value = (field: string, known: number | null) =>
          input.touched(key + field) ? parseDecimal(input.text(key + field, '')) : known
        const units = value('units', row.units)
        const averagePrice = value('average', row.average)
        const price = row.priceMode === 'AUTO' ? null : value('price', row.price)
        if (units === null) {
          input.fail(`${key}units`, `Bitte die Stück von ${row.name} eintragen, z. B. 12,5.`)
          return null
        }
        if (averagePrice === null && units > 0) {
          input.fail(`${key}average`, `Bitte den Ø Kaufkurs von ${row.name} eintragen, z. B. 81,71.`)
          return null
        }
        if (price === null && row.priceMode !== 'AUTO' && input.text(`${key}price`, '').trim() !== '') {
          input.fail(`${key}price`, `Bitte den Kurs von ${row.name} eintragen, z. B. 98,00.`)
          return null
        }
        holdings.push({ assetId: row.assetId, units, averagePrice, price })
      }
      result.push({ accountId: depot.accountId, cash, holdings })
    }
    return result
  }

  async function submit(states: DepotState[]) {
    if (adding !== null && newAsset.touched) {
      input.setError('Bitte zuerst die neue Anlage anlegen.')
      return
    }
    if (date === '') {
      input.setError('Bitte ein Datum wählen.')
      return
    }
    const depots = read(states)
    if (depots === null) {
      return
    }
    await oneAtATime(async () => {
      try {
        await save.mutateAsync({ date, depots, level: level === 'TOTAL' ? undefined : level })
        onDone('Bestand gespeichert.')
      } catch (e) {
        input.setError(errorText(e, 'Der Bestand konnte nicht gespeichert werden.'))
      }
    })
  }

  return (
    <StateDialog
      title={STATE_ACTIONS.HOLDINGS}
      accountId={accountId}
      input={input}
      date={{ value: date, onChange: setDate }}
      submitLabel="Speichern"
      busy={save.isPending}
      onSubmit={(depots) => void submit(depots)}
      onClose={onClose}
      depot={(depot) => {
        const rows = rowsOf(depot)
        return (
          <>
            <label className="field w-state-cash">
              Guthaben
              <input inputMode="decimal" placeholder="0,00" aria-label={`Guthaben ${depot.name}`} {...input.field(`${depot.accountId}.cash`, formatAmount(depot.cash))} />
            </label>
            {rows.map((row) => {
              const key = keyOf(depot, row)
              return (
                <div key={row.assetId} className="w-state-row" role="group" aria-label={row.name}>
                  <span className="w-state-name">
                    {row.name}
                    {row.added && (
                      <button
                        type="button"
                        className="w-x"
                        aria-label={`${row.name} entfernen`}
                        onClick={() => {
                          setAdded(added.filter((a) => a.accountId !== depot.accountId || a.assetId !== row.assetId))
                          input.clear(key)
                        }}
                      >
                        ×
                      </button>
                    )}
                  </span>
                  <label className="field">
                    Stück
                    {/* The units of the asset just added are next to type */}
                    <input inputMode="decimal" placeholder="0" autoFocus={row.added} aria-label={`Stück ${row.name}`} {...input.field(`${key}units`, row.units === null ? '' : toInput(row.units))} />
                  </label>
                  <label className="field">
                    Ø Kaufkurs
                    <input inputMode="decimal" placeholder="0,00" aria-label={`Ø Kaufkurs ${row.name}`} {...input.field(`${key}average`, toPriceInput(row.average))} />
                  </label>
                  <label className="field">
                    {row.priceMode === 'AUTO' ? 'Kurs, automatisch' : 'Kurs'}
                    <input
                      inputMode="decimal"
                      placeholder={row.priceMode === 'AUTO' ? '–' : '0,00'}
                      aria-label={`Kurs ${row.name}`}
                      disabled={row.priceMode === 'AUTO'}
                      {...input.field(`${key}price`, toPriceInput(row.price))}
                    />
                  </label>
                </div>
              )
            })}
            {adding === depot.accountId ? (
              <NewAsset
                newAsset={newAsset}
                onSave={() => void saveNew(depot)}
                onCancel={() => {
                  newAsset.reset()
                  setAdding(null)
                  setAddError(null)
                }}
              />
            ) : (
              <select
                aria-label={`Anlage in ${depot.name} hinzufügen`}
                value=""
                disabled={adding !== null}
                onChange={(e) => {
                  setAddError(null)
                  if (e.target.value === NEW) {
                    setAdding(depot.accountId)
                  } else {
                    add(depot, Number(e.target.value))
                  }
                }}
              >
                <option value="">+ Anlage hinzufügen</option>
                {assets
                  .filter((a) => !rows.some((r) => r.assetId === a.id))
                  .map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.name}
                    </option>
                  ))}
                <option value={NEW}>+ Neue Anlage</option>
              </select>
            )}
            {adding === depot.accountId && <ErrorMessage>{addError}</ErrorMessage>}
          </>
        )
      }}
    />
  )
}
