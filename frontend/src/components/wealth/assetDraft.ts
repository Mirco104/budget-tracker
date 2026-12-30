import type { AssetClass, AssetFound, PriceMode, QuoteHit, QuoteSources, SriSource } from '../../api/wealth'

/** Decision 126: what the user has entered for a new asset, in "Bestand" and "+ Neue Anlage". */
export interface AssetDraft {
  assetClass: AssetClass
  mode: PriceMode
  name: string
  /** ISIN, WKN or symbol by hand, optional. */
  code: string
  /** Null without a risk class (decision 141). */
  sri: number | null
  /** F3: whether the user chose the SRI; the suggestion for the class changes it only when not. */
  sriChosen: boolean
  /** The search words for automatic prices and the hit chosen from the list. */
  query: string
  hit: QuoteHit | null
}

const DEFAULT_CLASS: AssetClass = 'ETF'

/** F3: crypto has no key information document, suggestion 7; the others start without one (decision 141). */
function suggestedSri(assetClass: AssetClass): number | null {
  return assetClass === 'CRYPTO' ? 7 : null
}

const ISIN = /^[A-Za-z]{2}[A-Za-z0-9]{9}[0-9]$/
/** Six letters or digits with at least one digit; six letters alone are a symbol. */
const WKN = /^(?=.*[0-9])[A-Za-z0-9]{6}$/
/**
 * R108: the class of a chosen asset. Unknown it stays, and OpenFIGI calls commodities ETF too, so "Rohstoff" chosen by
 * the user stays as well.
 */
export function classOfFound(current: AssetClass, found: AssetFound): AssetClass {
  return found.assetClass === null || (current === 'COMMODITY' && found.assetClass === 'ETF') ? current : found.assetClass
}

/** Decision 221: an ISIN or WKN in the field stays, the hit of a name only brings a symbol, which is not unique. */
export function codeOfFound(current: string, found: AssetFound): string {
  const code = current.trim()
  return ISIN.test(code) || WKN.test(code) ? code.toUpperCase() : found.code
}

/** R108: a chosen asset sets name, class and code; the price mode stays "Von Hand". */
export function withFound(draft: AssetDraft, found: AssetFound): AssetDraft {
  return { ...draft, name: found.name.slice(0, 100), code: codeOfFound(draft.code, found), assetClass: classOfFound(draft.assetClass, found) }
}

/** A class the user chose; the SRI follows its suggestion (F3), one the user chose stays. */
export function withClass(draft: AssetDraft, assetClass: AssetClass, sources: QuoteSources | undefined): AssetDraft {
  return {
    ...draft,
    assetClass,
    sri: draft.sriChosen ? draft.sri : suggestedSri(assetClass),
    mode: canFetch(sources, assetClass) ? 'AUTO' : 'MANUAL',
    hit: null,
  }
}

/** Whether a quote source that is on knows the class (section 28.5). */
export function canFetch(sources: QuoteSources | undefined, assetClass: AssetClass): boolean {
  return sources ? (assetClass === 'CRYPTO' ? sources.crypto : sources.securities) : false
}

export function newDraft(sources: QuoteSources | undefined): AssetDraft {
  return {
    assetClass: DEFAULT_CLASS,
    mode: canFetch(sources, DEFAULT_CLASS) ? 'AUTO' : 'MANUAL',
    name: '',
    code: '',
    sri: suggestedSri(DEFAULT_CLASS),
    sriChosen: false,
    query: '',
    hit: null,
  }
}

/** A code by hand is an ISIN when it looks like one, else a symbol; empty is neither. */
export function splitCode(value: string): { isin: string | null; symbol: string | null } {
  const code = value.trim()
  return { isin: ISIN.test(code) ? code : null, symbol: code !== '' && !ISIN.test(code) ? code : null }
}

/** The asset fields of the request; a code by hand is an ISIN when it looks like one, else a symbol. */
export function draftFields(draft: AssetDraft): {
  name: string
  isin: string | null
  symbol: string | null
  assetClass: AssetClass
  sri: number | null
  sriSource: SriSource
  priceMode: PriceMode
  sourceKey: string | null
} {
  const automatic = draft.mode === 'AUTO'
  const code = splitCode(draft.code)
  return {
    name: draft.name.trim(),
    isin: automatic ? null : code.isin,
    symbol: automatic ? (draft.hit?.symbol ?? null) : code.symbol,
    assetClass: draft.assetClass,
    sri: draft.sri,
    // F3: without a key information document (e.g. crypto) the user chose the SRI
    sriSource: draft.assetClass === 'CRYPTO' || draft.sri === null ? 'OWN' : 'KID',
    priceMode: draft.mode,
    sourceKey: automatic ? (draft.hit?.key ?? null) : null,
  }
}

/** The first missing entry, null when the draft can be saved; automatic prices need a confirmed price. */
export function draftError(draft: AssetDraft, priceFound: boolean): string | null {
  if (draft.mode === 'AUTO' && (draft.hit === null || !priceFound)) {
    return 'Bitte eine Anlage aus der Suche wählen, für die ein Kurs gefunden wurde.'
  }
  if (draft.name.trim() === '') {
    return 'Der Name ist Pflicht.'
  }
  return null
}
