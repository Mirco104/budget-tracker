import type { FormEvent, ReactNode } from 'react'
import { errorText } from '../../api/client'
import { useDepotStates, type DepotState } from '../../api/wealth'
import { todayIso } from '../../format'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { Loading } from '../ui/Loading'
import { NoDepot } from './AddWealthDialog'
import type { StateInput } from './useStateInput'

/**
 * R74, R75, R77: the frame of the dialogs that take the state of every depot: one block per depot, filled in with the
 * state of the chosen day, saved all or nothing.
 */
export function StateDialog({ title, accountId, input, date, submitLabel, busy, depot, children, onSubmit, onClose }: {
  title: string
  /** Only this depot; without it all of them. */
  accountId?: number
  input: StateInput
  /** "Stand vom"; without it the state is the one of today. */
  date?: { value: string; onChange: (date: string) => void }
  submitLabel: string
  busy: boolean
  depot: (state: DepotState, all: DepotState[]) => ReactNode
  children?: ReactNode
  onSubmit: (depots: DepotState[]) => void
  onClose: () => void
}) {
  const states = useDepotStates(date ? date.value || todayIso() : null)
  const depots = states.data?.depots.filter((d) => accountId === undefined || d.accountId === accountId)

  function submit(event: FormEvent) {
    event.preventDefault()
    if (depots) {
      onSubmit(depots)
    }
  }

  return (
    <Dialog title={title} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={submit}>
        {states.isPending && <Loading text="Lade Depots …" />}
        {states.error && !depots && <p className="error">{errorText(states.error, 'Die Depots konnten nicht geladen werden.')}</p>}
        {date && (
          <label className="field w-state-date">
            Stand vom
            <input type="date" value={date.value} max={todayIso()} onChange={(e) => date.onChange(e.target.value)} />
          </label>
        )}
        {depots?.length === 0 && <NoDepot />}
        {depots?.map((state) => (
          <section key={state.accountId} className="w-state" aria-label={state.name}>
            <h3>{state.name}</h3>
            {depot(state, depots)}
          </section>
        ))}
        {children}
        <div className="dialog-actions">
          <ErrorMessage>{input.error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={busy || !depots || states.isFetching}>
              {submitLabel}
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
