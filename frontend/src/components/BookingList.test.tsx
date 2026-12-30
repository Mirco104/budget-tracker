import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import type { Transaction } from '../api/types'
import { BookingList } from './BookingList'

const entry = {
  id: 1, date: '2026-12-01', amount: -950, description: 'Miete', categoryId: 3, categoryName: 'Wohnen', transfer: false,
  counted: true, calculationCategoryId: 3, saving: false, accountId: 1, accountName: 'Girokonto',
} as Transaction

function renderList(stage: number, entries: Transaction[]) {
  const client = new QueryClient()
  client.setQueryData(['me'], { id: 1, istStage: stage, setupDone: true })
  render(
    <QueryClientProvider client={client}>
      <BookingList entries={entries} categories={[]} today="2026-12-27" showAccount onSelect={() => {}} />
    </QueryClientProvider>,
  )
}

describe('BookingList', () => {
  // R35: below stage 4 a booking shows no category
  it('starts with the account when there is no category before it', () => {
    renderList(3, [entry])
    expect(screen.getByText('Girokonto')).toHaveTextContent(/^Girokonto$/)
  })

  it('separates the account from what stands before it', () => {
    renderList(4, [entry])
    expect(screen.getByText(/Wohnen/)).toHaveTextContent(/^Wohnen · Girokonto$/)
  })

  // R90, R91
  it('names what paid an expense and what a transfer is for', () => {
    renderList(4, [
      { ...entry, paidFrom: { kind: 'GOAL', name: 'Urlaub', amount: 480 } },
      { ...entry, id: 2, description: 'Auf Tagesgeld', transfer: true, saving: true, purpose: { kind: 'GOAL', name: 'Auto' } },
      { ...entry, id: 3, description: 'Für die Kfz', transfer: true, saving: true, purpose: { kind: 'RESERVE', name: 'Kfz-Versicherung' } },
    ])
    expect(screen.getByRole('button', { name: /^Miete/ })).toHaveTextContent('Urlaub 480,00 €')
    expect(screen.getByRole('button', { name: /^Auf Tagesgeld/ })).toHaveTextContent('Sparen für Auto')
    expect(screen.getByRole('button', { name: /^Für die Kfz/ })).toHaveTextContent('Rücklage Kfz-Versicherung')
  })
})
