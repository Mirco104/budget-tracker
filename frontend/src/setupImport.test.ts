import { beforeEach, describe, expect, it } from 'vitest'
import { clearSetupSession, keepSetupOf } from './setupImport'

describe('the session data of the setup', () => {
  beforeEach(() => window.sessionStorage.clear())

  it('stays for the same user and is gone for another one in the same tab', () => {
    keepSetupOf(1)
    window.sessionStorage.setItem('setup-path', 'plan')
    window.sessionStorage.setItem('setup-skipped', '[5]')
    keepSetupOf(1)
    expect(window.sessionStorage.getItem('setup-path')).toBe('plan')
    keepSetupOf(2)
    expect(window.sessionStorage.getItem('setup-path')).toBeNull()
    expect(window.sessionStorage.getItem('setup-skipped')).toBeNull()
  })

  it('is gone for another user also after the setup started again', () => {
    keepSetupOf(1)
    clearSetupSession()
    window.sessionStorage.setItem('setup-path', 'stored')
    keepSetupOf(2)
    expect(window.sessionStorage.getItem('setup-path')).toBeNull()
  })

  it('is cleared as a whole, other data stays', () => {
    window.sessionStorage.setItem('setup-import', '{}')
    window.sessionStorage.setItem('filter', 'x')
    clearSetupSession()
    expect(Object.keys(window.sessionStorage)).toEqual(['filter'])
  })
})
