import { useEffect, useState, type FormEvent } from 'react'
import { useCategories } from '../../api/categories'
import { errorText } from '../../api/client'
import {
  useAssets,
  useDistribution,
  useSaveRun,
  useSaveSplit,
  useSavingsFlow,
  useSavingsPlans,
  useUndoSkip,
  type DistributionPart,
  type PlanRun,
  type Pot,
  type SavingsPlan,
} from '../../api/wealth'
import { PlannedItemDialog } from '../../components/PlannedItemDialog'
import { formatUnits, parseDecimal } from '../../components/wealth/labels'
import { SavingsFlowChart } from '../../components/wealth/SavingsFlowChart'
import { SriBadge } from '../../components/wealth/SriBadge'
import { seriesColor } from '../../components/wealth/wealthHelpers'
import { Dialog } from '../../components/ui/Dialog'
import { ErrorMessage } from '../../components/ui/ErrorMessage'
import { Loading } from '../../components/ui/Loading'
import { ProgressBar } from '../../components/ui/ProgressBar'
import { PageHeader } from '../../components/ui/PageHeader'
import { Segmented } from '../../components/ui/Segmented'
import { currentMonth, formatAmount, formatDate, formatEuro, formatMonth, formatPercent } from '../../format'
import { ROUTES } from '../../router'

/** Section 28, R65: the savings plans with their split and the runs to confirm (F5), and the one-time investment. */
export function SavingsPlansPage() {
  const plans = useSavingsPlans()
  const flow = useSavingsFlow()
  const [splitting, setSplitting] = useState<SavingsPlan | null>(null)
  const [running, setRunning] = useState<{ plan: SavingsPlan; run: PlanRun } | null>(null)
  const [once, setOnce] = useState(false)
  const [creating, setCreating] = useState(false)
  const list = plans.data ?? []
  // One color per asset on the whole page, in the order the assets first appear
  const assetIds = [...new Set(list.flatMap((p) => p.split.map((s) => s.assetId)))]
  const colorOf = (assetId: number) => seriesColor(assetIds.indexOf(assetId))
  const due = list.flatMap((plan) => plan.runs.filter((r) => r.state === 'OPEN').map((run) => ({ plan, run })))

  return (
    <section className="w-cards">
      <PageHeader title="Sparpläne">
        <div className="w-head-actions">
          <button type="button" onClick={() => setOnce(true)}>
            Einmalanlage planen
          </button>
          <button type="button" className="primary" onClick={() => setCreating(true)}>
            + Sparplan
          </button>
        </div>
      </PageHeader>
      {plans.isPending && <Loading text="Lade Sparpläne …" />}
      {plans.error && <p className="error">{errorText(plans.error, 'Sparpläne konnten nicht geladen werden.')}</p>}
      {plans.data && list.length === 0 && (
        <div className="card empty">
          <p>Noch kein Sparplan.</p>
          <button type="button" className="primary" onClick={() => setCreating(true)}>
            + Sparplan
          </button>
        </div>
      )}
      {flow.data && flow.data.rate > 0 && (
        <section className="card">
          <div className="w-row">
            <h2>
              Sparen im Plan: <span className="num">{formatEuro(flow.data.rate)}</span> im Monat
            </h2>
            <a href={ROUTES.planning}>im Plan ändern</a>
          </div>
          <SavingsFlowChart flow={flow.data} colorOf={colorOf} />
        </section>
      )}
      {due.map(({ plan, run }) => (
        <section className="card w-row" key={`${plan.itemKey}-${run.date}`}>
          <span>
            <strong>
              {plan.name} am {formatDate(run.date)} ausgeführt?
            </strong>
            <br />
            <span className="hint">
              {formatEuro(run.shares.reduce((sum, s) => sum + s.amount, 0))} in {run.shares.map((s) => s.assetName).join(', ')}
            </span>
            {run.shortfall !== null && (
              <>
                <br />
                <span className="warning">Im Depot fehlen {formatEuro(run.shortfall)}</span>
              </>
            )}
          </span>
          <span className="dialog-buttons">
            <button type="button" className="primary" onClick={() => setRunning({ plan, run })}>
              Bestätigen
            </button>
          </span>
        </section>
      ))}
      {list.map((plan) => (
        <PlanCard key={plan.itemKey} plan={plan} colorOf={colorOf} onSplit={() => setSplitting(plan)} />
      ))}
      {flow.data && flow.data.potList.length > 0 && <PotsCard pots={flow.data.potList} total={flow.data.pots} />}
      {splitting && <SplitDialog plan={splitting} onClose={() => setSplitting(null)} />}
      {running && <RunDialog plan={running.plan} run={running.run} onClose={() => setRunning(null)} />}
      {once && <OnceDialog onClose={() => setOnce(false)} />}
      {creating && <NewPlanDialog onClose={() => setCreating(false)} />}
    </section>
  )
}

/** A savings plan is a saving item of the plan (R65); "+ Sparplan" opens the dialog of the plan for it. */
function NewPlanDialog({ onClose }: { onClose: () => void }) {
  const month = currentMonth()
  const categories = useCategories(month).data ?? []
  return (
    <PlannedItemDialog
      categories={categories}
      month={month}
      group="SAVING"
      item={null}
      preset={{ name: 'Sparplan', rhythm: 'MONTH:1' }}
      onClose={onClose}
      onDone={onClose}
    />
  )
}

const STATE_LABELS = { OPEN: 'zu bestätigen', DONE: 'ausgeführt', SKIPPED: 'ausgesetzt' } as const

const POT_KINDS = { RESERVE: 'Rücklage', GOAL: 'Sparziel' } as const

/** R51: the Spartöpfe of the budget with their monthly rate, balance today and goal (mockup "Sparpläne"). */
function PotsCard({ pots, total }: { pots: Pot[]; total: number }) {
  const shown = pots.filter((p) => p.monthly > 0)
  return (
    <section className="card">
      <div className="w-row">
        <span>
          <h2 style={{ margin: 0 }}>Spartöpfe</h2>
          <span className="hint">{formatEuro(total)} im Monat</span>
        </span>
        <a href={ROUTES.planning}>im Plan ändern</a>
      </div>
      {shown.length > 0 && (
        <div className="w-stackbar pots" role="img" aria-label="Aufteilung der Spartöpfe">
          {shown.map((p) => (
            <span
              key={p.key}
              title={`${p.name} · ${formatEuro(p.monthly)}`}
              style={{ flex: p.monthly }}
            >
              {p.name}
            </span>
          ))}
        </div>
      )}
      <div className="w-scroll">
        <table className="w-table">
          <thead>
            <tr>
              <th>Spartopf</th>
              <th className="r">im Monat</th>
              <th className="r">Stand heute</th>
              <th className="w-hide-phone">Ziel</th>
            </tr>
          </thead>
          <tbody>
            {pots.map((p) => (
              <tr key={p.key}>
                <td>
                  {p.name}
                  <br />
                  <span className="hint">{POT_KINDS[p.kind]}</span>
                </td>
                <td className="r num">{formatEuro(p.monthly)}</td>
                <td className="r num">{formatEuro(p.balance)}</td>
                <td className="w-hide-phone">
                  {p.goal !== null ? (
                    <>
                      <ProgressBar value={p.goal > 0 ? p.balance / p.goal : 0} save />
                      <span className="hint">
                        {formatPercent(Math.min(100, (p.balance / p.goal) * 100))} von {formatEuro(p.goal)}
                      </span>
                    </>
                  ) : (
                    <span className="hint">–</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  )
}

function PlanCard({ plan, colorOf, onSplit }: { plan: SavingsPlan; colorOf: (assetId: number) => string; onSplit: () => void }) {
  const runs = [...plan.runs].reverse().slice(0, 6)
  const undo = useUndoSkip()
  return (
    <section className="card">
      <div className="w-row">
        <span>
          <h2 style={{ margin: 0 }}>{plan.name}</h2>
          <span className="hint">
            {formatEuro(plan.rate)} vom {plan.accountName}
            {plan.depotName ? ` · in ${plan.depotName}` : ''}
            {plan.monthly !== plan.rate ? ` · ${formatEuro(plan.monthly)} im Monat` : ''}
          </span>
        </span>
        <button type="button" onClick={onSplit}>
          Sparplan ändern
        </button>
      </div>
      {plan.split.length === 0 ? (
        <p className="hint">Noch keine Anlage.</p>
      ) : (
        <>
          <div className="w-stackbar" role="img" aria-label={`Aufteilung ${plan.name}`}>
            {plan.split.map((s) => (
              <span key={s.assetId} style={{ flex: s.amount, background: colorOf(s.assetId), color: 'var(--on-primary)' }} title={s.assetName}>
                {s.assetName}
              </span>
            ))}
            {plan.open > 0 && (
              <span style={{ flex: plan.open, background: 'var(--surface-3)', color: 'var(--muted)' }}>offen</span>
            )}
          </div>
          <div className="w-scroll">
            <table className="w-table">
              <thead>
                <tr>
                  <th>Anlage</th>
                  <th className="w-hide-phone">Risiko</th>
                  <th className="r">im Monat</th>
                  <th className="r">Anteil</th>
                </tr>
              </thead>
              <tbody>
                {plan.split.map((s) => (
                  <tr key={s.assetId}>
                    <td>
                      <span className="w-pdot" style={{ background: colorOf(s.assetId) }} />
                      {s.assetName}
                    </td>
                    <td className="w-hide-phone">
                      <SriBadge sri={s.sri} />
                    </td>
                    <td className="r num">{formatEuro(s.amount)}</td>
                    <td className="r num">{formatPercent(plan.rate > 0 ? (s.amount / plan.rate) * 100 : 0)}</td>
                  </tr>
                ))}
                {plan.open > 0 && (
                  <tr>
                    <td className="hint">offen</td>
                    <td className="w-hide-phone" />
                    <td className="r num neg">{formatEuro(plan.open)}</td>
                    <td className="r num">{formatPercent(plan.rate > 0 ? (plan.open / plan.rate) * 100 : 0)}</td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </>
      )}
      <div className="w-row">
        <span className="hint">{plan.splitFrom ? `Gilt ab ${formatMonth(plan.splitFrom)}` : ''}</span>
        {runs.length > 0 && (
          <span className="w-chips" aria-label="Ausführungen">
            {runs.map((run) => (
              <span key={run.date} className={`w-badge${run.state === 'DONE' ? ' green' : run.state === 'OPEN' ? ' blue' : ''}`}>
                {formatMonth(run.month)}: {STATE_LABELS[run.state]}
                {run.state === 'SKIPPED' && (
                  <button
                    type="button"
                    className="link-button"
                    aria-label={`Ausgesetzt im ${formatMonth(run.month)} rückgängig machen`}
                    disabled={undo.isPending}
                    onClick={() => undo.mutate({ itemKey: plan.itemKey, date: run.date })}
                  >
                    Rückgängig
                  </button>
                )}
              </span>
            ))}
          </span>
        )}
      </div>
      <ErrorMessage>{undo.isError && errorText(undo.error, 'Das hat nicht geklappt.')}</ErrorMessage>
    </section>
  )
}

function SplitDialog({ plan, onClose }: { plan: SavingsPlan; onClose: () => void }) {
  const assets = useAssets().data ?? []
  const save = useSaveSplit()
  const [from, setFrom] = useState(currentMonth())
  const [rows, setRows] = useState<{ assetId: number; amount: string }[]>(() =>
    plan.split.map((s) => ({ assetId: s.assetId, amount: formatAmount(s.amount) })),
  )
  const [error, setError] = useState<string | null>(null)
  const sum = rows.reduce((total, row) => total + (parseDecimal(row.amount) ?? 0), 0)
  const rest = Math.round((plan.rate - sum) * 100) / 100
  const free = assets.filter((a) => !rows.some((r) => r.assetId === a.id))

  async function submit(event: FormEvent) {
    event.preventDefault()
    event.stopPropagation()
    // An unreadable amount must not take the asset out of the plan
    if (rows.some((r) => r.amount.trim() !== '' && parseDecimal(r.amount) === null)) {
      setError('Bitte Beträge wie 1.234,56 eingeben.')
      return
    }
    const shares = rows.map((r) => ({ assetId: r.assetId, amount: parseDecimal(r.amount) ?? 0 })).filter((s) => s.amount > 0)
    try {
      await save.mutateAsync({ itemKey: plan.itemKey, validFrom: from, shares })
      onClose()
    } catch (e) {
      setError(errorText(e, 'Der Sparplan konnte nicht gespeichert werden.'))
    }
  }

  return (
    <Dialog title="Sparplan ändern" onClose={onClose}>
      <form onSubmit={submit} className="booking-form" noValidate>
        <div className="w-row">
          <span>
            <strong>{plan.name}</strong>
            <br />
            <span className="hint">
              {formatEuro(plan.rate)} vom {plan.accountName} · <a href={ROUTES.planning}>im Plan ändern</a>
            </span>
          </span>
          <label className="field" style={{ minWidth: 150 }}>
            Gilt ab
            <input type="month" value={from} onChange={(e) => setFrom(e.target.value)} required />
          </label>
        </div>
        {rows.map((row, index) => {
          const asset = assets.find((a) => a.id === row.assetId)
          return (
            <div key={row.assetId} className="w-split-row">
              <span>
                {asset?.name ?? 'Anlage'} {asset && <SriBadge sri={asset.sri} />}
              </span>
              <input
                inputMode="decimal"
                aria-label={asset?.name ?? 'Betrag'}
                placeholder="0,00"
                value={row.amount}
                onChange={(e) => setRows(rows.map((r, i) => (i === index ? { ...r, amount: e.target.value } : r)))}
              />
              <button
                type="button"
                className="w-x"
                aria-label={`${asset?.name ?? 'Anlage'} entfernen`}
                onClick={() => setRows(rows.filter((_, i) => i !== index))}
              >
                ×
              </button>
            </div>
          )
        })}
        {free.length > 0 && (
          <select
            aria-label="Anlage hinzufügen"
            value=""
            onChange={(e) =>
              e.target.value !== '' &&
              setRows([...rows, { assetId: Number(e.target.value), amount: rest > 0 ? formatAmount(rest) : '' }])
            }
          >
            <option value="">+ Anlage hinzufügen</option>
            {free.map((a) => (
              <option key={a.id} value={a.id}>
                {a.name}
              </option>
            ))}
          </select>
        )}
        {assets.length === 0 && <p className="hint">Noch keine Anlage.</p>}
        <div className={rest < 0 ? 'w-effect out' : rest === 0 ? 'w-effect save' : 'w-effect neutral'} role="status">
          <b>
            {rest < 0
              ? `${formatEuro(-rest)} zu viel verteilt`
              : rest === 0
                ? 'Ganz verteilt'
                : `Offen: ${formatEuro(rest)}`}
          </b>
        </div>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending || rest < 0}>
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
  // R65: the units come from the statement; the estimate is only the hint next to the field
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
    <Dialog title={`${plan.name} am ${formatDate(run.date)}`} onClose={onClose}>
      <form onSubmit={submit} className="booking-form" noValidate>
        <span className="hint">Bezahlt aus dem Guthaben im Depot</span>
        {run.shortfall !== null && (
          <p className="warning">Im Depot fehlen {formatEuro(run.shortfall)}. Fehlt die Umbuchung ins Depot?</p>
        )}
        <table className="w-table">
          <thead>
            <tr>
              <th>Anlage</th>
              <th className="r">Betrag</th>
              <th className="r">Stück</th>
            </tr>
          </thead>
          <tbody>
            {run.shares.map((s) => (
              <tr key={s.assetId}>
                <td>
                  {s.assetName}
                  {s.aboutUnits !== null && (
                    <>
                      <br />
                      <span className="hint">ca. {formatUnits(s.aboutUnits)} im Tagesschnitt</span>
                    </>
                  )}
                </td>
                <td className="r num">{formatEuro(s.amount)}</td>
                <td className="r">
                  <input
                    inputMode="decimal"
                    aria-label={`Stück ${s.assetName}`}
                    style={{ width: 110, textAlign: 'right' }}
                    value={units[s.assetId] ?? ''}
                    onChange={(e) => setUnits({ ...units, [s.assetId]: e.target.value })}
                  />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div>
            <button type="button" onClick={() => void send('SKIPPED')} disabled={save.isPending}>
              Ausgesetzt
            </button>
          </div>
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending}>
              Käufe anlegen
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
  const { mutate, data: result, error, reset } = useDistribution()
  const [amount, setAmount] = useState('')
  const [rows, setRows] = useState<Record<number, { value: string; unit: Unit }>>({})
  const total = parseDecimal(amount)
  const list = Object.entries(rows)
    .map(([id, row]) => ({ id: Number(id), value: parseDecimal(row.value), unit: row.unit }))
    .filter((p): p is { id: number; value: number; unit: Unit } => p.value !== null && p.value > 0)
    .map((p) => ({ assetId: p.id, euro: p.unit === 'euro' ? p.value : null, percent: p.unit === 'percent' ? p.value : null }))
  const request = total !== null && total > 0 ? JSON.stringify({ amount: total, parts: list }) : null

  // The split is calculated by the backend (section 28.4) as soon as the amount or a row changes
  useEffect(() => {
    if (request === null) {
      reset()
      return
    }
    const timer = window.setTimeout(() => mutate(JSON.parse(request) as { amount: number; parts: DistributionPart[] }), 250)
    return () => window.clearTimeout(timer)
  }, [request, mutate, reset])

  const row = (id: number) => rows[id] ?? { value: '', unit: 'euro' as Unit }
  const share = (id: number) => result?.amounts.find((a) => a.assetId === id)

  return (
    <Dialog title="Einmalanlage planen" onClose={onClose}>
      <form onSubmit={(e) => e.preventDefault()} className="booking-form" noValidate>
        <label className="field">
          Betrag
          <input inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0,00" autoFocus />
        </label>
        {assets.length === 0 && <p className="hint">Noch keine Anlage.</p>}
        {assets.map((a) => {
          const r = row(a.id)
          const s = share(a.id)
          return (
            <div key={a.id} className="w-once-row">
              <span>
                <strong>{a.name}</strong> <SriBadge sri={a.sri} />
                {s && (
                  <>
                    <br />
                    <span className="hint">
                      {formatEuro(s.amount)}
                      {s.aboutUnits !== null ? ` · ca. ${formatUnits(s.aboutUnits)} Stück` : ''}
                    </span>
                  </>
                )}
              </span>
              <input
                inputMode="decimal"
                aria-label={a.name}
                placeholder={r.unit === 'euro' ? '0,00' : '0'}
                value={r.value}
                onChange={(e) => setRows({ ...rows, [a.id]: { ...r, value: e.target.value } })}
              />
              <Segmented
                label={`Einheit ${a.name}`}
                options={UNITS}
                value={r.unit}
                onChange={(unit) => setRows({ ...rows, [a.id]: { ...r, unit } })}
              />
            </div>
          )
        })}
        {result && (
          <div className={result.open > 0 ? 'w-effect neutral' : 'w-effect save'} role="status">
            <b>{result.open > 0 ? `Offen: ${formatEuro(result.open)}` : 'Ganz verteilt'}</b>
          </div>
        )}
        <div className="dialog-actions">
          <ErrorMessage>{error && errorText(error, 'Die Einmalanlage konnte nicht geplant werden.')}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" className="primary" onClick={onClose}>
              Fertig
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
