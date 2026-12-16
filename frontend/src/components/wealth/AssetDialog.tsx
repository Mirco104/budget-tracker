import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { errorText } from '../../api/client'
import {
  useAddPrice,
  useAsset,
  useDeleteAsset,
  useDeletePrice,
  useDeleteTrade,
  useQuoteSources,
  useUpdateAsset,
  type AssetClass,
  type Position,
  type PriceMode,
} from '../../api/wealth'
import { formatDate, formatEuro, formatPercent, formatSigned, todayIso } from '../../format'
import { Dialog } from '../ui/Dialog'
import { Loading } from '../ui/Loading'
import { Segmented } from '../ui/Segmented'
import { ASSET_CLASSES, assetClassLabel, formatPrice, formatUnits, parseDecimal, PRICE_MODES, tradeKindLabel } from './labels'
import { SriBadge } from './SriBadge'
import { SriPicker } from './SriPicker'
import { TradeDialog } from './TradeDialog'

/** Section 28: an asset with value, cost and performance (R60), its prices (R61) and its trades (R57). */
export function AssetDialog({ id, onClose, edit = false }: { id: number; onClose: () => void; edit?: boolean }) {
  const asset = useAsset(id)
  const [editing, setEditing] = useState(edit)
  const data = asset.data

  if (editing && data) {
    return <AssetEditDialog position={data.position} onClose={onClose} onBack={edit ? undefined : () => setEditing(false)} />
  }
  return (
    <Dialog title={data?.position.name ?? 'Anlage'} onClose={onClose}>
      {asset.isPending && <Loading text="Lade Anlage …" />}
      {data && (
        <AssetView
          position={data.position}
          prices={data.prices}
          trades={data.trades}
          onEdit={() => setEditing(true)}
        />
      )}
    </Dialog>
  )
}

function AssetView({
  position,
  prices,
  trades,
  onEdit,
}: {
  position: Position
  prices: { id: number; date: string; price: number }[]
  trades: { id: number; date: string; kind: 'OPENING' | 'BUY' | 'SELL'; units: number; price: number; amount: number }[]
  onEdit: () => void
}) {
  const addPrice = useAddPrice()
  const deletePrice = useDeletePrice()
  const deleteTrade = useDeleteTrade()
  const [date, setDate] = useState(todayIso())
  const [price, setPrice] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [trade, setTrade] = useState<'BUY' | 'SELL' | null>(null)

  function handlePrice(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = parseDecimal(price)
    if (value === null || value <= 0) {
      setError('Bitte einen Kurs wie 81,71 eintragen.')
      return
    }
    setError(null)
    addPrice
      .mutateAsync({ id: position.id, date, price: value })
      .then(() => setPrice(''))
      .catch((e: unknown) => setError(errorText(e, 'Speichern fehlgeschlagen.')))
  }

  const code = position.isin ?? position.symbol
  return (
    <div className="asset-view">
      <p className="asset-meta">
        <span>{code}</span>
        <span>{assetClassLabel(position.assetClass)}</span>
        <span>{position.depotName}</span>
        <SriBadge sri={position.sri} own={position.sriSource === 'OWN'} />
      </p>
      <dl className="summary asset-tiles">
        <div>
          <dt>Wert</dt>
          <dd>{formatEuro(position.value)}</dd>
          <dd className="tile-note">
            {formatUnits(position.units)} Stück{position.priceMissing ? ' · ohne Kurs' : ''}
          </dd>
        </div>
        <div>
          <dt>Einstand</dt>
          <dd>{formatEuro(position.cost)}</dd>
          <dd className="tile-note">Ø {formatPrice(position.averagePrice)}</dd>
        </div>
        <div>
          <dt>Wertentwicklung</dt>
          <dd className={position.performance < 0 ? 'loss' : 'gain'}>{formatSigned(position.performance)}</dd>
          <dd className="tile-note">{formatPercent(position.returnRate)}</dd>
        </div>
      </dl>

      <h3>Kurse</h3>
      <form className="price-form" noValidate onSubmit={handlePrice}>
        <input type="date" aria-label="Datum" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
        <input inputMode="decimal" aria-label="Kurs" placeholder="Kurs" value={price} onChange={(e) => setPrice(e.target.value)} />
        <button type="submit" disabled={addPrice.isPending}>
          Kurs eintragen
        </button>
      </form>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {prices.length === 0 ? (
        <p className="hint">Noch kein Kurs.</p>
      ) : (
        <ul className="plain-list">
          {[...prices].reverse().map((p) => (
            <li key={p.id}>
              <span>{formatDate(p.date)}</span>
              <span className="number">{formatPrice(p.price)}</span>
              <button
                type="button"
                className="link-button danger-link"
                aria-label={`Kurs vom ${formatDate(p.date)} löschen`}
                onClick={() => void deletePrice.mutateAsync({ id: position.id, priceId: p.id })}
              >
                ×
              </button>
            </li>
          ))}
        </ul>
      )}

      <h3>Buchungen</h3>
      {trades.length === 0 ? (
        <p className="hint">Noch keine Buchung.</p>
      ) : (
        <ul className="plain-list">
          {trades.map((t) => (
            <li key={t.id}>
              <span>{formatDate(t.date)}</span>
              <span>
                {tradeKindLabel(t.kind)} · {formatUnits(t.units)} × {formatPrice(t.price)}
              </span>
              <span className="number">{formatEuro(t.amount)}</span>
                <button
                  type="button"
                  className="link-button danger-link"
                  aria-label={`Buchung vom ${formatDate(t.date)} löschen`}
                  onClick={() => void deleteTrade.mutateAsync({ id: position.id, tradeId: t.id })}
                >
                  ×
                </button>
            </li>
          ))}
        </ul>
      )}

      <div className="dialog-actions">
        <div>
          <button type="button" onClick={onEdit}>
            Bearbeiten
          </button>
        </div>
        <div className="dialog-buttons">
          <button type="button" disabled={position.units <= 0} onClick={() => setTrade('SELL')}>
            Verkauf
          </button>
          <button type="button" onClick={() => setTrade('BUY')}>
            Kauf
          </button>
        </div>
      </div>
      {trade && <TradeDialog assetId={position.id} initialKind={trade} onClose={() => setTrade(null)} />}
    </div>
  )
}

/** R56: name, class, SRI with the way back to the key information document, price source; the depot only without holding. */
export function AssetEditDialog({ position, onClose, onBack }: { position: Position; onClose: () => void; onBack?: () => void }) {
  const depots = (useBankAccounts().data ?? []).filter((a) => a.role === 'DEPOT')
  const update = useUpdateAsset()
  const remove = useDeleteAsset()
  const [name, setName] = useState(position.name)
  const [assetClass, setAssetClass] = useState<AssetClass>(position.assetClass)
  const [sri, setSri] = useState(position.sri)
  const [priceMode, setPriceMode] = useState<PriceMode>(position.priceMode)
  const [depotId, setDepotId] = useState(String(position.depotAccountId))
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const held = position.units > 0
  const sources = useQuoteSources().data
  const automatic = sources ? (assetClass === 'CRYPTO' ? sources.crypto : sources.securities) : false
  const fromKid = position.kidSri !== null && sri === position.kidSri

  function run(action: () => Promise<unknown>) {
    setError(null)
    setBusy(true)
    action()
      .then(onClose)
      .catch((e: unknown) => {
        setError(errorText(e, 'Speichern fehlgeschlagen.'))
        setBusy(false)
      })
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    run(() =>
      update.mutateAsync({
        id: position.id,
        input: {
          name: name.trim(),
          assetClass,
          sri,
          sriSource: fromKid ? 'KID' : 'OWN',
          priceMode,
          depotAccountId: Number(depotId),
        },
      }),
    )
  }

  return (
    <Dialog title="Anlage bearbeiten" onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={handleSubmit}>
        <label className="field">
          Name
          <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
        </label>
        <div className="field-row">
          <label className="field">
            {position.isin ? 'ISIN' : 'Symbol'}
            <input value={position.isin ?? position.symbol ?? ''} readOnly disabled />
          </label>
          <label className="field">
            Klasse
            <select value={assetClass} onChange={(e) => setAssetClass(e.target.value as AssetClass)}>
              {ASSET_CLASSES.map((c) => (
                <option key={c.value} value={c.value}>
                  {c.label}
                </option>
              ))}
            </select>
          </label>
        </div>
        <div className="field">
          <span>Risikoklasse (SRI){fromKid ? ' · aus dem Basisinformationsblatt' : ' · selbst gewählt'}</span>
          <SriPicker value={sri} onChange={setSri} />
          {position.kidSri !== null && !fromKid && (
            <button type="button" className="link-button" onClick={() => setSri(position.kidSri ?? sri)}>
              Zurück zu SRI {position.kidSri} aus dem Blatt
            </button>
          )}
        </div>
        <div className="field">
          <span>Kurse</span>
          <Segmented
            label="Kurse"
            options={PRICE_MODES.map((m) => ({ ...m, disabled: m.value === 'AUTO' && !automatic && priceMode !== 'AUTO' }))}
            value={priceMode}
            onChange={setPriceMode}
          />
          {!automatic && <span className="hint">Keine kostenlose Kursquelle</span>}
        </div>
        <label className="field">
          Depot
          <select value={depotId} disabled={held} onChange={(e) => setDepotId(e.target.value)}>
            {depots.map((d) => (
              <option key={d.id} value={d.id}>
                {d.name}
              </option>
            ))}
          </select>
        </label>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <div className="dialog-actions">
          <div>
            <button
              type="button"
              className="danger"
              disabled={busy || held}
              title={held ? 'Nur ohne Bestand' : undefined}
              onClick={() => run(() => remove.mutateAsync(position.id))}
            >
              Entfernen
            </button>
          </div>
          <div className="dialog-buttons">
            <button type="button" onClick={onBack ?? onClose}>
              {onBack ? 'Zurück' : 'Abbrechen'}
            </button>
            <button type="submit" disabled={busy}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
