import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { errorText } from '../../api/client'
import type { Transaction } from '../../api/types'
import { useAssets, useCreateAsset, useCreateTrade, useQuoteLookup, useQuoteSources, useTradePreview, type Position, type TradeEffect } from '../../api/wealth'
import { formatDate, formatEuro, todayIso } from '../../format'
import { Dialog } from '../ui/Dialog'
import { Segmented } from '../ui/Segmented'
import { NoDepot } from './AddWealthDialog'
import { draftError, draftFields, newDraft, type AssetDraft } from './assetDraft'
import { AssetFields } from './AssetFields'
import { formatUnits, parseDecimal } from './labels'

type Kind = 'BUY' | 'SELL'

const KINDS: { value: Kind; label: string }[] = [
  { value: 'BUY', label: 'Kauf' },
  { value: 'SELL', label: 'Verkauf' },
]

/** The money side: the depot cash, another own account or "nicht in der App" (R57). */
const DEPOT = 'depot'
const OUTSIDE = 'outside'

const EFFECTS: Record<TradeEffect, { label: string; className: string }> = {
  SAVING: { label: 'Zählt als Sparen', className: 'w-effect save' },
  NEUTRAL: { label: 'Neutral, nur ein Tausch im Vermögen', className: 'w-effect neutral' },
  WITHDRAWAL: { label: 'Zählt als Entsparen', className: 'w-effect out' },
}

/**
 * Section 28: "Kauf oder Verkauf" of an asset with its money side (R57, R58). A saved booking that matches is suggested
 * (R70); from the transactions a booking opens this dialog as its money side (booking).
 */
export function TradeDialog({
  assetId,
  initialKind = 'BUY',
  booking = null,
  onClose,
}: {
  assetId?: number
  initialKind?: Kind
  booking?: Transaction | null
  onClose: () => void
}) {
  const assetQuery = useAssets()
  const assets = assetQuery.data ?? []
  const accounts = (useBankAccounts().data ?? []).filter((a) => !a.archived)
  const create = useCreateTrade()
  const [kind, setKind] = useState<Kind>(booking ? (booking.amount > 0 ? 'SELL' : 'BUY') : initialKind)
  const [asset, setAsset] = useState(assetId != null ? String(assetId) : '')
  const [search, setSearch] = useState('')
  const [picking, setPicking] = useState(assetId == null)
  // Decision 126: "+ Neue Anlage" in the selection; without any asset the dialog starts with it
  const [creating, setCreating] = useState<boolean | null>(null)
  const sources = useQuoteSources().data
  const createAsset = useCreateAsset()
  const depots = accounts.filter((a) => a.role === 'DEPOT')
  const [draft, setDraft] = useState<AssetDraft>(() => newDraft(sources))
  const [newDepotId, setNewDepotId] = useState('')
  const [newError, setNewError] = useState<string | null>(null)
  const draftFound = useQuoteLookup(draft.mode === 'AUTO' ? (draft.hit?.key ?? null) : null).isSuccess
  const newDepot = newDepotId !== '' ? newDepotId : depots.length > 0 ? String(depots[0].id) : ''
  const [units, setUnits] = useState('')
  const [price, setPrice] = useState('')
  const [fee, setFee] = useState('')
  const [date, setDate] = useState(booking?.date ?? todayIso())
  const [money, setMoney] = useState(DEPOT)
  const [existing, setExisting] = useState<'no' | 'yes'>('no')
  const [declined, setDeclined] = useState<number[]>([])
  const [chosen, setChosen] = useState<number | null>(booking?.id ?? null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const selected = assets.find((a) => String(a.id) === asset) ?? null
  const unitsValue = parseDecimal(units)
  const priceValue = parseDecimal(price)
  const feeValue = fee.trim() === '' ? 0 : parseDecimal(fee)
  const accountId = booking ? booking.accountId : money === DEPOT ? (selected?.depotAccountId ?? null) : money === OUTSIDE ? null : Number(money)
  const ready = selected !== null && unitsValue !== null && unitsValue > 0 && priceValue !== null && priceValue > 0 && feeValue !== null
  const preview = useTradePreview(
    ready ? { assetId: selected.id, kind, date, units: unitsValue, price: priceValue, fee: feeValue, accountId } : null,
  ).data
  const match = booking ? null : (preview?.matches.find((m) => !declined.includes(m.id)) ?? null)
  const others = accounts.filter((a) => a.id !== selected?.depotAccountId)
  const sentence = kind === 'BUY' ? 'Geld kommt von' : 'Geld geht auf'
  const newAsset = kind === 'BUY' && !booking && assetId == null && (creating ?? (assetQuery.isSuccess && assets.length === 0))
  // Decision 126: a sale only of an asset with units
  const choices = kind === 'SELL' ? assets.filter((a) => a.units > 0) : assets

  /** Decision 126: saves the new asset and makes it the chosen one; null when it is not complete or fails. */
  async function saveNewAsset(): Promise<number | null> {
    setNewError(null)
    const missing = draftError(draft, draftFound)
    if (missing) {
      setNewError(missing)
      return null
    }
    try {
      const created = await createAsset.mutateAsync({
        ...draftFields(draft),
        depotAccountId: Number(newDepot),
        openingUnits: null,
        openingPrice: null,
        openingDate: null,
        price: null,
      })
      setAsset(String(created.position.id))
      setPicking(false)
      setCreating(false)
      setDraft(newDraft(sources))
      return created.position.id
    } catch (e: unknown) {
      setNewError(errorText(e, 'Speichern fehlgeschlagen.'))
      return null
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    // The dialog may lie on the booking dialog; its form must not see this submit
    event.stopPropagation()
    setError(null)
    if (!selected && !newAsset) {
      setError('Bitte eine Anlage wählen.')
      return
    }
    if (unitsValue === null || unitsValue <= 0 || priceValue === null || priceValue <= 0 || feeValue === null) {
      setError('Bitte Stück und Kurs eintragen, z. B. 12,5 und 81,71.')
      return
    }
    const transactionId = booking ? booking.id : existing === 'yes' ? chosen : null
    if (!booking && existing === 'yes' && transactionId === null) {
      setError('Bitte die Buchung wählen.')
      return
    }
    setBusy(true)
    // Decision 126: "Kauf eintragen" with an open new asset saves the asset first
    const tradeAssetId = newAsset ? await saveNewAsset() : (selected?.id ?? null)
    if (tradeAssetId === null) {
      setBusy(false)
      return
    }
    const moneyAccount = newAsset && money === DEPOT ? Number(newDepot) : accountId
    try {
      await create.mutateAsync({
        assetId: tradeAssetId,
        kind,
        date,
        units: unitsValue,
        price: priceValue,
        fee: feeValue,
        accountId: transactionId !== null ? null : moneyAccount,
        transactionId,
      })
      onClose()
    } catch (e: unknown) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
      setBusy(false)
    }
  }

  return (
    <Dialog title="Kauf oder Verkauf" onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={(e) => void handleSubmit(e)}>
        <Segmented label="Kauf oder Verkauf" options={KINDS} value={kind} onChange={setKind} />
        {booking && (
          <p className="hint">
            Buchung vom {formatDate(booking.date)} · {booking.accountName} · {formatEuro(booking.amount)}
          </p>
        )}
        {match && existing === 'no' && (
          <div className="card match-card" role="group" aria-label="Passende Buchung gefunden">
            <strong>Passende Buchung gefunden</strong>
            <span>
              {formatDate(match.date)} · {match.accountName} · {match.description} · {formatEuro(match.amount)}
            </span>
            <div className="dialog-buttons">
              <button type="button" onClick={() => setDeclined([...declined, match.id])}>
                Nein, andere
              </button>
              <button
                type="button"
                onClick={() => {
                  setExisting('yes')
                  setChosen(match.id)
                }}
              >
                Diese verwenden
              </button>
            </div>
          </div>
        )}
        {newAsset ? (
          <NewAsset
            draft={draft}
            onDraft={setDraft}
            depots={depots}
            depot={newDepot}
            onDepot={setNewDepotId}
            error={newError}
            busy={createAsset.isPending}
            onSave={() => void saveNewAsset()}
            onCancel={assets.length > 0 ? () => setCreating(false) : undefined}
          />
        ) : selected && !picking ? (
          <div className="field">
            <span>Anlage</span>
            <div className="w-item" style={{ minHeight: 48 }}>
              <span className="main">
                <span className="t">{selected.name}</span>
                <span className="m">
                  {[selected.isin ?? selected.symbol, selected.depotName, `${formatUnits(selected.units)} Stück`].filter(Boolean).join(' · ')}
                </span>
              </span>
              {assetId == null && (
                <button type="button" className="mini" onClick={() => setPicking(true)}>
                  ändern
                </button>
              )}
            </div>
          </div>
        ) : (
          <AssetPicker
            assets={choices}
            search={search}
            onSearch={setSearch}
            onPick={(id) => {
              setAsset(String(id))
              setPicking(false)
            }}
            onNew={kind === 'BUY' && !booking ? () => setCreating(true) : undefined}
          />
        )}
        <div className="field-row three">
          <label className="field">
            Stück
            <input inputMode="decimal" placeholder="0" value={units} onChange={(e) => setUnits(e.target.value)} />
          </label>
          <label className="field">
            Kurs
            <span className="unit-input">
              <input inputMode="decimal" aria-label="Kurs" placeholder="0,00" value={price} onChange={(e) => setPrice(e.target.value)} />
              <span className="unit">€</span>
            </span>
          </label>
          <label className="field">
            Gebühr
            <span className="unit-input">
              <input inputMode="decimal" aria-label="Gebühr" placeholder="0,00" value={fee} onChange={(e) => setFee(e.target.value)} />
              <span className="unit">€</span>
            </span>
          </label>
        </div>
        <label className="field">
          Datum
          <input type="date" value={date} max={todayIso()} disabled={booking !== null} onChange={(e) => setDate(e.target.value)} />
        </label>
        {!booking && (
          <>
            <label className="field">
              {sentence}
              <select value={money} onChange={(e) => setMoney(e.target.value)}>
                <option value={DEPOT}>{selected ? `Guthaben ${selected.depotName}` : 'Guthaben im Depot'}</option>
                {others.map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.name}
                  </option>
                ))}
                <option value={OUTSIDE}>nicht in der App</option>
              </select>
            </label>
            {money !== OUTSIDE && (
              <div className="field">
                <span>{kind === 'BUY' ? 'Steht der Kauf schon in deinen Transaktionen?' : 'Steht der Verkauf schon in deinen Transaktionen?'}</span>
                <Segmented
                  label="Schon in den Transaktionen?"
                  options={[
                    { value: 'no', label: 'Nein, mit anlegen' },
                    { value: 'yes', label: 'Ja, schon da' },
                  ]}
                  value={existing}
                  onChange={setExisting}
                />
                {existing === 'yes' && (
                  <select aria-label="Buchung" value={chosen ?? ''} onChange={(e) => setChosen(e.target.value === '' ? null : Number(e.target.value))}>
                    <option value="">{preview && preview.matches.length === 0 ? 'Keine passende Buchung' : 'Bitte wählen'}</option>
                    {(preview?.matches ?? []).map((m) => (
                      <option key={m.id} value={m.id}>
                        {formatDate(m.date)} · {m.accountName} · {m.description} · {formatEuro(m.amount)}
                      </option>
                    ))}
                  </select>
                )}
              </div>
            )}
          </>
        )}
        {preview && (
          <>
            <div className="w-row">
              <span className="hint">{kind === 'BUY' ? 'Betrag mit Gebühr' : 'Erlös nach Gebühr'}</span>
              <strong className="num">{formatEuro(Math.abs(preview.cash))}</strong>
            </div>
            <div className={EFFECTS[preview.effect].className} role="status">
              <span>
                <b>
                  {EFFECTS[preview.effect].label}
                  {preview.effect !== 'NEUTRAL' ? `: ${formatEuro(Math.abs(preview.cash))}` : ''}
                </b>
              </span>
            </div>
          </>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <div className="dialog-actions">
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={busy}>
              {kind === 'BUY' ? 'Kauf eintragen' : 'Verkauf eintragen'}
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

/**
 * Decision 126: a picker of the assets with name, depot and units, with a search from 8 assets; "+ Neue Anlage" below
 * for a purchase.
 */
function AssetPicker({
  assets,
  search,
  onSearch,
  onPick,
  onNew,
}: {
  assets: Position[]
  search: string
  onSearch: (search: string) => void
  onPick: (id: number) => void
  onNew?: () => void
}) {
  const q = search.trim().toLowerCase()
  const shown = q === '' ? assets : assets.filter((a) => `${a.name} ${a.isin ?? ''} ${a.symbol ?? ''}`.toLowerCase().includes(q))
  return (
    <div className="field">
      <span id="trade-asset-label">Anlage</span>
      {assets.length > 8 && <input aria-label="Anlage suchen" placeholder="Suchen" value={search} onChange={(e) => onSearch(e.target.value)} />}
      <ul className="w-list w-pick" aria-labelledby="trade-asset-label">
        {shown.map((a) => (
          <li key={a.id}>
            <button type="button" className="w-item" onClick={() => onPick(a.id)}>
              <span className="main">
                <span className="t">{a.name}</span>
                <span className="m">
                  {a.depotName} · {formatUnits(a.units)} Stück
                </span>
              </span>
            </button>
          </li>
        ))}
        {shown.length === 0 && <li className="hint">{assets.length === 0 ? 'Noch keine Anlage mit Bestand.' : 'Kein Treffer.'}</li>}
      </ul>
      {onNew && (
        <button type="button" className="link-button" onClick={onNew}>
          + Neue Anlage
        </button>
      )}
    </div>
  )
}

/**
 * Decision 126: a new asset right in "Kauf oder Verkauf"; "Anlage anlegen" or "Kauf eintragen" saves it, then it is the
 * chosen asset of the purchase.
 */
function NewAsset({
  draft,
  onDraft,
  depots,
  depot,
  onDepot,
  error,
  busy,
  onSave,
  onCancel,
}: {
  draft: AssetDraft
  onDraft: (draft: AssetDraft) => void
  depots: { id: number; name: string }[]
  depot: string
  onDepot: (id: string) => void
  error: string | null
  busy: boolean
  onSave: () => void
  onCancel?: () => void
}) {
  if (depots.length === 0) {
    return <NoDepot />
  }
  return (
    <div className="card w-new-asset" role="group" aria-label="Neue Anlage">
      <strong>Neue Anlage</strong>
      <AssetFields draft={draft} onChange={onDraft} />
      <label className="field">
        In Depot
        <select value={depot} onChange={(e) => onDepot(e.target.value)}>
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
      <div className="dialog-buttons">
        {onCancel && (
          <button type="button" onClick={onCancel}>
            Abbrechen
          </button>
        )}
        <button type="button" disabled={busy} onClick={onSave}>
          Anlage anlegen
        </button>
      </div>
    </div>
  )
}
