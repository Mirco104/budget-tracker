import { useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import {
  useAssets,
  useDistribution,
  useSaveRun,
  useSaveSplit,
  useSavingsPlans,
  type DistributionResult,
  type PlanRun,
  type SavingsPlan,
} from '../../api/wealth'
import { formatUnits, parseDecimal } from '../../components/wealth/labels'
import { SriBadge } from '../../components/wealth/SriBadge'
import { Dialog } from '../../components/ui/Dialog'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { Segmented } from '../../components/ui/Segmented'
import { currentMonth, formatDate, formatEuro, formatMonth } from '../../format'
import { ROUTES } from '../../router'

/** Section 28, R65: the savings plans with their split and the runs to confirm (F5), and the one-time investment. */
export function SavingsPlansPage() {
  const plans = useSavingsPlans()
  const [splitting, setSplitting] = useState<SavingsPlan | null>(null)
  const [running, setRunning] = useState<{ plan: SavingsPlan; run: PlanRun } | null>(null)
  const [once, setOnce] = useState(false)

  return (
    <section>
      <PageHeader title="Sparpläne">
        <button type="button" onClick={() => setOnce(true)}>
          Einmalanlage planen
        </button>
      </PageHeader>
      {plans.isPending && <Loading text="Lade Sparpläne …" />}
      {plans.error && <p className="error">{errorText(plans.error, 'Sparpläne konnten nicht geladen werden.')}</p>}
      {plans.data && plans.data.length === 0 && (
        <div className="card empty">
          <p>Noch kein Sparposten.</p>
          <a href={ROUTES.planning}>Zur Planung →</a>
        </div>
      )}
      {plans.data?.map((plan) => (
        <PlanCard
          key={plan.itemKey}
          plan={plan}
          onSplit={() => setSplitting(plan)}
          onRun={(run) => setRunning({ plan, run })}
        />
      ))}
      {splitting && <SplitDialog plan={splitting} onClose={() => setSplitting(null)} />}
      {running && <RunDialog plan={running.plan} run={running.run} onClose={() => setRunning(null)} />}
      {once && <OnceDialog onClose={() => setOnce(false)} />}
    </section>
  )
}

const STATE_LABELS = { OPEN: 'offen', DONE: 'ausgeführt', SKIPPED: 'ausgesetzt' } as const

function PlanCard({ plan, onSplit, onRun }: { plan: SavingsPlan; onSplit: () => void; onRun: (run: PlanRun) => void }) {
  const due = plan.runs.filter((r) => r.state === 'OPEN')
  return (
    <div className="card savings-plan">
      <div className="depot-head">
        <h2>{plan.name}</h2>
        <span className="cell-note">
          {plan.accountName} · {formatEuro(plan.rate)}
        </span>
        <button type="button" onClick={onSplit}>
          Aufteilung
        </button>
      </div>
      {plan.split.length === 0 ? (
        <p className="hint">Noch keine Aufteilung.</p>
      ) : (
        <ul className="plain-list">
          {plan.split.map((s) => (
            <li key={s.assetId}>
              <SriBadge sri={s.sri} />
              <span>{s.assetName}</span>
              <span className="number">{formatEuro(s.amount)}</span>
            </li>
          ))}
          {plan.open > 0 && (
            <li>
              <span />
              <span className="cell-note">offen</span>
              <span className="number">{formatEuro(plan.open)}</span>
            </li>
          )}
        </ul>
      )}
      {plan.runs.length > 0 && (
        <ul className="plain-list runs">
          {plan.runs.map((run) => (
            <li key={run.month}>
              <span>{formatMonth(run.month)}</span>
              <span className={`cell-note run-${run.state.toLowerCase()}`}>{STATE_LABELS[run.state]}</span>
              {run.state === 'OPEN' ? (
                <button type="button" className={due[0] === run ? 'primary' : 'secondary'} onClick={() => onRun(run)}>
                  Ausgeführt?
                </button>
              ) : (
                <span />
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

function SplitDialog({ plan, onClose }: { plan: SavingsPlan; onClose: () => void }) {
  const assets = useAssets().data ?? []
  const save = useSaveSplit()
  const [from, setFrom] = useState(currentMonth())
  const [amounts, setAmounts] = useState<Record<number, string>>(() =>
    Object.fromEntries(plan.split.map((s) => [s.assetId, String(s.amount).replace('.', ',')])),
  )
  const [error, setError] = useState<string | null>(null)
  const sum = Object.values(amounts).reduce((total, text) => total + (parseDecimal(text) ?? 0), 0)

  async function submit(event: FormEvent) {
    event.preventDefault()
    event.stopPropagation()
    const shares = Object.entries(amounts)
      .map(([id, text]) => ({ assetId: Number(id), amount: parseDecimal(text) ?? 0 }))
      .filter((s) => s.amount > 0)
    try {
      await save.mutateAsync({ itemKey: plan.itemKey, validFrom: from, shares })
      onClose()
    } catch (e) {
      setError(errorText(e, 'Die Aufteilung konnte nicht gespeichert werden.'))
    }
  }

  return (
    <Dialog title={`Aufteilung ${plan.name}`} onClose={onClose}>
      <form onSubmit={submit} className="booking-form" noValidate>
        <label className="field">
          Gilt ab
          <input type="month" value={from} onChange={(e) => setFrom(e.target.value)} required />
        </label>
        {assets.length === 0 && <p className="hint">Noch keine Anlage.</p>}
        {assets.map((a) => (
          <label key={a.id} className="split-row">
            <span>
              <SriBadge sri={a.sri} /> {a.name}
            </span>
            <input
              inputMode="decimal"
              aria-label={a.name}
              placeholder="0,00"
              value={amounts[a.id] ?? ''}
              onChange={(e) => setAmounts({ ...amounts, [a.id]: e.target.value })}
            />
          </label>
        ))}
        <p className={sum > plan.rate ? 'error' : 'cell-note'}>
          {formatEuro(sum)} von {formatEuro(plan.rate)}
          {sum < plan.rate && ` · offen ${formatEuro(plan.rate - sum)}`}
        </p>
        {error && <p className="error">{error}</p>}
        <div className="dialog-actions">
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending || sum > plan.rate}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

function RunDialog({ plan, run, onClose }: { plan: SavingsPlan; run: PlanRun; onClose: () => void }) {
  const save = useSaveRun()
  const [units, setUnits] = useState<Record<number, string>>({})
  const [error, setError] = useState<string | null>(null)

  async function send(state: 'DONE' | 'SKIPPED') {
    const buys = run.shares.map((s) => ({ assetId: s.assetId, units: parseDecimal(units[s.assetId] ?? '') ?? 0 }))
    if (state === 'DONE' && buys.some((b) => b.units <= 0)) {
      setError('Bitte für jede Anlage die Stück eintragen.')
      return
    }
    try {
      await save.mutateAsync({ itemKey: plan.itemKey, month: run.month, state, buys: state === 'DONE' ? buys : [] })
      onClose()
    } catch (e) {
      setError(errorText(e, 'Die Ausführung konnte nicht gespeichert werden.'))
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    event.stopPropagation()
    void send('DONE')
  }

  return (
    <Dialog title={`${plan.name} · ${formatMonth(run.month)}`} onClose={onClose}>
      <form onSubmit={submit} className="booking-form" noValidate>
        <p className="cell-note">{formatDate(run.date)}</p>
        {run.shares.map((s) => (
          <label key={s.assetId} className="split-row">
            <span>
              {s.assetName} · {formatEuro(s.amount)}
            </span>
            <input
              inputMode="decimal"
              aria-label={`Stück ${s.assetName}`}
              placeholder={s.aboutUnits !== null ? `ca. ${formatUnits(s.aboutUnits)}` : 'Stück'}
              value={units[s.assetId] ?? ''}
              onChange={(e) => setUnits({ ...units, [s.assetId]: e.target.value })}
            />
          </label>
        ))}
        {error && <p className="error">{error}</p>}
        <div className="dialog-actions">
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={() => void send('SKIPPED')} disabled={save.isPending}>
              Ausgesetzt
            </button>
            <button type="submit" className="primary" disabled={save.isPending}>
              Ausgeführt
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

type Unit = 'euro' | 'percent'

const UNITS: { value: Unit; label: string }[] = [
  { value: 'euro', label: '€' },
  { value: 'percent', label: '%' },
]

export function OnceDialog({ onClose }: { onClose: () => void }) {
  const assets = useAssets().data ?? []
  const distribute = useDistribution()
  const [amount, setAmount] = useState('')
  const [unit, setUnit] = useState<Unit>('percent')
  const [parts, setParts] = useState<Record<number, string>>({})
  const [result, setResult] = useState<DistributionResult | null>(null)
  const [error, setError] = useState<string | null>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    event.stopPropagation()
    const total = parseDecimal(amount)
    if (total === null || total <= 0) {
      setError('Bitte einen Betrag eintragen.')
      return
    }
    const list = Object.entries(parts)
      .map(([id, text]) => ({ id: Number(id), value: parseDecimal(text) }))
      .filter((p): p is { id: number; value: number } => p.value !== null && p.value > 0)
      .map((p) => ({ assetId: p.id, euro: unit === 'euro' ? p.value : null, percent: unit === 'percent' ? p.value : null }))
    try {
      setResult(await distribute.mutateAsync({ amount: total, parts: list }))
      setError(null)
    } catch (e) {
      setResult(null)
      setError(errorText(e, 'Die Einmalanlage konnte nicht geplant werden.'))
    }
  }

  return (
    <Dialog title="Einmalanlage planen" onClose={onClose}>
      <form onSubmit={submit} className="booking-form" noValidate>
        <label className="field">
          Betrag
          <input inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0,00" />
        </label>
        <Segmented label="Aufteilen in" options={UNITS} value={unit} onChange={setUnit} />
        {assets.map((a) => (
          <label key={a.id} className="split-row">
            <span>
              <SriBadge sri={a.sri} /> {a.name}
            </span>
            <input
              inputMode="decimal"
              aria-label={a.name}
              placeholder={unit === 'euro' ? '0,00' : '0 %'}
              value={parts[a.id] ?? ''}
              onChange={(e) => setParts({ ...parts, [a.id]: e.target.value })}
            />
          </label>
        ))}
        {result && (
          <ul className="plain-list">
            {result.amounts.map((s) => (
              <li key={s.assetId}>
                <span>{s.assetName}</span>
                <span className="cell-note">{s.aboutUnits !== null ? `ca. ${formatUnits(s.aboutUnits)} Stück` : ''}</span>
                <span className="number">{formatEuro(s.amount)}</span>
              </li>
            ))}
            {result.open > 0 && (
              <li>
                <span>offen</span>
                <span />
                <span className="number">{formatEuro(result.open)}</span>
              </li>
            )}
          </ul>
        )}
        {error && <p className="error">{error}</p>}
        <div className="dialog-actions">
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Schließen
            </button>
            <button type="submit" className="primary" disabled={distribute.isPending}>
              Berechnen
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
