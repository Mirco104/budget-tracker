import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AccountLine } from '../api/types'
import { AccountDialog } from './AccountDialog'

// Fictional banks and accounts, shaped like the backend responses.
const banks = [
  { id: 1, name: 'Bank A', used: true },
  { id: 2, name: 'Bank B', used: false },
]

const depot: AccountLine = {
  id: 5, name: 'Depot A', iban: null, role: 'DEPOT', defaultAccount: false, archived: false, balance: 0,
  statementDate: null, statementAmount: null, lowerLimitMode: 'OFF', lowerLimit: null, belowLimit: false,
  bankId: 1, bank: 'Bank A',
}

function renderDialog(account: AccountLine | null, bankPost: { status: number; body: unknown }) {
  const fetchMock = vi.fn((url: string, init?: RequestInit) => {
    const method = init?.method ?? 'GET'
    if (url === '/api/banks' && method === 'POST') {
      return Promise.resolve(new Response(JSON.stringify(bankPost.body), { status: bankPost.status }))
    }
    const body = url === '/api/banks' ? banks : url.startsWith('/api/bank-accounts') && method !== 'GET' ? { id: 9 } : []
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }))
  })
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <AccountDialog account={account} onClose={() => {}} />
    </QueryClientProvider>,
  )
  return fetchMock
}

function sent(fetchMock: ReturnType<typeof vi.fn>, method: string) {
  const call = fetchMock.mock.calls.find(([url, init]) => String(url).startsWith('/api/bank-accounts') && (init as RequestInit)?.method === method)
  return JSON.parse(String((call?.[1] as RequestInit).body))
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('BankSelect in the account dialog', () => {
  // Decision 130: the bank is chosen from the user's banks, also when creating
  it('chooses an existing bank for a new account', async () => {
    const fetchMock = renderDialog(null, { status: 201, body: {} })
    const dialog = screen.getByRole('dialog', { name: 'Neues Konto' })
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Depot B' } })
    await within(dialog).findByRole('option', { name: 'Bank B' })
    fireEvent.change(within(dialog).getByRole('combobox', { name: 'Bank' }), { target: { value: '2' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toEqual({ name: 'Depot B', iban: null, role: 'EVERYDAY', bankId: 2 }))
  })

  it('adds a new bank in place and takes the existing one for another spelling', async () => {
    const fetchMock = renderDialog(depot, { status: 409, body: { status: 409, detail: 'Die Bank "Bank B" gibt es schon.', existingId: 2 } })
    await screen.findByRole('option', { name: 'Bank A' })
    const select = screen.getByRole('combobox', { name: 'Bank' })
    expect(select).toHaveValue('1')
    fireEvent.change(select, { target: { value: 'new' } })
    fireEvent.change(screen.getByLabelText('Name der Bank'), { target: { value: 'bank b' } })
    fireEvent.click(screen.getByRole('button', { name: 'Anlegen' }))

    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Bank' })).toHaveValue('2'))
    const post = fetchMock.mock.calls.find(([url, init]) => url === '/api/banks' && (init as RequestInit)?.method === 'POST')
    expect(JSON.parse(String((post?.[1] as RequestInit).body))).toEqual({ name: 'bank b' })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(sent(fetchMock, 'PUT')).toMatchObject({ name: 'Depot A', bankId: 2 }))
  })

  it('clears the bank with Keine', async () => {
    const fetchMock = renderDialog(depot, { status: 201, body: {} })
    await screen.findByRole('option', { name: 'Bank A' })
    fireEvent.change(screen.getByRole('combobox', { name: 'Bank' }), { target: { value: '' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(sent(fetchMock, 'PUT')).toMatchObject({ bankId: null }))
  })

  // Decision 130: a typed bank must not get lost when the account is saved without "Anlegen"
  it('creates the typed bank when the account is saved', async () => {
    const fetchMock = renderDialog(depot, { status: 201, body: { id: 3, name: 'Bank C', used: false } })
    await screen.findByRole('option', { name: 'Bank A' })
    fireEvent.change(screen.getByRole('combobox', { name: 'Bank' }), { target: { value: 'new' } })
    fireEvent.change(screen.getByLabelText('Name der Bank'), { target: { value: ' Bank C ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'PUT')).toMatchObject({ name: 'Depot A', bankId: 3 }))
    const post = fetchMock.mock.calls.find(([url, init]) => url === '/api/banks' && (init as RequestInit)?.method === 'POST')
    expect(JSON.parse(String((post?.[1] as RequestInit).body))).toEqual({ name: 'Bank C' })
  })

  it('chooses the existing bank for a typed name in another spelling when the account is saved', async () => {
    const fetchMock = renderDialog(null, { status: 409, body: { status: 409, detail: 'Die Bank "Bank B" gibt es schon.', existingId: 2 } })
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Depot B' } })
    fireEvent.change(screen.getByRole('combobox', { name: 'Bank' }), { target: { value: 'new' } })
    fireEvent.change(screen.getByLabelText('Name der Bank'), { target: { value: 'BANK B' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    await waitFor(() => expect(sent(fetchMock, 'POST')).toMatchObject({ name: 'Depot B', bankId: 2 }))
  })

  it('does not save the account when the bank cannot be created', async () => {
    const fetchMock = renderDialog(depot, { status: 400, body: { status: 400, detail: 'Die Bank ist ungültig.' } })
    await screen.findByRole('option', { name: 'Bank A' })
    fireEvent.change(screen.getByRole('combobox', { name: 'Bank' }), { target: { value: 'new' } })
    fireEvent.change(screen.getByLabelText('Name der Bank'), { target: { value: 'Bank C' } })
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Die Bank ist ungültig.')
    expect(screen.getByLabelText('Name der Bank')).toHaveValue('Bank C')
    expect(fetchMock.mock.calls.some(([url, init]) => String(url).startsWith('/api/bank-accounts') && (init as RequestInit)?.method === 'PUT')).toBe(false)
  })
})
