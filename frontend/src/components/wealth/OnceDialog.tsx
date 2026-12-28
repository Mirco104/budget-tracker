import { useEffect, useState, type FormEvent } from 'react'
import { parseDecimal } from '../../format'
import { useBankAccounts } from '../../api/bankAccounts'
import { errorText } from '../../api/client'
import { useBuyDistribution, useDistribution, type DistributionPart } from '../../api/wealth'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { NoDepot } from './AddWealthDialog'
import { OnceEvaluation } from './OnceEvaluation'
import { boughtMessage, buyLabel } from './savingLabels'
import { SplitEditor } from './SplitEditor'
import { readUnits } from './readUnits'
import { UnitsTable } from './UnitsTable'
import { useOneAtATime } from './useOneAtATime'
import { useSplit } from './useSplit'

/**
 * R82: "Einmalanlage planen" with amount, depot and split next to its evaluation, then the units of each purchase. Both
 * steps are one dialog, so going back or an error keeps every input.
 */
export function OnceDialog({ onClose, onDone }: { onClose: () => void; onDone: (message: string) => void }) {
  const depots = (useBankAccounts().data ?? []).filter((a) => a.role === 'DEPOT' && !a.archived)
  const split = useSplit([])
  const buy = useBuyDistribution()
  const oneAtATime = useOneAtATime()
  const { mutate, data: estimate } = useDistribution()
  const [amount, setAmount] = useState('')
  const [depotId, setDepotId] = useState('')
  const [buys, setBuys] = useState<{ assetId: number; amount: number }[] | null>(null)
  const [units, setUnits] = useState<Record<number, string>>({})
  const [error, setError] = useState<string | null>(null)

  const total = parseDecimal(amount)
  const depot = depotId !== '' ? depotId : depots.length === 1 ? String(depots[0].id) : ''
  const depotName = depots.find((d) => String(d.id) === depot)?.name ?? null

  // The backend knows the prices and says about how many units an amount is (section 28.4)
  const parts = split.rows
    .map((r) => ({ assetId: r.assetId, euro: parseDecimal(r.amount), percent: null }))
    .filter((p) => p.euro !== null && p.euro > 0)
  const request =
    total !== null && total > 0 && parts.length > 0 && (split.rest(total) ?? -1) >= 0 ? JSON.stringify({ amount: total, parts }) : null
  useEffect(() => {
    if (request === null) {
      return
    }
    const timer = window.setTimeout(() => mutate(JSON.parse(request) as { amount: number; parts: DistributionPart[] }), 250)
    return () => window.clearTimeout(timer)
  }, [request, mutate])
  const nameOf = (assetId: number) => split.assets.find((a) => a.id === assetId)?.name ?? 'Anlage'
  const about = (assetId: number) => {
    const typed = parts.find((p) => p.assetId === assetId)?.euro
    // While typing the last answer belongs to another amount
    const known = estimate?.amounts.find((a) => a.assetId === assetId && a.amount === typed)
    return known?.aboutUnits ?? null
  }

  function next(event: FormEvent) {
    event.preventDefault()
    if (total === null || total <= 0) {
      setError('Bitte einen Betrag wie 1.000,00 eingeben.')
      return
    }
    if (depot === '') {
      setError('Bitte ein Depot wählen.')
      return
    }
    const checked = split.check(total)
    if ('error' in checked) {
      setError(checked.error)
      return
    }
    if (checked.shares.length === 0) {
      setError('Bitte den Betrag auf mindestens eine Anlage verteilen.')
      return
    }
    setError(null)
    setBuys(checked.shares)
  }

  async function submit(event: FormEvent, list: { assetId: number; amount: number }[]) {
    event.preventDefault()
    const read = readUnits(list.map((b) => ({ ...b, assetName: nameOf(b.assetId) })), units)
    if ('error' in read) {
      setError(read.error)
      return
    }
    const input = list.map((b, i) => ({ ...b, units: read.units[i] }))
    await oneAtATime(async () => {
      try {
        await buy.mutateAsync({ depotAccountId: Number(depot), buys: input })
        onDone(boughtMessage(input.length))
      } catch (e) {
        setError(errorText(e, 'Die Käufe konnten nicht gespeichert werden.'))
      }
    })
  }

  if (buys !== null) {
    return (
      <Dialog key="units" title="Einmalanlage eintragen" onClose={onClose}>
        <form onSubmit={(e) => void submit(e, buys)} className="booking-form" noValidate>
          <span className="hint">Aus der Abrechnung · bezahlt aus {depotName}</span>
          <UnitsTable
            lines={buys.map((b) => ({
              ...b,
              assetName: nameOf(b.assetId),
              aboutUnits: about(b.assetId),
            }))}
            units={units}
            onChange={setUnits}
          />
          <div className="dialog-actions">
            <ErrorMessage>{error}</ErrorMessage>
            <button
              type="button"
              onClick={() => {
                setError(null)
                setBuys(null)
              }}
            >
              Zurück
            </button>
            <div className="dialog-buttons">
              <button type="button" onClick={onClose}>
                Abbrechen
              </button>
              <button type="submit" className="primary" disabled={buy.isPending}>
                {buyLabel(buys.length)}
              </button>
            </div>
          </div>
        </form>
      </Dialog>
    )
  }

  return (
    <Dialog key="plan" title="Einmalanlage planen" onClose={onClose} wide>
      <form onSubmit={next} className="booking-form" noValidate>
        <div className="w-once">
          <div className="w-once-in">
            <label className="field">
              Betrag
              <span className="unit-input">
                <input inputMode="decimal" aria-label="Betrag" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0,00" />
                <span className="unit">€</span>
              </span>
            </label>
            {depots.length === 0 ? (
              <NoDepot />
            ) : (
              <label className="field">
                Aus Depot
                <select value={depot} onChange={(e) => setDepotId(e.target.value)}>
                  {depot === '' && <option value="">Bitte wählen</option>}
                  {depots.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.name}
                    </option>
                  ))}
                </select>
              </label>
            )}
            <SplitEditor split={split} total={total} about={about} onAdded={() => setError(null)} />
          </div>
          <OnceEvaluation split={split} total={total} />
        </div>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary">
              Weiter zum Kauf
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
