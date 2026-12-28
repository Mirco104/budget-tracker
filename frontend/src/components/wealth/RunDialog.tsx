import { useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import { useSaveRun, type PlanRun, type SavingsPlan } from '../../api/wealth'
import { formatDate, formatEuro } from '../../format'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { parseDecimal } from './labels'
import { UnitsTable } from './UnitsTable'
import { useOneAtATime } from './useOneAtATime'
import { boughtMessage, buyLabel } from './savingLabels'

/** R79: "Kauf bestätigen" of one term with the units of the statement. */
export function RunDialog({ plan, run, onClose, onDone }: {
  plan: SavingsPlan
  run: PlanRun
  onClose: () => void
  onDone: (message: string) => void
}) {
  const save = useSaveRun()
  const oneAtATime = useOneAtATime()
  const [units, setUnits] = useState<Record<number, string>>({})
  const [error, setError] = useState<string | null>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    const buys = run.shares.map((s) => ({ assetId: s.assetId, units: parseDecimal(units[s.assetId] ?? '') ?? 0 }))
    if (buys.some((b) => b.units <= 0)) {
      setError('Bitte für jede Anlage die Stück eintragen.')
      return
    }
    await oneAtATime(async () => {
      try {
        await save.mutateAsync({ itemKey: plan.itemKey, date: run.date, state: 'DONE', buys })
        onDone(boughtMessage(buys.length))
      } catch (e) {
        setError(errorText(e, 'Der Kauf konnte nicht gespeichert werden.'))
      }
    })
  }

  return (
    <Dialog title={`${plan.name} vom ${formatDate(run.date)}`} onClose={onClose}>
      <form onSubmit={(e) => void submit(e)} className="booking-form" noValidate>
        <span className="hint">Aus der Abrechnung · bezahlt aus {run.depotName ?? 'dem Guthaben im Depot'}</span>
        {run.shortfall !== null && (
          <p className="warning">Im Depot fehlen {formatEuro(run.shortfall)}. Fehlt die Umbuchung ins Depot?</p>
        )}
        <UnitsTable lines={run.shares} units={units} onChange={setUnits} />
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending}>
              {buyLabel(run.shares.length)}
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
