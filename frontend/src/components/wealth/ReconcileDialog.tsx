import { useState } from 'react'
import { useReconcileHoldings, type DepotState, type ReconcileInput } from '../../api/wealth'
import { formatAmount, formatEuro, formatSigned, parseAmountInput, parseDecimal } from '../../format'
import { STATE_ACTIONS } from '../../wealthLevels'
import { formatDeviation, formatUnits, toInput } from './labels'
import { StateDialog } from './StateDialog'
import { TradeDialog } from './TradeDialog'
import { useOneAtATime } from './useOneAtATime'
import { useStateInput } from './useStateInput'

/** R77: the real units and cash next to what is recorded; only what deviates is saved. */
export function ReconcileDialog({ onClose, onDone }: { onClose: () => void; onDone: (message: string) => void }) {
  const save = useReconcileHoldings()
  const input = useStateInput()
  const oneAtATime = useOneAtATime()
  const [trading, setTrading] = useState(false)

  const cashKey = (depot: DepotState) => `${depot.accountId}.cash`
  const unitsKey = (depot: DepotState, assetId: number) => `${depot.accountId}.${assetId}.units`

  async function submit(states: DepotState[]) {
    const depots: ReconcileInput['depots'] = []
    for (const depot of states) {
      const cash = parseAmountInput(input.text(cashKey(depot), formatAmount(depot.cash)))
      if (cash === null) {
        input.fail(cashKey(depot), `Bitte das Guthaben von ${depot.name} eintragen, z. B. 120,00.`)
        return
      }
      const holdings: { assetId: number; units: number }[] = []
      for (const h of depot.holdings) {
        const key = unitsKey(depot, h.assetId)
        const units = input.touched(key) ? parseDecimal(input.text(key, '')) : h.units
        if (units === null) {
          input.fail(unitsKey(depot, h.assetId), `Bitte die Stück von ${h.name} in ${depot.name} eintragen, z. B. 12,5.`)
          return
        }
        holdings.push({ assetId: h.assetId, units })
      }
      depots.push({ accountId: depot.accountId, cash, holdings })
    }
    await oneAtATime(async () => {
      try {
        await save.mutateAsync({ depots })
        onDone('Bestand übernommen.')
      } catch (e) {
        // The request has every depot and asset in the order of the dialog
        input.refuse(e, 'Der Bestand konnte nicht gespeichert werden.', (i, j) => {
          const holding = states[i].holdings.at(j)
          return j < 0 || !holding
            ? { key: cashKey(states[i]), names: [states[i].name] }
            : { key: unitsKey(states[i], holding.assetId), names: [states[i].name, holding.name] }
        })
      }
    })
  }

  return (
    <StateDialog
      title={STATE_ACTIONS.TRADES}
      input={input}
      submitLabel="Bestand übernehmen"
      busy={save.isPending}
      onSubmit={(depots) => void submit(depots)}
      onClose={onClose}
      depot={(depot) => {
        const cash = parseAmountInput(input.text(cashKey(depot), formatAmount(depot.cash)))
        const cashDeviation = cash === null ? 0 : Math.round((cash - depot.cash) * 100) / 100
        return (
          <>
            <Line name="Guthaben" recorded={formatEuro(depot.cash)} deviation={cashDeviation === 0 ? null : formatSigned(cashDeviation)}>
              <input inputMode="decimal" aria-label={`Guthaben ${depot.name}`} {...input.field(cashKey(depot), formatAmount(depot.cash))} />
            </Line>
            {depot.holdings.map((h) => (
              <Line
                key={h.assetId}
                name={h.name}
                recorded={`${formatUnits(h.units)} Stück`}
                deviation={formatDeviation(parseDecimal(input.text(unitsKey(depot, h.assetId), toInput(h.units))), h.units)}
              >
                <input inputMode="decimal" aria-label={`Stück ${h.name}`} {...input.field(unitsKey(depot, h.assetId), toInput(h.units))} />
              </Line>
            ))}
          </>
        )
      }}
    >
      <div>
        <button type="button" className="link-button" onClick={() => setTrading(true)}>
          Fehlenden Kauf nachtragen
        </button>
      </div>
      {trading && <TradeDialog onClose={() => setTrading(false)} />}
    </StateDialog>
  )
}

function Line({ name, recorded, deviation, children }: {
  name: string
  recorded: string
  deviation: string | null
  children: React.ReactNode
}) {
  return (
    <div className="w-state-line">
      <span>
        <strong>{name}</strong>
        <span className="hint">
          erfasst: {recorded} {deviation !== null && <b className="neg">{deviation}</b>}
        </span>
      </span>
      {children}
    </div>
  )
}
