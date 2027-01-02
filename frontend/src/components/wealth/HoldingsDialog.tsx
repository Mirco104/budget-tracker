import { useState } from 'react'
import type { WealthLevel } from '../../api/types'
import { useAssets, useSaveHoldings, type DepotState, type HoldingsInput, type PriceMode } from '../../api/wealth'
import { formatAmount, parseAmountInput, todayIso, parseDecimal } from '../../format'
import { STATE_ACTIONS } from '../../wealthLevels'
import { ErrorMessage } from '../ui/ErrorMessage'
import { toInput, toPriceInput } from './labels'
import { NewAsset } from './NewAsset'
import { PriceField } from './PriceField'
import { StateDialog } from './StateDialog'
import { useNewAsset } from './useNewAsset'
import { useOneAtATime } from './useOneAtATime'
import { useStateInput } from './useStateInput'

const NEW = 'new'

interface Row {
  assetId: number
  name: string
  priceMode: PriceMode
  /** The state of the day; null for an asset added here. */
  units: number | null
  average: number | null
  price: number | null
  added: boolean
}

/**
 * R74: units, average price and price of every asset and the cash of every depot on a day. With level it also switches
 * the precision (R84), both or none.
 */
export function HoldingsDialog({ level, accountId, title = STATE_ACTIONS.HOLDINGS, onClose, onDone }: {
  level?: WealthLevel
  /** Only this depot (R85); the others stay as they are. */
  accountId?: number
  /** The name of the button that opened it. */
  title?: string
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

  /** One price per asset: the one of the day in any depot, else the last one unless it is from a later day. */
  function priceOf(asset: (typeof assets)[number], depots: DepotState[]): number | null {
    const held = depots.flatMap((d) => d.holdings).find((h) => h.assetId === asset.id)
    return held ? held.price : asset.priceDate && asset.priceDate > date ? null : asset.price
  }

  function rowsOf(depot: DepotState, depots: DepotState[]): Row[] {
    const held = depot.holdings.map((h) => ({
      assetId: h.assetId,
      name: h.name,
      priceMode: h.priceMode,
      units: h.units,
      average: h.averagePrice,
      price: h.price,
      added: false,
    }))
    // Also an asset the user has typed something for and which was not in the depot on the day chosen since
    const extra = assets
      .filter((asset) => !depot.holdings.some((h) => h.assetId === asset.id))
      .filter((asset) => isAdded(depot, asset.id) || input.touchedAny(keyOf(depot, asset.id)))
      .map((asset) => ({
        assetId: asset.id,
        name: asset.name,
        priceMode: asset.priceMode,
        units: null,
        average: null,
        price: priceOf(asset, depots),
        added: true,
      }))
    return [...held, ...extra]
  }

  const keyOf = (depot: DepotState, assetId: number) => `${depot.accountId}.${assetId}.`
  const priceKey = (assetId: number) => `price.${assetId}`
  const isAdded = (depot: DepotState, assetId: number) => added.some((a) => a.accountId === depot.accountId && a.assetId === assetId)

  function add(depot: DepotState, assetId: number) {
    setAdding(null)
    setAddError(null)
    input.setError(null)
    if (!isAdded(depot, assetId)) {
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
      for (const row of rowsOf(depot, depots)) {
        const key = keyOf(depot, row.assetId)
        // The field may show a rounded price; what nobody touched is saved as it was
        const value = (field: string, known: number | null) => (input.touched(field) ? parseDecimal(input.text(field, '')) : known)
        const units = value(`${key}units`, row.units)
        const averagePrice = value(`${key}average`, row.average)
        const price = row.priceMode === 'AUTO' ? null : value(priceKey(row.assetId), row.price)
        if (units === null) {
          input.fail(`${key}units`, `Bitte die Stück von ${row.name} in ${depot.name} eintragen, z. B. 12,5.`)
          return null
        }
        if (averagePrice === null && (units > 0 || input.text(`${key}average`, '').trim() !== '')) {
          input.fail(`${key}average`, `Bitte den Ø Kaufkurs von ${row.name} in ${depot.name} eintragen, z. B. 81,71.`)
          return null
        }
        if (price === null && row.priceMode !== 'AUTO' && input.text(priceKey(row.assetId), '').trim() !== '') {
          input.fail(priceKey(row.assetId), `Bitte den Kurs von ${row.name} in ${depot.name} eintragen, z. B. 98,00.`)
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
        input.refuse(e, 'Der Bestand konnte nicht gespeichert werden.', (i, j, field) => {
          const depot = states[i]
          const assetId = depots[i].holdings.at(j)?.assetId
          if (j < 0 || assetId === undefined) {
            return { key: `${depot.accountId}.cash`, names: [depot.name] }
          }
          const name = rowsOf(depot, states).find((r) => r.assetId === assetId)?.name
          return {
            key: field === 'price' ? priceKey(assetId) : keyOf(depot, assetId) + (field === 'averagePrice' ? 'average' : 'units'),
            names: [depot.name, ...(name ? [name] : [])],
          }
        })
      }
    })
  }

  return (
    <StateDialog
      title={title}
      accountId={accountId}
      input={input}
      date={{ value: date, onChange: setDate }}
      submitLabel="Speichern"
      busy={save.isPending}
      onSubmit={(depots) => void submit(depots)}
      onClose={onClose}
      depot={(depot, depots) => {
        const rows = rowsOf(depot, depots)
        return (
          <>
            <label className="field w-state-cash">
              Guthaben
              <input inputMode="decimal" placeholder="0,00" aria-label={`Guthaben ${depot.name}`} {...input.field(`${depot.accountId}.cash`, formatAmount(depot.cash))} />
            </label>
            {rows.map((row) => {
              const key = keyOf(depot, row.assetId)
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
                    <input inputMode="decimal" placeholder="0" autoFocus={isAdded(depot, row.assetId)} aria-label={`Stück ${row.name}`} {...input.field(`${key}units`, row.units === null ? '' : toInput(row.units))} />
                  </label>
                  <label className="field">
                    Ø Kaufkurs
                    <input inputMode="decimal" placeholder="0,00" aria-label={`Ø Kaufkurs ${row.name}`} {...input.field(`${key}average`, toPriceInput(row.average))} />
                  </label>
                  <PriceField automatic={row.priceMode === 'AUTO'}>
                    <input
                      inputMode="decimal"
                      placeholder={row.priceMode === 'AUTO' ? '–' : '0,00'}
                      aria-label={`Aktueller Kurs ${row.name}${row.priceMode === 'AUTO' ? '' : ' (optional)'}`}
                      disabled={row.priceMode === 'AUTO'}
                      {...input.field(priceKey(row.assetId), toPriceInput(row.price))}
                    />
                  </PriceField>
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
