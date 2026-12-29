import { describe, expect, it } from 'vitest'
import { draftFields, newDraft, withClass, withCode } from './assetDraft'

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

  it('counts as chosen by the user, so a new code keeps the class', () => {
    const bond = { ...withClass(newDraft(undefined), 'BOND', undefined), proposedFor: 'A0RPWH' }
    expect(withCode(bond, 'A1').assetClass).toBe('BOND')
  })
})
