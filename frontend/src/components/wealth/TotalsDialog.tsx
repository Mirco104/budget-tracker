import { useState } from 'react'
import { useSaveTotals, type DepotState } from '../../api/wealth'
import { formatAmount, todayIso, parseDecimal } from '../../format'
import { STATE_ACTIONS } from '../../wealthLevels'
import { StateDialog } from './StateDialog'
import { useOneAtATime } from './useOneAtATime'
import { useStateInput } from './useStateInput'

const keyOf = (depot: DepotState) => `${depot.accountId}.total`
const known = (depot: DepotState) => (depot.total === null ? '' : formatAmount(depot.total))

/** R75: one value per depot, assets and cash together. */
export function TotalsDialog({ onClose, onDone }: { onClose: () => void; onDone: (message: string) => void }) {
  const save = useSaveTotals()
  const input = useStateInput()
  const oneAtATime = useOneAtATime()
  const [date, setDate] = useState(todayIso())

  async function submit(depots: DepotState[]) {
    if (date === '') {
      input.setError('Bitte ein Datum wählen.')
      return
    }
    const totals: { accountId: number; total: number }[] = []
    for (const depot of depots) {
      // Another depot may not have existed on an earlier day; at least one value is needed
      if (depot.total === null && !input.touched(keyOf(depot)) && date < todayIso() && depots.some((d) => d.total !== null || input.touched(keyOf(d)))) {
        continue
      }
      const total = input.touched(keyOf(depot)) ? parseDecimal(input.text(keyOf(depot), '')) : depot.total
      if (total === null) {
        input.fail(keyOf(depot), `Bitte den Gesamtwert von ${depot.name} eintragen, z. B. 5.200,00.`)
        return
      }
      totals.push({ accountId: depot.accountId, total })
    }
    await oneAtATime(async () => {
      try {
        await save.mutateAsync({ date, depots: totals })
        onDone('Gesamtwert gespeichert.')
      } catch (e) {
        input.refuse(e, 'Der Gesamtwert konnte nicht gespeichert werden.', (i) => {
          const depot = depots.find((d) => d.accountId === totals[i].accountId)
          return { key: `${totals[i].accountId}.total`, names: depot ? [depot.name] : [] }
        })
      }
    })
  }

  return (
    <StateDialog
      title={STATE_ACTIONS.TOTAL}
      input={input}
      date={{ value: date, onChange: setDate }}
      submitLabel="Speichern"
      busy={save.isPending}
      onSubmit={(depots) => void submit(depots)}
      onClose={onClose}
      depot={(depot) => (
        <label className="field w-state-cash">
          Gesamtwert mit Guthaben
          <input inputMode="decimal" placeholder="0,00" aria-label={`Gesamtwert mit Guthaben ${depot.name}`} {...input.field(keyOf(depot), known(depot))} />
        </label>
      )}
    />
  )
}
