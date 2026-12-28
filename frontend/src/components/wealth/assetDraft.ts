import type { AssetClass, PriceMode, QuoteHit, QuoteSources, SriSource } from '../../api/wealth'

/** Decision 126: what the user has entered for a new asset, in "Bestand" and "+ Neue Anlage". */
export interface AssetDraft {
  assetClass: AssetClass
  mode: PriceMode
  name: string
  /** ISIN, WKN or symbol by hand, optional. */
  code: string
  /** Decision 131: whether the user chose the class; a proposal from OpenFIGI changes it only when not. */
  classChosen: boolean
  /** Decision 131: the code the proposal from OpenFIGI was applied for. */
  proposedFor: string | null
  /** Decision 131: the name the app filled in; while it is unchanged, a new code takes it back. */
  proposedName: string | null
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

/** Decision 131: the code in capitals when it looks like an ISIN or WKN (the backend checks the ISIN), else null. */
export function identifierCode(value: string): string | null {
  const code = value.trim()
  return ISIN.test(code) || WKN.test(code) ? code.toUpperCase() : null
}

/** Decision 131: a new code; what the app proposed for the old one goes, what the user entered stays. */
export function withCode(draft: AssetDraft, code: string): AssetDraft {
  if (draft.proposedFor === null || identifierCode(code) === draft.proposedFor) {
    return { ...draft, code }
  }
  return {
    ...draft,
    code,
    name: draft.name === draft.proposedName ? '' : draft.name,
    assetClass: draft.classChosen ? draft.assetClass : DEFAULT_CLASS,
    proposedFor: null,
    proposedName: null,
  }
}

/** A class the user chose; the SRI follows its suggestion (F3), one the user chose stays. */
export function withClass(draft: AssetDraft, assetClass: AssetClass, sources: QuoteSources | undefined): AssetDraft {
  return {
    ...draft,
    assetClass,
    classChosen: true,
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
    classChosen: false,
    proposedFor: null,
    proposedName: null,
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
