import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { ApiError, errorText } from '../../api/client'
import { useCreateAsset, useCreateTrade, useCreateWealthItem, useQuoteLookup, useQuoteSources, useWealth, type WealthItemClass } from '../../api/wealth'
import { parseAmountInput, todayIso, parseDecimal } from '../../format'
import { useWealthLevel } from '../../useWealthLevel'
import { AccountDialog } from '../AccountDialog'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { Segmented } from '../ui/Segmented'
import { draftError, draftFields, newDraft, type AssetDraft } from './assetDraft'
import { AssetFields } from './AssetFields'
import { DEBT_CLASSES, REAL_CLASSES } from './labels'
import { PriceField } from './PriceField'

type Tab = 'holding' | 'real' | 'debt'

const TABS: { value: Tab; label: string }[] = [
  { value: 'holding', label: 'Bestand' },
  { value: 'real', label: 'Sachwert' },
  { value: 'debt', label: 'Schuld' },
]

/**
 * Decision 126: "Bestehende Vermögenswerte": units already in a depot (Bestand, R57), a real asset or a debt (R68). A new
 * asset for a purchase comes from "Kauf oder Verkauf". With Gesamtwert there is no holding (R83).
 */
export function AddWealthDialog({ onClose, initial = 'holding' }: { onClose: () => void; initial?: Tab }) {
  const tabs = useWealthLevel() === 'TOTAL' ? TABS.filter((t) => t.value !== 'holding') : TABS
  const [chosen, setTab] = useState<Tab>(initial)
  const tab = tabs.some((t) => t.value === chosen) ? chosen : tabs[0].value
  return (
    <Dialog title="Bestehende Vermögenswerte" onClose={onClose}>
      <Segmented label="Art" className="wealth-add-tabs" options={tabs} value={tab} onChange={setTab} />
      {tab === 'holding' ? <HoldingForm onClose={onClose} /> : <ItemForm key={tab} kind={tab} onClose={onClose} />}
    </Dialog>
  )
}

function Actions({ error, busy, label, onClose }: { error: string | null; busy: boolean; label: string; onClose: () => void }) {
  return (
    <div className="dialog-actions">
      <ErrorMessage>{error}</ErrorMessage>
      <div />
      <div className="dialog-buttons">
        <button type="button" onClick={onClose}>
          Abbrechen
        </button>
        <button type="submit" className="primary" disabled={busy}>
          {label}
        </button>
      </div>
    </div>
  )
}

/** Decision 126: without a depot the account window opens with the Kontoart Depot, in place. */
export function NoDepot() {
  const [creating, setCreating] = useState(false)
  return (
    <div className="card empty wealth-no-depot">
      <p>Noch kein Depot.</p>
      <button type="button" className="primary" onClick={() => setCreating(true)}>
        + Depot anlegen
      </button>
      {creating && <AccountDialog account={null} initialRole="DEPOT" onClose={() => setCreating(false)} />}
    </div>
  )
}

/** R57, decision 126: units and average price of an asset already in a depot, without money and without a purchase. */
function HoldingForm({ onClose }: { onClose: () => void }) {
  const depots = (useBankAccounts().data ?? []).filter((a) => a.role === 'DEPOT' && !a.archived)
  const sources = useQuoteSources().data
  const create = useCreateAsset()
  const trade = useCreateTrade()
  const [draft, setDraft] = useState<AssetDraft>(() => newDraft(sources))
  const [depotId, setDepotId] = useState('')
  const [units, setUnits] = useState('')
  const [average, setAverage] = useState('')
  const [date, setDate] = useState(todayIso())
  const [price, setPrice] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const found = useQuoteLookup(draft.mode === 'AUTO' ? (draft.hit?.key ?? null) : null).isSuccess
  const depot = depotId !== '' ? depotId : depots.length > 0 ? String(depots[0].id) : ''

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    const missing = draftError(draft, found)
    if (missing) {
      setError(missing)
      return
    }
    const openingUnits = parseDecimal(units)
    if (openingUnits === null || openingUnits <= 0) {
      setError('Bitte die Stück eintragen, z. B. 12,5.')
      return
    }
    const openingPrice = parseDecimal(average)
    const todayPrice = price.trim() === '' ? null : parseDecimal(price)
    if (openingPrice === null) {
      setError('Bitte den Ø Kaufkurs eintragen, z. B. 81,71.')
      return
    }
    if (draft.mode === 'MANUAL' && price.trim() !== '' && todayPrice === null) {
      setError('Bitte den aktuellen Kurs eintragen, z. B. 98,00.')
      return
    }
    setBusy(true)
    create
      .mutateAsync({
        ...draftFields(draft),
        depotAccountId: Number(depot),
        openingUnits,
        openingPrice,
        openingDate: date,
        price: draft.mode === 'MANUAL' ? todayPrice : null,
      })
      .catch((e: unknown) => {
        // Decision 127: the asset is already there; the holding goes to it in this depot
        if (e instanceof ApiError && e.problem.status === 409 && e.problem.existingId != null) {
          return trade.mutateAsync({
            assetId: e.problem.existingId,
            kind: 'HOLDING',
            date,
            units: openingUnits,
            price: openingPrice,
            fee: 0,
            depotAccountId: Number(depot),
            accountId: null,
            transactionId: null,
          })
        }
        throw e
      })
      .then(onClose)
      .catch((e: unknown) => {
        setError(errorText(e, 'Speichern fehlgeschlagen.'))
        setBusy(false)
      })
  }

  if (depots.length === 0) {
    return <NoDepot />
  }

  return (
    <form className="booking-form" noValidate onSubmit={handleSubmit}>
      <AssetFields draft={draft} onChange={setDraft} />
      <label className="field">
        Depot
        <select value={depot} onChange={(e) => setDepotId(e.target.value)}>
          {depots.map((d) => (
            <option key={d.id} value={d.id}>
              {d.name}
            </option>
          ))}
        </select>
      </label>
      <div className="field-row holding-row">
        <label className="field">
          Stück
          <input inputMode="decimal" placeholder="z. B. 12,5" value={units} onChange={(e) => setUnits(e.target.value)} />
        </label>
        <label className="field">
          Ø Kaufkurs
          <span className="unit-input">
            <input inputMode="decimal" aria-label="Ø Kaufkurs" placeholder="z. B. 81,71" value={average} onChange={(e) => setAverage(e.target.value)} />
            <span className="unit">€</span>
          </span>
        </label>
        <label className="field">
          Stand vom
          <input type="date" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
        </label>
      </div>
      {draft.mode === 'MANUAL' && (
        <PriceField>
          <span className="unit-input">
            <input inputMode="decimal" aria-label="Aktueller Kurs (optional)" placeholder="0,00" value={price} onChange={(e) => setPrice(e.target.value)} />
            <span className="unit">€</span>
          </span>
        </PriceField>
      )}
      <Actions error={error} busy={busy} label="Bestand eintragen" onClose={onClose} />
    </form>
  )
}

function ItemForm({ kind, onClose }: { kind: 'real' | 'debt'; onClose: () => void }) {
  const create = useCreateWealthItem()
  const realAssets = useWealth().data?.realAssetList ?? []
  const classes = kind === 'real' ? REAL_CLASSES : DEBT_CLASSES
  const [name, setName] = useState('')
  const [itemClass, setItemClass] = useState<WealthItemClass>(classes[0].value)
  const [value, setValue] = useState('')
  const [linked, setLinked] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    const amount = parseAmountInput(value)
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    if (amount === null || amount < 0) {
      setError('Bitte einen Betrag wie 1.234,56 eingeben.')
      return
    }
    setBusy(true)
    create
      .mutateAsync({
        kind: kind === 'real' ? 'REAL' : 'DEBT',
        name: name.trim(),
        itemClass,
        linkedItemId: linked === '' ? null : Number(linked),
        value: amount,
        valueDate: null,
      })
      .then(onClose)
      .catch((e: unknown) => {
        setError(errorText(e, 'Speichern fehlgeschlagen.'))
        setBusy(false)
      })
  }

  return (
    <form className="booking-form" noValidate onSubmit={handleSubmit}>
      <label className="field">
        Name
        <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
      </label>
      <div className="field-row">
        <label className="field">
          Art
          <select value={itemClass} onChange={(e) => setItemClass(e.target.value as WealthItemClass)}>
            {classes.map((c) => (
              <option key={c.value} value={c.value}>
                {c.label}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          {kind === 'real' ? 'Wert heute' : 'Restschuld heute'}
          <input inputMode="decimal" placeholder="0,00" value={value} onChange={(e) => setValue(e.target.value)} />
        </label>
      </div>
      {kind === 'debt' && realAssets.length > 0 && (
        <label className="field">
          Gehört zu (optional)
          <select value={linked} onChange={(e) => setLinked(e.target.value)}>
            <option value="">keinem Sachwert</option>
            {realAssets.map((r) => (
              <option key={r.id} value={r.id}>
                {r.name}
              </option>
            ))}
          </select>
        </label>
      )}
      <Actions error={error} busy={busy} label={kind === 'real' ? 'Sachwert anlegen' : 'Schuld anlegen'} onClose={onClose} />
    </form>
  )
}
