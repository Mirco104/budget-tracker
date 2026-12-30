import { useRef, useState } from 'react'
import { useQuoteLookup, useQuoteSearch, useQuoteSources, type AssetClass, type AssetFound, type PriceMode, type QuoteHit } from '../../api/wealth'
import { formatDate, todayIso } from '../../format'
import { useDebounced } from '../../useDebounced'
import { ErrorMessage } from '../ui/ErrorMessage'
import { Segmented } from '../ui/Segmented'
import { canFetch, withClass, withFound, type AssetDraft } from './assetDraft'
import { AssetHits, type TypedSearch } from './AssetHits'
import { ASSET_CLASSES, assetClassLabel, formatPrice } from './labels'
import { QuoteAttribution } from './QuoteAttribution'
import { SriPicker } from './SriPicker'

/**
 * Decision 126: class, "Kurse: Von Hand | Automatisch" and, by that choice, ISIN, WKN or symbol (optional) or the
 * search in the quote source with the confirmation of today's price; then name and SRI. R108: by hand, code and name
 * offer the assets of OpenFIGI to choose from (not for crypto, which it does not know well).
 */
export function AssetFields({ draft, onChange }: { draft: AssetDraft; onChange: (draft: AssetDraft) => void }) {
  const sources = useQuoteSources().data
  const automaticPossible = canFetch(sources, draft.assetClass)
  const automatic = draft.mode === 'AUTO' && automaticPossible
  const crypto = draft.assetClass === 'CRYPTO'

  function set(patch: Partial<AssetDraft>) {
    onChange({ ...draft, ...patch })
  }

  const [typed, setTyped] = useState<TypedSearch>(null)
  const codeInput = useRef<HTMLInputElement>(null)
  const nameInput = useRef<HTMLInputElement>(null)
  // Another class or price mode ends the search
  const search = automatic || crypto ? null : typed

  function chooseFound(found: AssetFound) {
    setTyped(null)
    onChange(withFound(draft, found))
  }

  /** As in R108 the chosen one sets the name. */
  function choose(hit: QuoteHit) {
    set({ hit, name: hit.name?.slice(0, 100) ?? draft.name })
  }

  return (
    <>
      <label className="field">
        Klasse
        <select value={draft.assetClass} onChange={(e) => onChange(withClass(draft, e.target.value as AssetClass, sources))}>
          {ASSET_CLASSES.map((c) => (
            <option key={c.value} value={c.value}>
              {c.label}
            </option>
          ))}
        </select>
      </label>
      <PriceModeField
        assetClass={draft.assetClass}
        possible={automaticPossible}
        value={automatic ? 'AUTO' : 'MANUAL'}
        onChange={(mode) => set({ mode, hit: null })}
      />
      {!automatic ? (
        <div className="field">
          <label className="field">
            ISIN, WKN oder Symbol (optional)
            <input
              ref={codeInput}
              value={draft.code}
              maxLength={20}
              placeholder={crypto ? 'BTC' : 'IE00B4L5Y983'}
              autoComplete="off"
              onChange={(e) => {
                setTyped({ by: 'code', text: e.target.value })
                set({ code: e.target.value })
              }}
            />
          </label>
          <AssetHits typed={search} by="code" input={codeInput} onChoose={chooseFound} />
        </div>
      ) : (
        <QuoteSearch
          assetClass={draft.assetClass}
          query={draft.query}
          hit={draft.hit}
          onQuery={(query) => set({ query })}
          onHit={(hit) => (hit === null ? set({ hit }) : choose(hit))}
        />
      )}
      <div className="field">
        <label className="field">
          Name
          <input
            ref={nameInput}
            value={draft.name}
            maxLength={100}
            autoComplete="off"
            onChange={(e) => {
              setTyped({ by: 'name', text: e.target.value })
              set({ name: e.target.value })
            }}
          />
        </label>
        <AssetHits typed={search} by="name" input={nameInput} onChoose={chooseFound} />
      </div>
      <div className="field">
        <SriPicker value={draft.sri} note={crypto ? ' · selbst gewählt' : ''} onChange={(sri) => set({ sri, sriChosen: true })} />
      </div>
    </>
  )
}

/**
 * Decision 126: "Kurse: Von Hand | Automatisch". Without a source for the class "Automatisch" looks unavailable; a
 * click on it keeps "Von Hand" and says why in an orange box.
 */
export function PriceModeField({
  assetClass,
  possible,
  value,
  onChange,
}: {
  assetClass: AssetClass
  possible: boolean
  value: PriceMode
  onChange: (mode: PriceMode) => void
}) {
  const [warnedFor, setWarnedFor] = useState<AssetClass | null>(null)
  return (
    <div className="field">
      <span>Kurse</span>
      <Segmented<PriceMode>
        label="Kurse"
        options={[
          { value: 'MANUAL', label: 'Von Hand' },
          { value: 'AUTO', label: 'Automatisch', muted: !possible && value !== 'AUTO' },
        ]}
        value={value}
        onChange={(mode) => {
          if (mode === 'AUTO' && !possible) {
            setWarnedFor(assetClass)
            return
          }
          setWarnedFor(null)
          onChange(mode)
        }}
      />
      {warnedFor === assetClass && !possible && (
        <div className="w-effect out" role="alert">
          Aktuell ist für {assetClassLabel(assetClass)} kein Abruf von Kursen möglich.
        </div>
      )}
    </div>
  )
}

/** Decision 126: the search in the quote source (from two characters, after a pause) and the list of hits. */
export function QuoteSearch({
  assetClass,
  query,
  hit,
  onQuery,
  onHit,
}: {
  assetClass: AssetClass
  query: string
  hit: QuoteHit | null
  onQuery: (query: string) => void
  onHit: (hit: QuoteHit | null) => void
}) {
  const asked = useDebounced(query, 400)
  const search = useQuoteSearch(assetClass, asked, hit === null)
  // Choosing and going back each remove the button with the focus, so the next field or button takes it
  const [moved, setMoved] = useState(false)
  function move(next: QuoteHit | null) {
    setMoved(true)
    onHit(next)
  }
  if (hit !== null) {
    return <QuoteStatus hit={hit} focused={moved} onChange={() => move(null)} />
  }
  const hits = search.data ?? []
  return (
    <div className="field">
      <span id="quote-search-label">Anlage suchen</span>
      <input
        aria-labelledby="quote-search-label"
        autoFocus={moved}
        value={query}
        placeholder="Name oder Symbol"
        autoComplete="off"
        onChange={(e) => onQuery(e.target.value)}
      />
      <ErrorMessage>{search.isError && 'Die Kursquelle ist nicht erreichbar.'}</ErrorMessage>
      {search.isSuccess && hits.length === 0 && <span className="hint">Kein Treffer.</span>}
      <QuoteAttribution className="quote-attribution hint" />
      {hits.length > 0 && (
        <ul className="w-hits" aria-label="Treffer">
          {hits.map((h) => (
            <li key={h.key}>
              <button type="button" className="w-hit" onClick={() => move(h)}>
                <span className="t">{h.name ?? h.symbol}</span>
                <span className="m">
                  {[h.name ? h.symbol : null, h.price !== null ? formatPrice(h.price) : null].filter(Boolean).join(' · ')}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

/** Decision 126: the visible confirmation that the chosen hit has a price today, or why not. */
export function QuoteStatus({ hit, focused, onChange }: { hit: QuoteHit; focused: boolean; onChange: () => void }) {
  const lookup = useQuoteLookup(hit.key)
  const title = [hit.name, hit.symbol ? `(${hit.symbol})` : null].filter(Boolean).join(' ')
  return (
    <div className="field">
      <span>Anlage in der Kursquelle</span>
      {lookup.isPending ? (
        <div className="w-effect neutral" role="status">
          Kurs wird abgefragt …
        </div>
      ) : lookup.isSuccess ? (
        <div className="w-effect save" role="status">
          <span aria-hidden="true">✓</span>
          <span>
            <b>Kurs gefunden: {title}</b>
            {formatPrice(lookup.data.price)} · {lookup.data.source}, {lookup.data.date === todayIso() ? 'heute' : formatDate(lookup.data.date)}
          </span>
        </div>
      ) : (
        <div className="w-effect out" role="alert">
          <span>
            <b>Kein Kurs gefunden.</b>
            Prüfe die Eingabe oder wähle Von Hand.
          </span>
        </div>
      )}
      <div className="w-row">
        <QuoteAttribution className="quote-attribution hint" />
        <button type="button" className="mini" autoFocus={focused} onClick={onChange}>
          Andere Anlage
        </button>
        {lookup.isError && (
          <button type="button" className="mini" onClick={() => void lookup.refetch()}>
            Erneut prüfen
          </button>
        )}
      </div>
    </div>
  )
}
