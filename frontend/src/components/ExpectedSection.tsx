import { useEffect, useRef, useState, type Dispatch, type SetStateAction } from 'react'
import { errorText } from '../api/client'
import { usePayTerm, useSkipTerm, useTerms, useUnpayTerm, useUnskipTerm } from '../api/terms'
import type { Category, Term } from '../api/types'
import { formatDate, formatEuro, formatSigned, todayIso } from '../format'
import { ROUTES } from '../router'
import { BookingDialog } from './BookingDialog'
import { Dialog } from './ui/Dialog'
import { ErrorMessage } from './ui/ErrorMessage'
import { Icon } from './ui/Icon'
import { Toast } from './ui/Toast'

/** "03.11." */
function formatDayMonth(isoDate: string): string {
  return `${isoDate.slice(8, 10)}.${isoDate.slice(5, 7)}.`
}

const keyOf = (term: Term) => `${term.itemKey}-${term.date}`

interface Props {
  /** First and last day of the month whose terms are shown (ISO dates). */
  from: string
  to: string
  categories: Category[]
  /** Scroll the section into view, e.g. for "#/transaktionen/erwartet". */
  focus?: boolean
  /** On the Übersicht inside its card: only what is open and what was ticked off or skipped since the page is open (R104). */
  embedded?: boolean
  /** The keys of these handled rows and their setter, kept by a page that shows several months. */
  kept?: [string[], Dispatch<SetStateAction<string[]>>]
}

/** Decision 132: transferred for a savings plan, but not bought; in the depot only if the app knows one. */
function transferredText(term: Term): string {
  return term.run === 'SKIPPED'
    ? 'umgebucht, Kauf ausgesetzt'
    : term.inDepot
      ? 'im Depot'
      : 'umgebucht, noch nicht gekauft'
}

/**
 * Concept 4.2: what is still expected this month. Shown are terms that have no booking yet, ticked-off ones and
 * skipped ones; terms that a booking already fulfils are in the list above. An automatic item says when it is
 * entered (P6); the others have a circle to tick off (P7), a tick to undo, and a tap opens the choices. The green
 * tick is done and the row struck through (R104); money that is transferred for a savings plan but not bought with yet has its own sign (decision 132).
 */
export function ExpectedSection({ from, to, categories, focus = false, embedded = false, kept }: Props) {
  const terms = useTerms(from, to)
  const pay = usePayTerm()
  const unpay = useUnpayTerm()
  const skip = useSkipTerm()
  const unskip = useUnskipTerm()
  const [chosen, setChosen] = useState<Term | null>(null)
  const [other, setOther] = useState<Term | null>(null)
  const [message, setMessage] = useState<{ text: string; undo?: () => void } | null>(null)
  const [error, setError] = useState<string | null>(null)
  const ref = useRef<HTMLElement>(null)
  // R104: handled since the page is open; these rows stay until the page is left
  const own = useState<string[]>([])
  const [handled, setHandled] = kept ?? own
  // One action at a time: a double click must not tick off twice
  const running = useRef(false)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (focus && terms.data) {
      ref.current?.scrollIntoView?.({ block: 'start' })
    }
  }, [focus, terms.data])

  if (!terms.data) {
    return terms.error ? <p className="error">Erwartete Zahlungen konnten nicht geladen werden.</p> : null
  }
  const shown = terms.data.filter(
    (term) =>
      term.open ||
      handled.includes(keyOf(term)) ||
      (!embedded &&
        (term.status === 'TRANSFERRED' ||
          term.status === 'SKIPPED' ||
          (term.status === 'FULFILLED' && term.linked && term.entryMode !== 'AUTO'))),
  )

  async function act(action: () => Promise<unknown>, text: string, undo?: () => void) {
    if (running.current) {
      return
    }
    running.current = true
    setBusy(true)
    setError(null)
    try {
      await action()
      setChosen(null)
      setMessage({ text, undo })
    } catch (e) {
      setError(errorText(e, 'Das hat nicht geklappt.'))
    } finally {
      running.current = false
      setBusy(false)
    }
  }

  const ref_ = (term: Term) => ({ itemId: term.itemId, date: term.date })
  const keep = (term: Term) => setHandled((keys) => [...keys, keyOf(term)])
  // An automatic item is entered on its day; only one ticked off here can be taken back
  const canUndo = (term: Term) => term.linked && (term.entryMode !== 'AUTO' || handled.includes(keyOf(term)))
  const payTerm = (term: Term) =>
    act(() => pay.mutateAsync(ref_(term)).then(() => keep(term)), `„${term.name}“ als bezahlt eingetragen.`, () =>
      void act(() => unpay.mutateAsync(ref_(term)), 'Abhaken rückgängig gemacht.'),
    )
  const unpayTerm = (term: Term) => act(() => unpay.mutateAsync(ref_(term)), 'Abhaken rückgängig gemacht.')
  const skipTerm = (term: Term) =>
    act(() => skip.mutateAsync(ref_(term)).then(() => keep(term)), `„${term.name}“ fällt diesen Monat weg.`, () =>
      void act(() => unskip.mutateAsync(ref_(term)), 'Wieder erwartet.'),
    )

  return (
    <section
      className={embedded ? 'expected embedded' : 'card expected'}
      aria-label={embedded ? undefined : 'Erwartet'}
      ref={ref}
      id={embedded ? undefined : 'erwartet'}
    >
      {!embedded && <h2>Erwartet bis {formatDate(to)}</h2>}
      {shown.length === 0 && <p className="hint">Nichts mehr offen in diesem Monat.</p>}
      <ul className="expected-list">
        {shown.map((term) => {
          const paid = !term.open
          const auto = term.entryMode === 'AUTO'
          return (
            <li key={keyOf(term)} className={`expected-row ${term.status.toLowerCase()}${paid ? ' handled' : ''}`}>
              {(canUndo(term) || (!auto && term.open)) && term.status !== 'SKIPPED' && (
                <button
                  type="button"
                  className={term.status === 'TRANSFERRED' ? 'tick transferred' : paid ? 'tick done' : 'tick'}
                  aria-label={paid ? `Abhaken von ${term.name} rückgängig machen` : `${term.name} abhaken`}
                  aria-pressed={paid}
                  disabled={busy}
                  onClick={() => void (paid ? unpayTerm(term) : payTerm(term))}
                >
                  {term.status === 'TRANSFERRED' ? <Icon name="transfer" size={14} /> : paid ? '✓' : ''}
                </button>
              )}
              <button type="button" className="expected-main" onClick={() => {
                  setError(null)
                  setChosen(term)
                }}>
                <span className="tx-description">{term.name}</span>
                <span className="tx-meta">
                  {term.status === 'SKIPPED'
                    ? 'fällt diesen Monat weg'
                    : term.status === 'TRANSFERRED'
                      ? transferredText(term)
                      : term.status === 'FULFILLED'
                        ? term.open
                          ? 'ausgeführt, Umbuchung fehlt noch'
                          : term.run === 'DONE'
                            ? 'ausgeführt'
                            : 'bezahlt'
                        : auto
                          ? `wird am ${formatDate(term.dueDate)} eingetragen`
                          : term.status === 'MISSED'
                            ? `Überfällig seit ${formatDayMonth(term.dueDate)}`
                            : `fällig am ${formatDate(term.dueDate)}`}
                </span>
              </button>
              <span className={term.amount > 0 ? 'tx-amount positive' : 'tx-amount'}>
                {formatSigned(term.bookedAmount ?? term.amount)}
              </span>
            </li>
          )
        })}
      </ul>
      {!chosen && <ErrorMessage>{error}</ErrorMessage>}

      {chosen && (
        <Dialog title={chosen.name} onClose={() => setChosen(null)}>
          <p className="hint">
            {formatEuro(Math.abs(chosen.bookedAmount ?? chosen.amount))} · fällig am {formatDate(chosen.dueDate)}
          </p>
          <ErrorMessage>{error}</ErrorMessage>
          <div className="term-choices">
            {chosen.linked ? (
              canUndo(chosen) && (
                <button type="button" disabled={busy} onClick={() => void unpayTerm(chosen)}>
                  Rückgängig: nicht bezahlt
                </button>
              )
            ) : chosen.status === 'SKIPPED' ? (
              <button type="button" disabled={busy} onClick={() => void act(() => unskip.mutateAsync(ref_(chosen)), 'Wieder erwartet.')}>
                Rückgängig: wieder erwarten
              </button>
            ) : (
              chosen.open && (
                <>
                  <button type="button" disabled={busy} onClick={() => void payTerm(chosen)}>
                    Ist bezahlt: als Buchung eintragen
                  </button>
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setOther(chosen)
                      setChosen(null)
                    }}
                  >
                    Anderer Betrag oder anderes Datum
                  </button>
                  {/* After the purchase the transfer is only missing, it cannot fall away */}
                  {chosen.run !== 'DONE' && (
                    <button type="button" className="secondary" disabled={busy} onClick={() => void skipTerm(chosen)}>
                      Diesen Monat fällt es weg
                    </button>
                  )}
                </>
              )
            )}
            {chosen.run !== null && (
              <a className="w-btn" style={{ justifyContent: 'center', textAlign: 'center' }} href={ROUTES.saving}>
                Sparen ansehen
              </a>
            )}
          </div>
        </Dialog>
      )}
      {other && (
        <BookingDialog
          categories={categories}
          entry={null}
          defaultDate={other.dueDate < todayIso() ? other.dueDate : todayIso()}
          term={{
            itemId: other.itemId,
            date: other.date,
            name: other.name,
            amount: other.amount,
            categoryId: other.categoryId,
            accountId: other.accountId,
            targetAccountId: other.targetAccountId,
          }}
          onClose={() => setOther(null)}
          onDone={(text) => {
            keep(other)
            setOther(null)
            setMessage({ text })
          }}
        />
      )}
      {message && (
        <div className="undo-line" role="status">
          <span>{message.text}</span>
          {message.undo && (
            <button
              type="button"
              className="link-button"
              disabled={busy}
              onClick={() => {
                const undo = message.undo
                setMessage(null)
                undo?.()
              }}
            >
              Rückgängig
            </button>
          )}
        </div>
      )}
      {message && !message.undo && <Toast message={message.text} onDone={() => setMessage(null)} />}
    </section>
  )
}
