import { describe, expect, it } from 'vitest'
import { areaOf, pageOf } from './router'

describe('pageOf', () => {
  // Section 28: an empty address is the start page "Meine Finanzen"
  it('opens the start page for an empty address', () => {
    expect(pageOf('')).toBe('home')
    expect(pageOf('#/')).toBe('home')
  })

  it('takes the longest matching address, so a wealth tab is not the wealth overview', () => {
    expect(pageOf('#/vermoegen')).toBe('wealth')
    expect(pageOf('#/vermoegen/depots')).toBe('depots')
    expect(pageOf('#/vermoegen/steuern')).toBe('tax')
    expect(pageOf('#/auswertung/rueckblick')).toBe('evaluation')
  })

  it('opens the page Sparen under its address and the former one', () => {
    expect(pageOf('#/vermoegen/sparen')).toBe('saving')
    expect(pageOf('#/vermoegen/sparplaene')).toBe('saving')
  })

  it('shows the overview for an unknown address', () => {
    expect(pageOf('#/gibt-es-nicht')).toBe('overview')
  })
})

describe('areaOf', () => {
  it('puts the wealth pages into the area Vermögen and all others into Budget', () => {
    expect(areaOf('depots')).toBe('wealth')
    expect(areaOf('planning')).toBe('budget')
    expect(areaOf('settings')).toBe('budget')
    expect(areaOf('home')).toBeNull()
  })
})
