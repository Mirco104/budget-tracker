import { useState } from 'react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import {
  useAllocation,
  useSelectAllocation,
  useWealthHistory,
  type AllocationBy,
  type AllocationData,
  type HistoryPeriod,
  type HistoryPoint,
} from '../../api/wealth'
import { formatDate, formatEuro, formatPercent, formatSigned, formatWholeNumber } from '../../format'
import { TOOLTIP, valueAxis } from '../../pages/evaluation/chart'
import { Loading } from '../ui/Loading'
import { Segmented } from '../ui/Segmented'
import { Donut } from './Donut'

const VIEWS: { value: 'allocation' | 'history'; label: string }[] = [
  { value: 'allocation', label: 'Aufteilung' },
  { value: 'history', label: 'Verlauf' },
]

const GROUPINGS: { value: AllocationBy; label: string }[] = [
  { value: 'CLASS', label: 'Klasse' },
  { value: 'ASSET', label: 'Einzeln' },
  { value: 'RISK', label: 'Risiko' },
  { value: 'PLACE', label: 'Ort' },
]

const PERIODS: { value: HistoryPeriod; label: string }[] = [
  { value: 'M1', label: '1M' },
  { value: 'M6', label: '6M' },
  { value: 'YTD', label: 'YTD' },
  { value: 'Y1', label: '1J' },
  { value: 'Y3', label: '3J' },
  { value: 'MAX', label: 'Max' },
]

const LIMIT = 10

/** Section 28: the card Aufteilung | Verlauf of the overview with the selection that holds for both (R62 to R64). */
export function WealthChartCard() {
  const [view, setView] = useState<'allocation' | 'history'>('allocation')
  const [by, setBy] = useState<AllocationBy>('CLASS')
  const allocation = useAllocation(by)
  const data = allocation.data

  return (
    <div className="card wealth-chart-card">
      <Segmented label="Ansicht" options={VIEWS} value={view} onChange={setView} />
      {allocation.isPending && <Loading text="Lade Aufteilung …" />}
      {data && (view === 'allocation' ? <AllocationView data={data} /> : <HistoryView hasDebts={data.hasDebts} />)}
      {data && <Selection data={data} by={by} onBy={setBy} />}
    </div>
  )
}

function AllocationView({ data }: { data: AllocationData }) {
  const selected = data.groups.filter((g) => g.selected)
  return (
    <div className="allocation-view">
      <Donut label="Aufteilung der Auswahl" slices={selected.map((g) => ({ name: g.label, value: g.value }))} />
      <ul className="plain-list">
        {selected.slice(0, LIMIT).map((g, index) => (
          <li key={g.key}>
            <span className="legend-dot" style={{ background: `var(--alloc-${index + 1})` }} aria-hidden="true" />
            <span>{g.label}</span>
            <span className="cell-note">{formatPercent(g.share)}</span>
            <span className="number">{formatEuro(g.value)}</span>
          </li>
        ))}
        {selected.length > LIMIT && (
          <li>
            <span className="legend-dot" style={{ background: 'var(--alloc-11)' }} aria-hidden="true" />
            <span>Weitere {selected.length - LIMIT}</span>
          </li>
        )}
      </ul>
    </div>
  )
}

/** R63: green where the value lies above what was paid in, red below; the two lines meet at the crossings. */
function split(points: HistoryPoint[]) {
  return points.map((p, i) => {
    const up = p.value >= p.paidIn
    const prev = points[i - 1]
    const next = points[i + 1]
    const crossing = (prev && (prev.value >= prev.paidIn) !== up) || (next && (next.value >= next.paidIn) !== up)
    return {
      date: p.date,
      paidIn: p.paidIn,
      up: up || crossing ? p.value : null,
      down: !up || crossing ? p.value : null,
      value: p.value,
    }
  })
}

function HistoryView({ hasDebts }: { hasDebts: boolean }) {
  const [period, setPeriod] = useState<HistoryPeriod>('Y1')
  const [debts, setDebts] = useState(false)
  const history = useWealthHistory(period, hasDebts && debts)
  const data = history.data
  return (
    <div className="history-view">
      <Segmented label="Zeitraum" options={PERIODS} value={period} onChange={setPeriod} />
      {history.isPending && <Loading text="Lade Verlauf …" />}
      {data && (
        <>
          <p className="history-result">
            <span className={data.performance < 0 ? 'loss' : 'gain'}>{formatSigned(data.performance)}</span>
            {data.returnRate !== null && <span>{formatPercent(data.returnRate)}</span>}
            {data.perYear !== null && <span className="cell-note">{formatPercent(data.perYear)} pro Jahr</span>}
          </p>
          <div className="chart" role="img" aria-label="Verlauf der Auswahl">
            <ResponsiveContainer width="100%" height={240}>
              <LineChart data={split(data.points)} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
                <CartesianGrid strokeDasharray="3 3" vertical={false} />
                <XAxis dataKey="date" fontSize={12} tickFormatter={(d: string) => formatDate(d).slice(3)} minTickGap={24} />
                <YAxis
                  {...valueAxis(data.points.flatMap((p) => [p.value, p.paidIn]))}
                  tickFormatter={formatWholeNumber}
                  fontSize={12}
                  width={64}
                />
                <Tooltip
                  {...TOOLTIP}
                  formatter={(value) => formatEuro(Number(value))}
                  labelFormatter={(label) => formatDate(String(label))}
                />
                <Line dataKey="paidIn" name="eingezahlt" stroke="var(--muted)" strokeDasharray="6 3" strokeWidth={2} dot={false} isAnimationActive={false} />
                <Line dataKey="up" name="Wert" stroke="var(--saving)" strokeWidth={2} dot={false} connectNulls={false} isAnimationActive={false} />
                <Line dataKey="down" name="Wert" stroke="var(--danger)" strokeWidth={2} dot={false} connectNulls={false} isAnimationActive={false} legendType="none" />
              </LineChart>
            </ResponsiveContainer>
          </div>
        </>
      )}
      {hasDebts && (
        <label className="check">
          <input type="checkbox" checked={debts} onChange={(e) => setDebts(e.target.checked)} />
          Schulden abziehen
        </label>
      )}
    </div>
  )
}

/** R64: every item and every group can be unselected; templates Alles and Ohne Sachwerte. */
function Selection({ data, by, onBy }: { data: AllocationData; by: AllocationBy; onBy: (by: AllocationBy) => void }) {
  const select = useSelectAllocation()
  const [open, setOpen] = useState<string[]>([])
  const excluded = new Set(data.excluded)
  const realKeys = data.groups.flatMap((g) => g.items.map((i) => i.key)).filter((k) => k.startsWith('R:'))
  const withoutReal = realKeys.length > 0 && realKeys.every((k) => excluded.has(k)) && excluded.size === realKeys.length

  function save(next: Set<string>) {
    void select.mutateAsync([...next])
  }

  function toggle(keys: string[], on: boolean) {
    const next = new Set(excluded)
    keys.forEach((k) => (on ? next.delete(k) : next.add(k)))
    save(next)
  }

  return (
    <div className="selection">
      <div className="selection-head">
        <strong>Auswahl · gilt für Verlauf und Aufteilung</strong>
        <Segmented label="Gruppieren nach" options={GROUPINGS} value={by} onChange={onBy} />
      </div>
      <div className="chips">
        <button type="button" className="chip" aria-pressed={excluded.size === 0} onClick={() => save(new Set())}>
          Alles
        </button>
        {realKeys.length > 0 && (
          <button type="button" className="chip" aria-pressed={withoutReal} onClick={() => save(new Set(realKeys))}>
            Ohne Sachwerte
          </button>
        )}
      </div>
      <ul className="selection-list">
        {data.groups.map((g) => {
          const keys = g.items.map((i) => i.key)
          const all = g.items.every((i) => i.selected)
          const single = g.items.length === 1 && g.items[0].key === g.key
          return (
            <li key={g.key}>
              <div className="selection-row">
                <input
                  type="checkbox"
                  aria-label={g.label}
                  checked={g.selected}
                  ref={(el) => {
                    if (el) {
                      el.indeterminate = g.selected && !all
                    }
                  }}
                  onChange={(e) => toggle(keys, e.target.checked)}
                />
                {single ? (
                  <span>{g.label}</span>
                ) : (
                  <button
                    type="button"
                    className="link-button row-link"
                    aria-expanded={open.includes(g.key)}
                    onClick={() => setOpen(open.includes(g.key) ? open.filter((k) => k !== g.key) : [...open, g.key])}
                  >
                    {g.label} ({g.items.length})
                  </button>
                )}
                <span className="number">{formatEuro(g.value)}</span>
              </div>
              {open.includes(g.key) && !single && (
                <ul className="selection-items">
                  {g.items.map((i) => (
                    <li key={i.key} className="selection-row">
                      <input type="checkbox" aria-label={i.label} checked={i.selected} onChange={(e) => toggle([i.key], e.target.checked)} />
                      <span>{i.label}</span>
                      <span className="number">{formatEuro(i.value)}</span>
                    </li>
                  ))}
                </ul>
              )}
            </li>
          )
        })}
      </ul>
    </div>
  )
}
