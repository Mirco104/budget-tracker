import { useRef, useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import {
  useAddPrice,
  useAsset,
  useDeleteAsset,
  useDeletePrice,
  useDeleteTrade,
  useQuoteLookup,
  useQuoteSources,
  useUpdateAsset,
  type AssetClass,
  type AssetFound,
  type Position,
  type PriceMode,
  type QuoteHit,
  type QuoteLine,
  type TradeLine,
} from '../../api/wealth'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { formatAmount, formatDate, formatEuro, formatSigned, formatSignedPercent, formatWholeNumber, todayIso, parseDecimal } from '../../format'
import { TOOLTIP } from '../../pages/evaluation/chart'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { Loading } from '../ui/Loading'
import { ASSET_CLASSES, assetClassLabel, formatPrice, formatUnits, tradeKindLabel } from './labels'
import { QuoteAttribution } from './QuoteAttribution'
import { SriBadge } from './SriBadge'
import { classOfFound, codeOfFound, splitCode } from './assetDraft'
import { PriceModeField, QuoteSearch } from './AssetFields'
import { AssetHits, type TypedSearch } from './AssetHits'
import { SriPicker } from './SriPicker'
import { TradeDialog } from './TradeDialog'
import { Tile } from './WealthUi'
import { toneClass } from './wealthHelpers'

/** Section 28: an asset with value, cost and performance (R60), its prices (R61) and its trades (R57). */
export function AssetDialog({ id, onClose, edit = false, pricing = false }: { id: number; onClose: () => void; edit?: boolean; /** Starts with the price entry. */ pricing?: boolean }) {
  const asset = useAsset(id)
  const [editing, setEditing] = useState(edit)
  const data = asset.data

  if (editing && data) {
    return <AssetEditDialog position={data.position} onClose={onClose} onBack={edit ? undefined : () => setEditing(false)} />
  }
  return (
    <Dialog title={data?.position.name ?? 'Anlage'} onClose={onClose}>
      {asset.isPending && <Loading text="Lade Anlage …" />}
      {asset.error && !data && <p className="error">{errorText(asset.error, 'Die Anlage konnte nicht geladen werden.')}</p>}
      {data && (
        <AssetView
          position={data.position}
          prices={data.prices}
          quotes={data.quotes}
          trades={data.trades}
          startPricing={pricing}
          onEdit={() => setEditing(true)}
          onClose={onClose}
        />
      )}
    </Dialog>
  )
}

function AssetView({
  position,
  prices,
  quotes,
  trades,
  startPricing,
  onEdit,
  onClose,
}: {
  position: Position
  prices: { id: number; date: string; price: number }[]
  quotes: QuoteLine[]
  trades: TradeLine[]
  startPricing: boolean
  onEdit: () => void
  onClose: () => void
}) {
  const deleteTrade = useDeleteTrade()
  const [trade, setTrade] = useState<'BUY' | 'SELL' | null>(null)
  // Decision 127: a click on a trade edits it
  const [editTrade, setEditTrade] = useState<TradeLine | null>(null)
  const held = position.depots.filter((d) => d.units > 0)
  // Decision 128: the last past price of another source (e.g. Kraken) names where the history comes from
  const past = [...quotes].reverse().find((q) => q.history !== null)
  const chart = quotes.map((q) => ({ time: Date.parse(q.date), price: q.price }))
  const [pricing, setPricing] = useState(startPricing)
  // R60: the cost counts as value, so there is no performance
  const missing = position.priceMissing && position.units > 0

  const code = position.isin ?? position.symbol
  return (
    <div className="booking-form">
      <div className="w-row">
        <span className="hint">
          {[code, assetClassLabel(position.assetClass), held.length === 1 ? held[0].depotName : null].filter(Boolean).join(' · ')}
        </span>
        <span>
          <SriBadge sri={position.sri} own={position.sriSource === 'OWN'} />
          {position.sri !== null && position.sriSource === 'OWN' && <span className="w-badge"> selbst gewählt</span>}
        </span>
      </div>
      <div className="w-tiles" style={{ gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', margin: 0 }}>
        <Tile label="Wert" value={<span style={{ fontSize: '1.15rem' }}>{formatEuro(position.value)}</span>} note={`${missing ? 'Einstand · ' : ''}${formatUnits(position.units)} Stück`} />
        <Tile
          label="Einstand"
          value={<span style={{ fontSize: '1.15rem' }}>{formatEuro(position.cost)}</span>}
          note={`Ø ${formatPrice(position.averagePrice)}`}
        />
        <Tile
          label="Wertentwicklung"
          value={
            <span className={missing ? undefined : toneClass(position.performance)} style={{ fontSize: '1.15rem' }}>
              {missing ? '–' : formatSigned(position.performance)}
            </span>
          }
          note={missing ? 'Kurs fehlt' : `Rendite ${formatSignedPercent(position.returnRate)}`}
        />
      </div>
      {held.length > 1 && (
        <ul className="w-list" aria-label="Depots">
          {held.map((d) => (
            <li key={d.depotAccountId}>
              <div className="w-item">
                <span className="main">
                  <span className="t">{d.depotName}</span>
                </span>
                <span className="r num">{formatUnits(d.units)} Stück</span>
              </div>
            </li>
          ))}
        </ul>
      )}
      {quotes.length > 1 && (
        <div className="chart" role="img" aria-label="Kursverlauf">
          <ResponsiveContainer width="100%" height={150}>
            <LineChart data={chart} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
              <CartesianGrid vertical={false} />
              {/* Decision 128: a time axis, so weekly and daily prices take the room of their time */}
              <XAxis
                dataKey="time"
                type="number"
                scale="time"
                domain={['dataMin', 'dataMax']}
                fontSize={12}
                tickFormatter={(t: number) => formatDate(isoDay(t)).slice(3)}
                minTickGap={24}
              />
              <YAxis fontSize={12} width={56} domain={['auto', 'auto']} tickFormatter={(v: number) => formatWholeNumber(v)} />
              <Tooltip {...TOOLTIP} formatter={(value) => formatPrice(Number(value))} labelFormatter={(label) => formatDate(isoDay(Number(label)))} />
              <Line dataKey="price" name="Kurs" stroke="var(--primary)" strokeWidth={2.4} dot={false} isAnimationActive={false} />
            </LineChart>
          </ResponsiveContainer>
        </div>
      )}
      {past && <span className="hint">Kurse bis {formatDate(past.date)}: {past.history}</span>}
      <div className="w-row">
        <span className="hint">
          {position.price === null
            ? 'Kurs fehlt'
            : `Kurs ${formatPrice(position.price)} · ${position.priceMode === 'AUTO' ? 'automatisch' : 'von Hand'}${
                position.priceDate ? `, Stand ${formatDate(position.priceDate)}` : ''
              }`}
        </span>
        <button type="button" className="mini" onClick={() => setPricing(true)}>
          Kurs eintragen
        </button>
      </div>
      {position.priceMode === 'AUTO' && <QuoteAttribution className="quote-attribution hint" />}

      <h3 style={{ margin: '4px 0 0' }}>Buchungen</h3>
      {trades.length === 0 ? (
        <p className="hint">Noch keine Buchung.</p>
      ) : (
        <ul className="w-list">
          {[...trades].sort((a, b) => b.date.localeCompare(a.date) || b.id - a.id).map((t) => (
            <li key={t.id}>
              <div className="w-item">
                <button
                  type="button"
                  className="main w-edit"
                  aria-label={`Buchung vom ${formatDate(t.date)} bearbeiten`}
                  onClick={() => setEditTrade(t)}
                >
                  <span className="t">{t.kind === 'HOLDING' ? 'Bestand übernommen' : tradeKindLabel(t.kind)}</span>
                  <span className="m">
                    {[formatDate(t.date), `${formatUnits(t.units)} Stück`, position.depots.length > 1 ? t.depotName : null]
                      .filter(Boolean)
                      .join(' · ')}
                  </span>
                </button>
                <span className="r num">{t.kind === 'HOLDING' ? `Einstand ${formatEuro(t.amount)}` : formatSigned(t.kind === 'SELL' ? t.amount : -t.amount)}</span>
                <button
                  type="button"
                  className="w-x"
                  aria-label={`Buchung vom ${formatDate(t.date)} löschen`}
                  onClick={() => deleteTrade.mutate({ id: position.id, tradeId: t.id })}
                >
                  ×
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}

      <div className="dialog-actions">
        <ErrorMessage>{deleteTrade.isError && errorText(deleteTrade.error, 'Löschen fehlgeschlagen.')}</ErrorMessage>
        <div className="dialog-buttons">
          <button type="button" onClick={onClose}>
            Schließen
          </button>
          <button type="button" onClick={onEdit}>
            Bearbeiten
          </button>
        </div>
        <div className="dialog-buttons">
          <button type="button" disabled={position.units <= 0} onClick={() => setTrade('SELL')}>
            Verkauf
          </button>
          <button type="button" className="primary" onClick={() => setTrade('BUY')}>
            Kauf
          </button>
        </div>
      </div>
      {trade && (
        <TradeDialog
          assetId={position.id}
          depotAccountId={held.length === 1 ? held[0].depotAccountId : undefined}
          initialKind={trade}
          onClose={() => setTrade(null)}
        />
      )}
      {editTrade && <TradeDialog assetId={position.id} trade={editTrade} onClose={() => setEditTrade(null)} />}
      {pricing && <PriceDialog position={position} prices={prices} onClose={() => setPricing(false)} />}
    </div>
  )
}

/** R61: a price by hand with its date; it holds until the next one. Own prices can be removed again. */
function PriceDialog({
  position,
  prices,
  onClose,
}: {
  position: Position
  prices: { id: number; date: string; price: number }[]
  onClose: () => void
}) {
  const addPrice = useAddPrice()
  const deletePrice = useDeletePrice()
  const [date, setDate] = useState(todayIso())
  const [price, setPrice] = useState(position.price !== null ? formatAmount(position.price) : '')
  const [error, setError] = useState<string | null>(null)

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    event.stopPropagation()
    const value = parseDecimal(price)
    if (value === null || value <= 0) {
      setError('Bitte einen Kurs wie 81,71 eintragen.')
      return
    }
    addPrice
      .mutateAsync({ id: position.id, date, price: value })
      .then(onClose)
      .catch((e: unknown) => setError(errorText(e, 'Speichern fehlgeschlagen.')))
  }

  return (
    <Dialog title="Kurs eintragen" onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={handleSubmit}>
        <div className="field-row">
          <label className="field">
            Kurs
            <span className="unit-input">
              <input inputMode="decimal" aria-label="Kurs" placeholder="0,00" value={price} onChange={(e) => setPrice(e.target.value)} autoFocus />
              <span className="unit">€</span>
            </span>
          </label>
          <label className="field">
            Datum
            <input type="date" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
          </label>
        </div>
        <span className="hint">Gilt bis zum nächsten Kurs.{position.priceMode === 'AUTO' ? ' Der nächste automatische Kurs ersetzt ihn.' : ''}</span>
        {prices.length > 0 && (
          <ul className="w-list">
            {[...prices].reverse().slice(0, 5).map((p) => (
              <li key={p.id}>
                <div className="w-item" style={{ minHeight: 44 }}>
                  <span className="main">{formatDate(p.date)}</span>
                  <span className="r num">{formatPrice(p.price)}</span>
                  <button
                    type="button"
                    className="w-x"
                    aria-label={`Kurs vom ${formatDate(p.date)} löschen`}
                    onClick={() => deletePrice.mutate({ id: position.id, priceId: p.id })}
                  >
                    ×
                  </button>
                </div>
              </li>
            ))}
          </ul>
        )}
        <div className="dialog-actions">
          <ErrorMessage>{error ?? (deletePrice.isError && errorText(deletePrice.error, 'Löschen fehlgeschlagen.'))}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={addPrice.isPending}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

/** R56: name, class, SRI with the way back to the key information document, price source (no depot, decision 127). */
export function AssetEditDialog({ position, onClose, onBack }: { position: Position; onClose: () => void; onBack?: () => void }) {
  const update = useUpdateAsset()
  const remove = useDeleteAsset()
  const [name, setName] = useState(position.name)
  const [assetClass, setAssetClass] = useState<AssetClass>(position.assetClass)
  const [sri, setSri] = useState(position.sri)
  const [priceMode, setPriceMode] = useState<PriceMode>(position.priceMode)
  // Decision 126: ISIN or symbol can be corrected; automatic prices need a hit with a price after a change
  const [code, setCode] = useState(position.isin ?? position.symbol ?? '')
  const [typed, setTyped] = useState<TypedSearch>(null)
  const codeInput = useRef<HTMLInputElement>(null)
  const nameInput = useRef<HTMLInputElement>(null)
  const [searching, setSearching] = useState(false)
  const [query, setQuery] = useState('')
  const [hit, setHit] = useState<QuoteHit | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const held = position.units > 0
  // R108: as in a new asset
  const search = priceMode === 'AUTO' || assetClass === 'CRYPTO' ? null : typed
  const sources = useQuoteSources().data
  const automatic = sources ? (assetClass === 'CRYPTO' ? sources.crypto : sources.securities) : false
  const fromKid = position.kidSri !== null && sri === position.kidSri
  // Decision 141: added later, it comes from the document like the one of a new asset (F3: not for crypto)
  const addsKid = position.sri === null && position.kidSri === null && sri !== null && assetClass !== 'CRYPTO'
  const needsHit = priceMode === 'AUTO' && (position.priceMode !== 'AUTO' || assetClass !== position.assetClass || searching)
  const found = useQuoteLookup(needsHit ? (hit?.key ?? null) : null).isSuccess

  function chooseFound(found: AssetFound) {
    setTyped(null)
    setName(found.name.slice(0, 100))
    setCode(codeOfFound(code, found))
    setAssetClass(classOfFound(assetClass, found))
  }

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
    if (needsHit && (hit === null || !found)) {
      setError('Bitte eine Anlage aus der Suche wählen, für die ein Kurs gefunden wurde.')
      return
    }
    const manualCode = splitCode(code)
    const codes =
      priceMode === 'MANUAL'
        ? manualCode
        : hit !== null
          ? { isin: null, symbol: hit.symbol }
          : { isin: position.isin, symbol: position.symbol }
    run(() =>
      update.mutateAsync({
        id: position.id,
        input: {
          name: name.trim(),
          ...codes,
          sourceKey: needsHit ? (hit?.key ?? null) : null,
          assetClass,
          sri,
          sriSource: fromKid || addsKid ? 'KID' : 'OWN',
          priceMode,
        },
      }),
    )
  }

  return (
    <Dialog title="Anlage bearbeiten" onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={handleSubmit}>
        <div className="field">
          <label className="field">
            Name
            <input
              ref={nameInput}
              value={name}
              maxLength={100}
              autoComplete="off"
              onChange={(e) => {
                setName(e.target.value)
                setTyped({ by: 'name', text: e.target.value })
              }}
            />
          </label>
          <AssetHits typed={search} by="name" input={nameInput} onChoose={chooseFound} />
        </div>
        <div className="field">
          <label className="field">
            ISIN, WKN oder Symbol (optional)
            <input
              ref={codeInput}
              value={priceMode === 'AUTO' ? (hit?.symbol ?? position.symbol ?? position.isin ?? '') : code}
              maxLength={20}
              autoComplete="off"
              disabled={priceMode === 'AUTO'}
              onChange={(e) => {
                setCode(e.target.value)
                setTyped({ by: 'code', text: e.target.value })
              }}
            />
          </label>
          <AssetHits typed={search} by="code" input={codeInput} onChoose={chooseFound} />
        </div>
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
        <div className="field">
          <SriPicker value={sri} note={fromKid || addsKid ? ' · aus dem Basisinformationsblatt' : ' · selbst gewählt'} onChange={setSri} />
          {position.kidSri !== null && !fromKid && (
            <button type="button" className="link-button" onClick={() => setSri(position.kidSri ?? sri)}>
              Zurück zu SRI {position.kidSri} aus dem Blatt
            </button>
          )}
        </div>
        <PriceModeField
          assetClass={assetClass}
          possible={automatic || priceMode === 'AUTO'}
          value={priceMode}
          onChange={(mode) => {
            setPriceMode(mode)
            setHit(null)
          }}
        />
        {needsHit ? (
          <QuoteSearch assetClass={assetClass} query={query} hit={hit} onQuery={setQuery} onHit={setHit} />
        ) : (
          priceMode === 'AUTO' && (
            <div className="w-row">
              <span className="hint">{position.price !== null ? `Kurs ${formatPrice(position.price)} automatisch` : 'Kurs fehlt'}</span>
              <button type="button" className="mini" onClick={() => setSearching(true)}>
                Andere Anlage
              </button>
            </div>
          )
        )}
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div>
            <button
              type="button"
              className="danger"
              disabled={busy || held}
              title={held ? 'Nur ohne Bestand' : undefined}
              onClick={() => run(() => remove.mutateAsync(position.id))}
            >
              Anlage entfernen
            </button>
          </div>
          <div className="dialog-buttons">
            <button type="button" onClick={onBack ?? onClose}>
              {onBack ? '← Zurück' : 'Abbrechen'}
            </button>
            <button type="submit" className="primary" disabled={busy}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

/** A time of the chart axis back to its day, e.g. 2026-12-14. */
function isoDay(time: number): string {
  return new Date(time).toISOString().slice(0, 10)
}
