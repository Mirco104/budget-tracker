import type { AssetClass, PriceMode, TradeKind, WealthItemClass } from '../../api/wealth'

// Section 28: the German names of the wealth part, one name per thing everywhere

export const ASSET_CLASSES: { value: AssetClass; label: string }[] = [
  { value: 'ETF', label: 'ETF' },
  { value: 'STOCK', label: 'Aktie' },
  { value: 'FUND', label: 'Fonds' },
  { value: 'BOND', label: 'Anleihe' },
  { value: 'CRYPTO', label: 'Krypto' },
  { value: 'COMMODITY', label: 'Rohstoff' },
]

export function assetClassLabel(value: AssetClass): string {
  return ASSET_CLASSES.find((c) => c.value === value)?.label ?? value
}

export const REAL_CLASSES: { value: WealthItemClass; label: string }[] = [
  { value: 'PROPERTY', label: 'Immobilie' },
  { value: 'VEHICLE', label: 'Fahrzeug' },
  { value: 'OTHER', label: 'Sonstiges' },
]

export const DEBT_CLASSES: { value: WealthItemClass; label: string }[] = [
  { value: 'LOAN', label: 'Kredit' },
  { value: 'OTHER', label: 'Sonstiges' },
]

export function itemClassLabel(value: WealthItemClass): string {
  return [...REAL_CLASSES, ...DEBT_CLASSES].find((c) => c.value === value)?.label ?? value
}

export const PRICE_MODES: { value: PriceMode; label: string }[] = [
  { value: 'AUTO', label: 'Automatisch' },
  { value: 'MANUAL', label: 'Von Hand' },
]

export function tradeKindLabel(kind: TradeKind): string {
  return kind === 'HOLDING' ? 'Bestand übernommen' : kind === 'BUY' ? 'Kauf' : 'Verkauf'
}

const units = new Intl.NumberFormat('de-DE', { maximumFractionDigits: 8 })

/** "118,1" or "0,0421": units with up to 8 decimals. */
export function formatUnits(value: number): string {
  return units.format(value)
}

const price = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR', maximumFractionDigits: 6 })

/** A price with up to 6 decimals, at least 2. */
export function formatPrice(value: number | null): string {
  return value === null ? '–' : price.format(value)
}

const inputNumber = new Intl.NumberFormat('de-DE', { maximumFractionDigits: 12, useGrouping: false })

/** A number for an input field, e.g. 12.5 → "12,5" (decision 127: an edited trade shows its values). */
export function toInput(value: number): string {
  return inputNumber.format(value)
}

/** "1.234,567" -> 1234.567, also with "€" as in a copied amount; null for anything else. */
export function parseDecimal(input: string): number | null {
  const text = input.trim().replace(/\s*€$/, '').replace(/\./g, '').replace(',', '.')
  if (text === '' || !/^\d+(\.\d+)?$/.test(text)) {
    return null
  }
  return Number(text)
}
