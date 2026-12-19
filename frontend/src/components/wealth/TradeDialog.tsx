import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { ApiError, errorText } from '../../api/client'
import type { Transaction } from '../../api/types'
import {
  useAssets,
  useCreateAsset,
  useCreateTrade,
  useQuoteLookup,
  useQuoteSources,
  useTradePreview,
  useUpdateTrade,
  type Position,
  type TradeEffect,
  type TradeKind,
  type TradeLine,
} from '../../api/wealth'
import { formatDate, formatEuro, todayIso } from '../../format'
import { Dialog } from '../ui/Dialog'
import { Segmented } from '../ui/Segmented'
import { NoDepot } from './AddWealthDialog'
import { draftError, draftFields, newDraft, type AssetDraft } from './assetDraft'
import { AssetFields } from './AssetFields'
import { formatUnits, parseDecimal, toInput } from './labels'

type Kind = 'BUY' | 'SELL'

const KINDS: { value: TradeKind; label: string }[] = [
  { value: 'BUY', label: 'Kauf' },
  { value: 'SELL', label: 'Verkauf' },
]

/** Decision 127: an edited trade can also become a holding (Bestand) or one again. */
const EDIT_KINDS: { value: TradeKind; label: string }[] = [...KINDS, { value: 'OPENING', label: 'Bestand' }]

/** The money side: the depot cash, another own account or "nicht in der App" (R57). */
const DEPOT = 'depot'
const OUTSIDE = 'outside'

const EFFECTS: Record<TradeEffect, { label: string; className: string }> = {
  SAVING: { label: 'Zählt als Sparen', className: 'w-effect save' },
  NEUTRAL: { label: 'Neutral, nur ein Tausch im Vermögen', className: 'w-effect neutral' },
  WITHDRAWAL: { label: 'Zählt als Entsparen', className: 'w-effect out' },
}

/** Decision 127: the depot proposed for an asset: the one it has the most units in, else the only depot. */
function proposedDepot(asset: Position | null, depots: { id: number }[]): string {
  const held = (asset?.depots ?? []).filter((d) => d.units > 0).sort((a, b) => b.units - a.units)
  if (held.length > 0) {
    return String(held[0].depotAccountId)
  }
  return depots.length === 1 ? String(depots[0].id) : ''
}

/**
 * Section 28: "Kauf oder Verkauf" of an asset in a depot with its money side (R57, R58, decision 127). A saved booking
 * that matches is suggested (R70); from the transactions a booking opens this dialog as its money side (booking). With
 * trade the dialog edits that trade: every value can change, it keeps its id.
 */
export function TradeDialog({
  assetId,
  depotAccountId,
  initialKind = 'BUY',
  booking = null,
  trade = null,
  onClose,
}: {
  assetId?: number
  depotAccountId?: number
  initialKind?: Kind
  booking?: Transaction | null
  trade?: TradeLine | null
  onClose: () => void
}) {
  const assetQuery = useAssets()
  const assets = assetQuery.data ?? []
  const accounts = (useBankAccounts().data ?? []).filter((a) => !a.archived)
  const depots = accounts.filter((a) => a.role === 'DEPOT')
  const create = useCreateTrade()
  const update = useUpdateTrade()
  const editing = trade !== null
  const [kind, setKind] = useState<TradeKind>(trade?.kind ?? (booking ? (booking.amount > 0 ? 'SELL' : 'BUY') : initialKind))
  const [asset, setAsset] = useState(assetId != null ? String(assetId) : '')
  const [depotId, setDepotId] = useState(
    trade ? String(trade.depotAccountId) : depotAccountId != null ? String(depotAccountId) : '',
  )
  const [search, setSearch] = useState('')
  const [picking, setPicking] = useState(assetId == null)
  // Decision 126: "+ Neue Anlage" in the selection; without any asset the dialog starts with it
  const [creating, setCreating] = useState<boolean | null>(null)
  const sources = useQuoteSources().data
  const createAsset = useCreateAsset()
  const [draft, setDraft] = useState<AssetDraft>(() => newDraft(sources))
  const [newError, setNewError] = useState<string | null>(null)
  const draftFound = useQuoteLookup(draft.mode === 'AUTO' ? (draft.hit?.key ?? null) : null).isSuccess
  const [units, setUnits] = useState(trade ? toInput(trade.units) : '')
  const [price, setPrice] = useState(trade ? toInput(trade.price) : '')
  const [fee, setFee] = useState(trade && trade.fee > 0 ? toInput(trade.fee) : '')
  const [date, setDate] = useState(trade?.date ?? booking?.date ?? todayIso())
  const [money, setMoney] = useState(() => {
    if (!trade) {
      return DEPOT
    }
    if (trade.accountId === null) {
      return OUTSIDE
    }
    return trade.accountId === trade.depotAccountId ? DEPOT : String(trade.accountId)
  })
  const takenBooking = trade && trade.transactionId !== null && !trade.moneyCreated ? trade.transactionId : null
  const [existing, setExisting] = useState<'no' | 'yes'>(takenBooking !== null ? 'yes' : 'no')
  const [declined, setDeclined] = useState<number[]>([])
  const [chosen, setChosen] = useState<number | null>(booking?.id ?? takenBooking)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [mismatch, setMismatch] = useState(false)

  const selected = assets.find((a) => String(a.id) === asset) ?? null
  const opening = kind === 'OPENING'
  const depot = depotId !== '' ? depotId : proposedDepot(selected, depots)
  const depotName = depots.find((d) => String(d.id) === depot)?.name ?? null
  const unitsValue = parseDecimal(units)
  const priceValue = parseDecimal(price)
  const feeValue = opening || fee.trim() === '' ? 0 : parseDecimal(fee)
  const accountId = booking ? booking.accountId : money === DEPOT ? (depot === '' ? null : Number(depot)) : money === OUTSIDE ? null : Number(money)
  const ready = selected !== null && depot !== '' && !opening && unitsValue !== null && unitsValue > 0 && priceValue !== null && priceValue > 0 && feeValue !== null
  const preview = useTradePreview(
    ready
      ? { assetId: selected.id, kind, date, units: unitsValue, price: priceValue, fee: feeValue, depotAccountId: Number(depot), accountId }
      : null,
  ).data
  const match = booking || editing ? null : (preview?.matches.find((m) => !declined.includes(m.id)) ?? null)
  const others = accounts.filter((a) => String(a.id) !== depot)
  const sentence = kind === 'BUY' ? 'Geld kommt von' : 'Geld geht auf'
  const newAsset = kind === 'BUY' && !booking && !editing && assetId == null && (creating ?? (assetQuery.isSuccess && assets.length === 0))
  const lockedAsset = assetId != null || editing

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
        depotAccountId: null,
        openingUnits: null,
        openingPrice: null,
        openingDate: null,
        price: null,
      })
      chooseCreated(created.position.id)
      return created.position.id
    } catch (e: unknown) {
      // Decision 127: an asset with the same ISIN, symbol or source is the existing one
      if (e instanceof ApiError && e.problem.status === 409 && e.problem.existingId != null) {
        chooseCreated(e.problem.existingId)
        setNewError(null)
        setError(e.problem.detail ?? null)
        return null
      }
      setNewError(errorText(e, 'Speichern fehlgeschlagen.'))
      return null
    }
  }

  function chooseCreated(id: number) {
    setAsset(String(id))
    setPicking(false)
    setCreating(false)
    setDraft(newDraft(sources))
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    // The dialog may lie on the booking dialog; its form must not see this submit
    event.stopPropagation()
    if (mismatch) {
      onClose()
      return
    }
    setError(null)
    if (!selected && !newAsset) {
      setError('Bitte eine Anlage wählen.')
      return
    }
    if (depot === '') {
      setError('Bitte ein Depot wählen.')
      return
    }
    if (unitsValue === null || unitsValue <= 0 || priceValue === null || priceValue <= 0 || feeValue === null) {
      setError(opening ? 'Bitte Stück und Ø Kaufkurs eintragen, z. B. 12,5 und 81,71.' : 'Bitte Stück und Kurs eintragen, z. B. 12,5 und 81,71.')
      return
    }
    const transactionId = opening ? null : booking ? booking.id : existing === 'yes' && money !== OUTSIDE ? chosen : null
    if (!opening && !booking && existing === 'yes' && money !== OUTSIDE && transactionId === null) {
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
    const input = {
      assetId: tradeAssetId,
      kind,
      date,
      units: unitsValue,
      price: priceValue,
      fee: feeValue,
      depotAccountId: Number(depot),
      accountId: opening || transactionId !== null ? null : accountId,
      transactionId,
    }
    try {
      const saved = trade ? await update.mutateAsync({ id: trade.id, input }) : await create.mutateAsync(input)
      if (saved.amountMismatch) {
        setMismatch(true)
        setBusy(false)
        return
      }
      onClose()
    } catch (e: unknown) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
      setBusy(false)
    }
  }

  const submitLabel = mismatch ? 'Fertig' : editing ? 'Speichern' : kind === 'BUY' ? 'Kauf eintragen' : 'Verkauf eintragen'

  return (
    <Dialog title={editing ? 'Buchung bearbeiten' : 'Kauf oder Verkauf'} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={(e) => void handleSubmit(e)}>
        <Segmented label="Kauf oder Verkauf" options={editing ? EDIT_KINDS : KINDS} value={kind} onChange={setKind} />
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
        {depots.length === 0 ? (
          <NoDepot />
        ) : newAsset ? (
          <NewAsset
            draft={draft}
            onDraft={setDraft}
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
                <span className="m">{[selected.isin ?? selected.symbol, holdingText(selected)].filter(Boolean).join(' · ')}</span>
              </span>
              {!lockedAsset && (
                <button type="button" className="mini" onClick={() => setPicking(true)}>
                  ändern
                </button>
              )}
            </div>
          </div>
        ) : (
          <AssetPicker
            assets={assets}
            sell={kind === 'SELL'}
            search={search}
            onSearch={setSearch}
            onPick={(id, depotOfSale) => {
              setAsset(String(id))
              if (depotOfSale != null) {
                setDepotId(String(depotOfSale))
              }
              setPicking(false)
            }}
            onNew={kind === 'BUY' && !booking ? () => setCreating(true) : undefined}
          />
        )}
        {depots.length > 1 && (
          <label className="field">
            Depot
            <select value={depot} onChange={(e) => setDepotId(e.target.value)}>
              {depot === '' && <option value="">Bitte wählen</option>}
              {depots.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </select>
          </label>
        )}
        <div className={opening ? 'field-row' : 'field-row three'}>
          <label className="field">
            Stück
            <input inputMode="decimal" placeholder="0" value={units} onChange={(e) => setUnits(e.target.value)} />
          </label>
          <label className="field">
            {opening ? 'Ø Kaufkurs' : 'Kurs'}
            <span className="unit-input">
              <input inputMode="decimal" aria-label={opening ? 'Ø Kaufkurs' : 'Kurs'} placeholder="0,00" value={price} onChange={(e) => setPrice(e.target.value)} />
              <span className="unit">€</span>
            </span>
          </label>
          {!opening && (
            <label className="field">
              Gebühr
              <span className="unit-input">
                <input inputMode="decimal" aria-label="Gebühr" placeholder="0,00" value={fee} onChange={(e) => setFee(e.target.value)} />
                <span className="unit">€</span>
              </span>
            </label>
          )}
        </div>
        <label className="field">
          {opening ? 'Stand vom' : 'Datum'}
          <input type="date" value={date} max={todayIso()} disabled={booking !== null} onChange={(e) => setDate(e.target.value)} />
        </label>
        {!booking && !opening && (
          <>
            <label className="field">
              {sentence}
              <select value={money} onChange={(e) => setMoney(e.target.value)}>
                <option value={DEPOT}>{depotName ? `Guthaben ${depotName}` : 'Guthaben im Depot'}</option>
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
                    <option value="">{preview && preview.matches.length === 0 && takenBooking === null ? 'Keine passende Buchung' : 'Bitte wählen'}</option>
                    {takenBooking !== null && <option value={takenBooking}>Bisherige Buchung</option>}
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
        {preview && !opening && (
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
        {mismatch && (
          <div className="w-effect out" role="alert">
            Gespeichert. Der Betrag weicht von der zugeordneten Buchung ab.
          </div>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <div className="dialog-actions">
          <div />
          <div className="dialog-buttons">
            {!mismatch && (
              <button type="button" onClick={onClose}>
                Abbrechen
              </button>
            )}
            <button type="submit" className="primary" disabled={busy}>
              {submitLabel}
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

/** Decision 127: "Depot A · 16,273 Stück", "2 Depots · 18 Stück" or "Noch kein Bestand". */
function holdingText(asset: Position): string {
  const held = asset.depots.filter((d) => d.units > 0)
  if (held.length === 0) {
    return 'Noch kein Bestand'
  }
  return `${held.length === 1 ? held[0].depotName : `${held.length} Depots`} · ${formatUnits(asset.units)} Stück`
}

/**
 * Decision 126: a picker of the assets with name, depot and units, with a search from 8 assets; "+ Neue Anlage" below
 * for a purchase.
 */
function AssetPicker({
  assets,
  sell,
  search,
  onSearch,
  onPick,
  onNew,
}: {
  assets: Position[]
  /** Decision 127: a sale picks a position, the asset in one depot with units. */
  sell: boolean
  search: string
  onSearch: (search: string) => void
  onPick: (id: number, depotAccountId?: number) => void
  onNew?: () => void
}) {
  const q = search.trim().toLowerCase()
  const shown = q === '' ? assets : assets.filter((a) => `${a.name} ${a.isin ?? ''} ${a.symbol ?? ''}`.toLowerCase().includes(q))
  const rows = sell
    ? shown.flatMap((a) =>
        a.depots
          .filter((d) => d.units > 0)
          .map((d) => ({ key: `${a.id}:${d.depotAccountId}`, id: a.id, depot: d.depotAccountId, name: a.name, meta: `${d.depotName} · ${formatUnits(d.units)} Stück` })),
      )
    : shown.map((a) => ({ key: String(a.id), id: a.id, depot: undefined, name: a.name, meta: holdingText(a) }))
  return (
    <div className="field">
      <span id="trade-asset-label">Anlage</span>
      {assets.length > 8 && <input aria-label="Anlage suchen" placeholder="Suchen" value={search} onChange={(e) => onSearch(e.target.value)} />}
      <ul className="w-list w-pick" aria-labelledby="trade-asset-label">
        {rows.map((r) => (
          <li key={r.key}>
            <button type="button" className="w-item" onClick={() => onPick(r.id, r.depot)}>
              <span className="main">
                <span className="t">{r.name}</span>
                <span className="m">{r.meta}</span>
              </span>
            </button>
          </li>
        ))}
        {rows.length === 0 && <li className="hint">{q === '' ? 'Noch keine Anlage mit Bestand.' : 'Kein Treffer.'}</li>}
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
  error,
  busy,
  onSave,
  onCancel,
}: {
  draft: AssetDraft
  onDraft: (draft: AssetDraft) => void
  error: string | null
  busy: boolean
  onSave: () => void
  onCancel?: () => void
}) {
  return (
    <div className="card w-new-asset" role="group" aria-label="Neue Anlage">
      <strong>Neue Anlage</strong>
      <AssetFields draft={draft} onChange={onDraft} />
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
