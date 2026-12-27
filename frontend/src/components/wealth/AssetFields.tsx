import { useEffect, useState } from 'react'
import { useIdentifierLookup, useQuoteLookup, useQuoteSearch, useQuoteSources, type AssetClass, type PriceMode, type QuoteHit } from '../../api/wealth'
import { formatDate, todayIso } from '../../format'
import { useDebounced } from '../../useDebounced'
import { Segmented } from '../ui/Segmented'
import { canFetch, identifierCode, withCode, type AssetDraft } from './assetDraft'
import { ASSET_CLASSES, assetClassLabel, formatPrice } from './labels'
import { QuoteAttribution } from './QuoteAttribution'
import { SriPicker } from './SriPicker'

/**
 * Decision 126: class, "Kurse: Von Hand | Automatisch" and, by that choice, ISIN, WKN or symbol (optional) or the
 * search in the quote source with the confirmation of today's price; then name and SRI. Decision 131: for an ISIN or
 * WKN by hand OpenFIGI proposes the name and, unless the user chose one, the class.
 */
export function AssetFields({ draft, onChange }: { draft: AssetDraft; onChange: (draft: AssetDraft) => void }) {
  const sources = useQuoteSources().data
  const automaticPossible = canFetch(sources, draft.assetClass)
  const automatic = draft.mode === 'AUTO' && automaticPossible
  const crypto = draft.assetClass === 'CRYPTO'

  function set(patch: Partial<AssetDraft>) {
    onChange({ ...draft, ...patch })
  }

  const typed = useDebounced(draft.code, 400)
  const lookupCode = !automatic && !crypto ? identifierCode(typed) : null
  const proposal = useIdentifierLookup(lookupCode)
  useEffect(() => {
    if (lookupCode === null || !proposal.isSuccess || draft.proposedFor === lookupCode) {
      return
    }
    // the user has typed on since the question
    if (identifierCode(draft.code) !== lookupCode) {
      return
    }
    const found = proposal.data
    const name = draft.name.trim() === '' && found ? found.name : null
    onChange({
      ...draft,
      proposedFor: lookupCode,
      proposedName: name,
      // never overwrites what the user entered; the price mode stays "Von Hand"
      name: name ?? draft.name,
      assetClass: !draft.classChosen && found?.assetClass ? found.assetClass : draft.assetClass,
    })
  }, [lookupCode, proposal.isSuccess, proposal.data, draft, onChange])

  function chooseClass(next: AssetClass) {
    set({
      assetClass: next,
      classChosen: true,
      // F3: without a key information document the user chooses the SRI, suggestion 7
      sri: next === 'CRYPTO' ? 7 : draft.sri,
      mode: canFetch(sources, next) ? 'AUTO' : 'MANUAL',
      hit: null,
    })
  }

  function choose(hit: QuoteHit) {
    // a name proposed for a code typed before is not the user's
    const open = draft.name.trim() === '' || draft.name === draft.proposedName
    set({ hit, name: open ? (hit.name ?? '') : draft.name })
  }

  return (
    <>
      <label className="field">
        Klasse
        <select value={draft.assetClass} onChange={(e) => chooseClass(e.target.value as AssetClass)}>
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
        <label className="field">
          ISIN, WKN oder Symbol (optional)
          <input
            value={draft.code}
            maxLength={20}
            placeholder={crypto ? 'BTC' : 'IE00B4L5Y983'}
            autoComplete="off"
            onChange={(e) => onChange(withCode(draft, e.target.value))}
          />
        </label>
      ) : (
        <QuoteSearch
          assetClass={draft.assetClass}
          query={draft.query}
          hit={draft.hit}
          onQuery={(query) => set({ query })}
          onHit={(hit) => (hit === null ? set({ hit }) : choose(hit))}
        />
      )}
      <label className="field">
        Name
        <input value={draft.name} maxLength={100} onChange={(e) => set({ name: e.target.value })} />
      </label>
      <div className="field">
        <span>Risikoklasse (SRI){crypto ? ' · selbst gewählt' : ''}</span>
        <SriPicker value={draft.sri} onChange={(sri) => set({ sri })} />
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
  if (hit !== null) {
    return <QuoteStatus hit={hit} onChange={() => onHit(null)} />
  }
  const hits = search.data ?? []
  return (
    <div className="field">
      <span id="quote-search-label">Anlage suchen</span>
      <input
        aria-labelledby="quote-search-label"
        value={query}
        placeholder="Name oder Symbol"
        autoComplete="off"
        onChange={(e) => onQuery(e.target.value)}
      />
      {search.isError && (
        <p className="error" role="alert">
          Die Kursquelle ist nicht erreichbar.
        </p>
      )}
      {search.isSuccess && hits.length === 0 && <span className="hint">Kein Treffer.</span>}
      <QuoteAttribution className="quote-attribution hint" />
      {hits.length > 0 && (
        <ul className="w-hits" aria-label="Treffer">
          {hits.map((h) => (
            <li key={h.key}>
              <button type="button" className="w-hit" onClick={() => onHit(h)}>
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
export function QuoteStatus({ hit, onChange }: { hit: QuoteHit; onChange: () => void }) {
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
        <button type="button" className="mini" onClick={onChange}>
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
