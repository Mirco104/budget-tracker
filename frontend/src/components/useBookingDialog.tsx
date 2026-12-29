import { useState } from 'react'
import { fetchTransaction } from '../api/transactions'
import type { Category, Transaction } from '../api/types'
import { BookingDialog } from './BookingDialog'
import { goalValue } from './potValue'
import { Toast } from './ui/Toast'

interface Options {
  categories: Category[] | undefined
  defaultDate: string
}

/** Opens the booking dialog for a new or an existing entry and shows the confirmation afterwards. */
export function useBookingDialog({ categories, defaultDate }: Options) {
  // undefined: closed; null: new booking
  const [entry, setEntry] = useState<Transaction | null | undefined>(undefined)
  // R90: what a new booking is paid from, e.g. "Daraus bezahlen" of a saving goal
  const [payFrom, setPayFrom] = useState<string | undefined>(undefined)
  const [toast, setToast] = useState<string | null>(null)

  // Ticket #238: the counterpart of a transfer opens in place of the booking (it may lie in another month)
  async function open(id: number) {
    try {
      setEntry(await fetchTransaction(id))
    } catch {
      setToast('Die Gegenbuchung konnte nicht geladen werden.')
    }
  }

  const element = (
    <>
      {entry !== undefined && categories && (
        <BookingDialog
          // A new key starts the dialog with the values of the opened booking
          key={entry?.id ?? 'new'}
          categories={categories}
          entry={entry}
          defaultDate={defaultDate}
          payFrom={payFrom}
          onClose={() => setEntry(undefined)}
          onDone={(message) => {
            setEntry(undefined)
            setToast(message)
          }}
          onOpen={(id) => void open(id)}
        />
      )}
      {toast && <Toast message={toast} onDone={() => setToast(null)} />}
    </>
  )

  return {
    openNew: () => {
      setPayFrom(undefined)
      setEntry(null)
    },
    /** "Neue Buchung" with this saving goal at "Bezahlt aus". */
    openPayment: (goalId: number) => {
      setPayFrom(goalValue(goalId))
      setEntry(null)
    },
    openEdit: (selected: Transaction) => setEntry(selected),
    element,
  }
}
