import { describe, expect, it } from 'vitest'
import { draftFields, newDraft, withClass, withFound } from './assetDraft'

describe('withClass', () => {
  // F3: 7 is only the suggestion for crypto
  it('takes the suggested SRI of crypto back with the class', () => {
    const crypto = withClass(newDraft(undefined), 'CRYPTO', undefined)
    expect(crypto.sri).toBe(7)
    expect(withClass(crypto, 'ETF', undefined).sri).toBeNull()
  })

  // Decision 141
  it('saves an asset without a risk class', () => {
    expect(draftFields({ ...newDraft(undefined), name: 'Welt-ETF' })).toMatchObject({ sri: null, sriSource: 'OWN' })
    expect(draftFields({ ...newDraft(undefined), name: 'Welt-ETF', sri: 4 })).toMatchObject({ sri: 4, sriSource: 'KID' })
  })

  it('keeps an SRI the user chose', () => {
    const chosen = { ...newDraft(undefined), sri: 5, sriChosen: true }
    const crypto = withClass(chosen, 'CRYPTO', undefined)
    expect(crypto.sri).toBe(5)
    expect(withClass(crypto, 'ETF', undefined).sri).toBe(5)
  })
})

describe('withFound', () => {
  const found = { name: 'ANLAGE A', assetClass: 'STOCK', code: 'AAA' } as const

  // R108
  it('sets name, class and code, also over a name already typed', () => {
    const draft = { ...newDraft(undefined), name: 'Meine', code: 'aaa', sri: 4 }
    expect(withFound(draft, found)).toEqual({ ...draft, name: 'ANLAGE A', assetClass: 'STOCK', code: 'AAA' })
  })

  // Decision 221
  it('keeps an ISIN or WKN and replaces only a symbol or nothing', () => {
    const codeAfter = (code: string) => withFound({ ...newDraft(undefined), code }, found).code
    expect(codeAfter('IE00B4L5Y983')).toBe('IE00B4L5Y983')
    expect(codeAfter(' a0rpwh ')).toBe('A0RPWH')
    expect(codeAfter('EUNL')).toBe('AAA')
    expect(codeAfter('')).toBe('AAA')
  })

  it('keeps the class when OpenFIGI does not know a better one', () => {
    const gold = withClass(newDraft(undefined), 'COMMODITY', undefined)
    expect(withFound(gold, { ...found, assetClass: 'ETF' }).assetClass).toBe('COMMODITY')
    expect(withFound(gold, { ...found, assetClass: null }).assetClass).toBe('COMMODITY')
    expect(withFound(gold, found).assetClass).toBe('STOCK')
  })
})
