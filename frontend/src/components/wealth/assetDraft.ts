import type { AssetClass, PriceMode, QuoteHit, QuoteSources, SriSource } from '../../api/wealth'

/** Decision 126: what the user has entered for a new asset, in "Bestand" and "+ Neue Anlage". */
export interface AssetDraft {
  assetClass: AssetClass
  mode: PriceMode
  name: string
  /** ISIN, WKN or symbol by hand, optional. */
  code: string
  /** Decision 129: whether the user chose the class; a proposal from OpenFIGI changes it only when not. */
  classChosen: boolean
  /** Decision 129: the code the proposal from OpenFIGI was applied for, with its ticker. */
  proposal: { code: string; ticker: string | null } | null
  sri: number
  /** The search words for automatic prices and the hit chosen from the list. */
  query: string
  hit: QuoteHit | null
}

const ISIN = /^[A-Za-z]{2}[A-Za-z0-9]{9}[0-9]$/
/** Six letters or digits with at least one digit; six letters alone are a symbol. */
const WKN = /^(?=.*[0-9])[A-Za-z0-9]{6}$/

/** Decision 129: the code in capitals when it looks like an ISIN or WKN (the backend checks the ISIN), else null. */
export function identifierCode(value: string): string | null {
  const code = value.trim()
  return ISIN.test(code) || WKN.test(code) ? code.toUpperCase() : null
}

/** Whether a quote source that is on knows the class (section 28.5). */
export function canFetch(sources: QuoteSources | undefined, assetClass: AssetClass): boolean {
  return sources ? (assetClass === 'CRYPTO' ? sources.crypto : sources.securities) : false
}

export function newDraft(sources: QuoteSources | undefined): AssetDraft {
  return {
    assetClass: 'ETF',
    mode: canFetch(sources, 'ETF') ? 'AUTO' : 'MANUAL',
    name: '',
    code: '',
    classChosen: false,
    proposal: null,
    sri: 4,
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
  sri: number
  sriSource: SriSource
  priceMode: PriceMode
  sourceKey: string | null
} {
  const automatic = draft.mode === 'AUTO'
  const code = splitCode(draft.code)
  // Decision 129: a WKN is not stored; with a proposal its ticker is the symbol
  const wkn = identifierCode(draft.code)
  const ticker = wkn !== null && code.isin === null && draft.proposal?.code === wkn ? draft.proposal.ticker : null
  return {
    name: draft.name.trim(),
    isin: automatic ? null : code.isin,
    symbol: automatic ? (draft.hit?.symbol ?? null) : (ticker ?? code.symbol),
    assetClass: draft.assetClass,
    sri: draft.sri,
    // F3: without a key information document (e.g. crypto) the user chose the SRI
    sriSource: draft.assetClass === 'CRYPTO' ? 'OWN' : 'KID',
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
