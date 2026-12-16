import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { errorText } from '../../api/client'
import { useCreateAsset, useCreateWealthItem, useWealth, type AssetClass, type WealthItemClass } from '../../api/wealth'
import { parseAmountInput } from '../../format'
import { ROUTES } from '../../router'
import { Dialog } from '../ui/Dialog'
import { Segmented } from '../ui/Segmented'
import { ASSET_CLASSES, DEBT_CLASSES, parseDecimal, REAL_CLASSES } from './labels'
import { SriPicker } from './SriPicker'
import { TradeDialog } from './TradeDialog'

type Tab = 'asset' | 'real' | 'debt'

const TABS: { value: Tab; label: string }[] = [
  { value: 'asset', label: 'Anlage' },
  { value: 'real', label: 'Sachwert' },
  { value: 'debt', label: 'Schuld' },
]

/** Section 28: "Was möchtest du hinzufügen?" an asset in a depot (R56, R57), a real asset or a debt (R68). */
export function AddWealthDialog({ onClose, initial = 'asset' }: { onClose: () => void; initial?: Tab }) {
  const [tab, setTab] = useState<Tab>(initial)
  // "Nein, ich kaufe jetzt": the new asset goes on to "Kauf oder Verkauf"
  const [buying, setBuying] = useState<number | null>(null)
  if (buying !== null) {
    return <TradeDialog assetId={buying} onClose={onClose} />
  }
  return (
    <Dialog title="Was möchtest du hinzufügen?" onClose={onClose}>
      <Segmented label="Art" className="wealth-add-tabs" options={TABS} value={tab} onChange={setTab} />
      {tab === 'asset' ? <AssetForm onClose={onClose} onBuy={setBuying} /> : <ItemForm key={tab} kind={tab} onClose={onClose} />}
    </Dialog>
  )
}

function Actions({ busy, label, onClose }: { busy: boolean; label: string; onClose: () => void }) {
  return (
    <div className="dialog-actions">
      <div />
      <div className="dialog-buttons">
        <button type="button" onClick={onClose}>
          Abbrechen
        </button>
        <button type="submit" disabled={busy}>
          {label}
        </button>
      </div>
    </div>
  )
}

function AssetForm({ onClose, onBuy }: { onClose: () => void; onBuy: (id: number) => void }) {
  const depots = (useBankAccounts().data ?? []).filter((a) => a.role === 'DEPOT' && !a.archived)
  const create = useCreateAsset()
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [assetClass, setAssetClass] = useState<AssetClass>('ETF')
  const [sri, setSri] = useState(4)
  const [depotId, setDepotId] = useState('')
  const [held, setHeld] = useState<'yes' | 'no'>('yes')
  const [units, setUnits] = useState('')
  const [average, setAverage] = useState('')
  const [price, setPrice] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const crypto = assetClass === 'CRYPTO'
  const depot = depotId !== '' ? depotId : depots.length > 0 ? String(depots[0].id) : ''

  function chooseClass(next: AssetClass) {
    setAssetClass(next)
    // F3: without a key information document the user chooses the SRI, suggestion 7
    if (next === 'CRYPTO') {
      setSri(7)
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    if (name.trim() === '' || code.trim() === '') {
      setError(crypto ? 'Bitte Name und Symbol eintragen.' : 'Bitte Name und ISIN eintragen.')
      return
    }
    if (depot === '') {
      setError('Bitte zuerst ein Depot anlegen.')
      return
    }
    const openingUnits = held === 'yes' ? parseDecimal(units) : null
    if (held === 'yes' && openingUnits === null) {
      setError('Bitte die Stück eintragen, z. B. 12,5.')
      return
    }
    const openingPrice = average.trim() === '' ? null : parseDecimal(average)
    const todayPrice = price.trim() === '' ? null : parseDecimal(price)
    if ((average.trim() !== '' && openingPrice === null) || (price.trim() !== '' && todayPrice === null)) {
      setError('Bitte einen Kurs wie 81,71 eintragen.')
      return
    }
    setBusy(true)
    create
      .mutateAsync({
        name: name.trim(),
        isin: crypto ? null : code.trim(),
        symbol: crypto ? code.trim() : null,
        assetClass,
        sri,
        sriSource: crypto ? 'OWN' : 'KID',
        priceMode: 'MANUAL',
        depotAccountId: Number(depot),
        openingUnits,
        openingPrice,
        openingDate: null,
        price: todayPrice,
      })
      .then((created) => (held === 'no' ? onBuy(created.position.id) : onClose()))
      .catch((e: unknown) => {
        setError(errorText(e, 'Speichern fehlgeschlagen.'))
        setBusy(false)
      })
  }

  if (depots.length === 0) {
    return (
      <div className="card empty wealth-no-depot">
        <p>Noch kein Depot.</p>
        <a href={ROUTES.accounts} onClick={onClose}>
          + Depot anlegen →
        </a>
      </div>
    )
  }

  return (
    <form className="booking-form" noValidate onSubmit={handleSubmit}>
      <label className="field">
        Klasse
        <select value={assetClass} onChange={(e) => chooseClass(e.target.value as AssetClass)}>
          {ASSET_CLASSES.map((c) => (
            <option key={c.value} value={c.value}>
              {c.label}
            </option>
          ))}
        </select>
      </label>
      <div className="field-row">
        <label className="field">
          {crypto ? 'Symbol' : 'ISIN'}
          <input
            value={code}
            maxLength={crypto ? 20 : 12}
            placeholder={crypto ? 'BTC' : 'IE00B4L5Y983'}
            onChange={(e) => setCode(e.target.value)}
          />
        </label>
        <label className="field">
          Name
          <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
        </label>
      </div>
      <div className="field">
        <span>Risikoklasse (SRI){crypto ? ' · selbst gewählt' : ''}</span>
        <SriPicker value={sri} onChange={setSri} />
      </div>
      <label className="field">
        In Depot
        <select value={depot} onChange={(e) => setDepotId(e.target.value)}>
          {depots.map((d) => (
            <option key={d.id} value={d.id}>
              {d.name}
            </option>
          ))}
        </select>
      </label>
      <div className="field">
        <span>Hast du davon schon Anteile?</span>
        <Segmented
          label="Hast du davon schon Anteile?"
          options={[
            { value: 'yes', label: 'Ja, schon im Depot' },
            { value: 'no', label: 'Nein, ich kaufe jetzt' },
          ]}
          value={held}
          onChange={setHeld}
        />
      </div>
      {held === 'yes' && (
        <div className="field-row">
          <label className="field">
            Stück heute
            <input inputMode="decimal" placeholder="0" value={units} onChange={(e) => setUnits(e.target.value)} />
          </label>
          <label className="field">
            Ø Kaufkurs
            <input inputMode="decimal" placeholder="Kurs von heute" value={average} onChange={(e) => setAverage(e.target.value)} />
          </label>
        </div>
      )}
      <label className="field">
        Kurs heute (optional)
        <input inputMode="decimal" placeholder="0,00" value={price} onChange={(e) => setPrice(e.target.value)} />
      </label>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <Actions busy={busy} label="Anlage anlegen" onClose={onClose} />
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
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <Actions busy={busy} label={kind === 'real' ? 'Sachwert anlegen' : 'Schuld anlegen'} onClose={onClose} />
    </form>
  )
}
