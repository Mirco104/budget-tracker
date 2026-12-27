import { useState } from 'react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import {
  useAllocation,
  useSelectAllocation,
  useWealthHistory,
  type AllocationBy,
  type AllocationData,
  type AllocationGroup,
  type HistoryPeriod,
  type HistoryPoint,
} from '../../api/wealth'
import { formatDate, formatEuro, formatEuroWhole, formatMonthShort, formatPercent, formatSignedPercent, formatSigned, formatWholeNumber } from '../../format'
import { TOOLTIP, valueAxis } from '../../pages/evaluation/chart'
import { Dialog } from '../ui/Dialog'
import { Loading } from '../ui/Loading'
import { Segmented } from '../ui/Segmented'
import { Ring, WealthIcon } from './WealthUi'
import { limitSlices, monthTicks, seriesColor, toneClass } from './wealthHelpers'

type View = 'allocation' | 'history'

const VIEWS: { value: View; label: string }[] = [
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

/** As in the mockup: a class keeps its color, a risk class the color of its level, else the series colors. */
const CLASS_COLORS: Record<string, string> = {
  'C:ETF': 'var(--alloc-1)',
  'C:STOCK': 'var(--alloc-5)',
  'C:BOND': 'var(--alloc-2)',
  'C:CRYPTO': 'var(--alloc-4)',
  'C:FUND': 'var(--alloc-8)',
  'C:COMMODITY': 'var(--alloc-7)',
  K: 'var(--alloc-10)',
  'I:PROPERTY': 'var(--alloc-3)',
  'I:VEHICLE': 'var(--alloc-7)',
  'I:OTHER': 'var(--alloc-9)',
}

function groupColor(group: AllocationGroup, index: number): string {
  if (group.key.startsWith('S:')) {
    return `var(--sri-${group.key.slice(2)})`
  }
  return CLASS_COLORS[group.key] ?? seriesColor(index)
}

/** R86: accounts with 0 € or less and sold assets; they count in the history. */
const WITHOUT_VALUE = 'Heute ohne Wert'

/** Every key of the selection list. */
function selectionKeys(data: AllocationData): string[] {
  return [...new Set([...data.groups.flatMap((g) => g.items.map((i) => i.key)), ...data.withoutValue.map((w) => w.key)])]
}

const fullValue = (g: AllocationGroup) => g.items.reduce((sum, i) => sum + i.value, 0)

/** Section 28 (R62 to R64): the card Aufteilung | Verlauf of the overview with the selection that holds for both. */
export function WealthChartCard({ onEdit }: { onEdit: (key: string) => void }) {
  const [view, setView] = useState<View>('allocation')
  const [by, setBy] = useState<AllocationBy>('CLASS')
  const [period, setPeriod] = useState<HistoryPeriod>('Y1')
  const [debts, setDebts] = useState(false)
  const [explain, setExplain] = useState(false)
  const allocation = useAllocation(by)
  const data = allocation.data
  const hasDebts = data?.hasDebts ?? false
  const history = useWealthHistory(period, hasDebts && debts)
  const groups = data ? [...data.groups].sort((a, b) => fullValue(b) - fullValue(a)) : []
  const slices = limitSlices(
    groups.filter((g) => g.selected).map((g) => ({ label: g.label, value: g.value, color: groupColor(g, groups.indexOf(g)) })),
    by === 'ASSET' ? 'Positionen' : 'Gruppen',
    LIMIT,
  )
  const keys = data ? selectionKeys(data) : []
  const excluded = keys.filter((k) => data?.excluded.includes(k)).length
  const nothing = data !== undefined && excluded === keys.length
  const h = history.data

  return (
    <section className="card w-combo">
      <div>
        <div className="w-row">
          <Segmented label="Ansicht" options={VIEWS} value={view} onChange={setView} />
          {view === 'history' && <Segmented label="Zeitraum" options={PERIODS} value={period} onChange={setPeriod} />}
        </div>
        <div className="w-row" style={{ margin: '10px 0 4px' }}>
          <span />
          <div className="num" style={{ textAlign: 'right', whiteSpace: 'normal' }}>
            {view === 'allocation' && data && !nothing && (
              <>
                <strong>{formatEuroWhole(data.total)}</strong>{' '}
                <span className="hint">ausgewählt · {slices.length === 1 ? '1 Gruppe' : `${slices.length} Gruppen`}</span>
              </>
            )}
            {view === 'history' && h && !nothing && (
              <>
                <span className="hint">Wertentwicklung</span> <strong className={toneClass(h.performance)}>{formatSigned(h.performance)}</strong>
                {h.returnRate !== null && (
                  <>
                    {' · '}
                    <span className="hint">Rendite</span> <strong className={toneClass(h.returnRate)}>{formatSignedPercent(h.returnRate)}</strong>
                  </>
                )}
                {h.perYear !== null && <span className="hint"> ({formatSignedPercent(h.perYear)} pro Jahr)</span>}{' '}
                <button type="button" className="w-info" aria-label="Wie wird die Rendite gerechnet?" onClick={() => setExplain(true)}>
                  ⓘ
                </button>
              </>
            )}
          </div>
        </div>
        {allocation.isPending && <Loading text="Lade Aufteilung …" />}
        {nothing && <p className="hint w-nothing">Nichts ausgewählt</p>}
        {view === 'allocation' && data && !nothing && (
          <>
            <div className="w-chart-ring">
              <Ring slices={slices} total={data.total} label="ausgewählt" sub={slices.length === 1 ? '1 Gruppe' : `${slices.length} Gruppen`} shareOf="der Auswahl" />
            </div>
            <div className="w-legend">
              {slices.map((s) => (
                <span key={s.label} style={{ ['--k' as string]: s.color }}>
                  {s.label} {formatPercent(Math.round((s.value / (data.total || 1)) * 100))}
                </span>
              ))}
            </div>
            {/* Decision 133: an account below zero is no slice, but belongs to the net worth */}
            {data.notIncluded.length > 0 && (
              <p className="hint w-not-included">
                Nicht enthalten: {data.notIncluded.map((a) => `${a.label} ${formatEuro(a.value)}`).join(' · ')}
              </p>
            )}
          </>
        )}
        {view === 'history' && !nothing && (
          <>
            {history.isPending && <Loading text="Lade Verlauf …" />}
            {h && <HistoryChart points={h.points} />}
            <div className="w-legend">
              <span style={{ ['--k' as string]: 'var(--saving)' }}>Wert über eingezahlt (im Plus)</span>
              <span style={{ ['--k' as string]: 'var(--danger)' }}>Wert unter eingezahlt (im Minus)</span>
              <span style={{ ['--k' as string]: 'var(--muted)' }}>eingezahlt</span>
              <em>
                {excluded > 0 ? `Auswahl der Aufteilung, ${excluded} abgewählt` : 'alles ausgewählt'}
                {hasDebts && debts ? ` · abzgl. Schulden${excluded > 0 ? '' : ' = Nettovermögen'}` : ''}
              </em>
            </div>
            {hasDebts && (
              <label className="w-debt-toggle">
                <input type="checkbox" checked={debts} onChange={(e) => setDebts(e.target.checked)} />
                Schulden abziehen
              </label>
            )}
          </>
        )}
      </div>
      {data && (
        <div className="w-combo-r">
          <h2>Auswahl · gilt für Verlauf und Aufteilung</h2>
          <Selection data={data} groups={groups} by={by} onBy={setBy} onEdit={onEdit} />
        </div>
      )}
      {explain && (
        <Dialog title="So rechnet die Rendite" onClose={() => setExplain(false)}>
          <div className="booking-form">
            <p style={{ margin: 0 }}>
              <strong>Wertentwicklung</strong> = Wert am Ende − Wert am Anfang − was du in dem Zeitraum eingezahlt hast.
            </p>
            <p style={{ margin: 0 }}>
              <strong>Rendite</strong> = Wertentwicklung ÷ Geld, das im Schnitt angelegt war. Geld, das erst spät dazukam, zählt nur anteilig.
            </p>
            <p style={{ margin: 0 }}>
              <strong>Pro Jahr</strong> rechnet einen längeren Zeitraum auf ein Jahr um.
            </p>
            <p className="hint" style={{ margin: 0 }}>
              Fachbegriff: Modified Dietz.
            </p>
          </div>
        </Dialog>
      )}
    </section>
  )
}

/** R63: green where the value lies above what was paid in, red below; the two lines meet at the crossings. */
function split(points: HistoryPoint[]) {
  return points.map((p, i) => {
    const up = p.value >= p.paidIn
    const prev = points[i - 1]
    const next = points[i + 1]
    const crossing = (prev && prev.value >= prev.paidIn !== up) || (next && next.value >= next.paidIn !== up)
    return {
      date: p.date,
      paidIn: p.paidIn,
      up: up || crossing ? p.value : null,
      down: !up || crossing ? p.value : null,
    }
  })
}

function HistoryChart({ points }: { points: HistoryPoint[] }) {
  return (
    <div className="chart" role="img" aria-label="Verlauf der Auswahl">
      <ResponsiveContainer width="100%" height={240}>
        <LineChart data={split(points)} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid vertical={false} />
          <XAxis
            dataKey="date"
            fontSize={12}
            ticks={monthTicks(points.map((p) => p.date))}
            tickFormatter={(day: string) => formatMonthShort(day.slice(0, 7))}
            minTickGap={24}
          />
          <YAxis {...valueAxis(points.flatMap((p) => [p.value, p.paidIn]))} tickFormatter={formatWholeNumber} fontSize={12} width={64} />
          <Tooltip {...TOOLTIP} formatter={(value) => formatEuro(Number(value))} labelFormatter={(label) => formatDate(String(label))} />
          <Line dataKey="paidIn" name="eingezahlt" stroke="var(--muted)" strokeDasharray="5 5" strokeWidth={1.8} dot={false} isAnimationActive={false} />
          <Line dataKey="up" name="Wert" stroke="var(--saving)" strokeWidth={2.4} dot={false} connectNulls={false} isAnimationActive={false} />
          <Line dataKey="down" name="Wert" stroke="var(--danger)" strokeWidth={2.4} dot={false} connectNulls={false} isAnimationActive={false} legendType="none" />
        </LineChart>
      </ResponsiveContainer>
    </div>
  )
}

/** R64: every item and every group can be unselected; templates Alles and Ohne Sachwerte; the selection is saved. */
function Selection({
  data,
  groups,
  by,
  onBy,
  onEdit,
}: {
  data: AllocationData
  groups: AllocationGroup[]
  by: AllocationBy
  onBy: (by: AllocationBy) => void
  onEdit: (key: string) => void
}) {
  const select = useSelectAllocation()
  const [open, setOpen] = useState<string[]>([])
  const [all, setAll] = useState(false)
  const excluded = new Set(data.excluded)
  // Only what is listed counts here; a saved key can belong to something that is not shown now
  const listed = selectionKeys(data)
  const off = listed.filter((k) => excluded.has(k))
  const realKeys = data.groups.flatMap((g) => g.items.map((i) => i.key)).filter((k) => k.startsWith('R:'))
  const withoutReal = realKeys.length > 0 && off.length === realKeys.length && realKeys.every((k) => excluded.has(k))
  const total = data.total
  const single = by === 'ASSET'
  const shown = groups.length > LIMIT && !all ? groups.slice(0, LIMIT) : groups

  function save(next: Set<string>) {
    void select.mutateAsync([...next])
  }

  function toggle(keys: string[], on: boolean) {
    const next = new Set(excluded)
    keys.forEach((k) => (on ? next.delete(k) : next.add(k)))
    save(next)
  }

  const share = (value: number) => (total > 0 ? (value / total) * 100 : 0)

  return (
    <>
      <div className="w-row">
        <Segmented label="Aufteilen nach" options={GROUPINGS} value={by} onChange={onBy} />
        <div className="w-chips">
          <button type="button" className="w-chip" aria-pressed={off.length === 0} onClick={() => save(new Set())}>
            Alles
          </button>
          {realKeys.length > 0 && (
            <button type="button" className="w-chip" aria-pressed={withoutReal} onClick={() => save(new Set(realKeys))}>
              Ohne Sachwerte
            </button>
          )}
        </div>
      </div>
      <div className="w-row hint" style={{ marginTop: 8 }}>
        <span>Ausgewählt {formatEuroWhole(total)}</span>
        <span>{off.length > 0 ? `${off.length} abgewählt · Prozente über die Auswahl` : 'alles ausgewählt'}</span>
      </div>
      <ul className="w-alloc">
        {shown.map((g) => {
          const color = groupColor(g, groups.indexOf(g))
          const keys = g.items.map((i) => i.key)
          const every = g.items.every((i) => i.selected)
          const subs = !single && g.items.length > 1
          const unfolded = open.includes(g.key)
          const name = (
            <>
              <span className="dot" style={{ background: color }} />
              {g.label}
              {subs && <span className="w-badge">{g.items.length}</span>}
            </>
          )
          const editKey = g.items.length === 1 ? g.items[0].key : null
          const row = (
            <li
              key={g.key}
              className={g.selected ? undefined : 'off'}
              data-edit={editKey && !editKey.startsWith('K:') ? editKey : undefined}
              title={editKey && !editKey.startsWith('K:') ? 'Bearbeiten' : undefined}
              onClick={(e) => {
                if (editKey && !editKey.startsWith('K:') && !(e.target as HTMLElement).closest('input,button')) {
                  onEdit(editKey)
                }
              }}
            >
              <input
                type="checkbox"
                aria-label={`${g.label} einbeziehen`}
                checked={g.selected}
                ref={(el) => {
                  if (el) {
                    el.indeterminate = g.selected && !every
                  }
                }}
                onChange={(e) => toggle(keys, e.target.checked)}
              />
              {subs ? (
                <button
                  type="button"
                  className="nm fold"
                  aria-expanded={unfolded}
                  onClick={() => setOpen(unfolded ? open.filter((k) => k !== g.key) : [...open, g.key])}
                >
                  <span className="chev">
                    <WealthIcon name="chevron" size={14} />
                  </span>
                  {name}
                </button>
              ) : (
                <span className="nm">
                  {!single && <span className="chev" />}
                  {name}
                </span>
              )}
              <span className="num">
                {g.selected ? formatPercent(share(g.value)) : '–'} <span className="hint">{formatEuroWhole(g.selected ? g.value : fullValue(g))}</span>
              </span>
              <span className="pb">
                <b style={{ width: `${g.selected ? share(g.value) : 0}%`, background: color }} />
              </span>
            </li>
          )
          if (!subs || !unfolded) {
            return row
          }
          return [
            row,
            ...g.items.map((i) => (
              <li
                key={i.key}
                className={i.selected ? 'sub' : 'sub off'}
                data-edit={i.key.startsWith('K:') ? undefined : i.key}
                title={i.key.startsWith('K:') ? undefined : 'Bearbeiten'}
                onClick={(e) => {
                  if (!i.key.startsWith('K:') && !(e.target as HTMLElement).closest('input,button')) {
                    onEdit(i.key)
                  }
                }}
              >
                <input type="checkbox" aria-label={`${i.label} einbeziehen`} checked={i.selected} onChange={(e) => toggle([i.key], e.target.checked)} />
                <span className="nm">{i.label}</span>
                <span className="num">{i.selected ? formatPercent(share(i.value)) : '–'}</span>
              </li>
            )),
          ]
        })}
        {data.withoutValue.length > 0 && <WithoutValue items={data.withoutValue} excluded={excluded} onToggle={toggle} />}
      </ul>
      {groups.length > LIMIT && (
        <button type="button" className="mini" style={{ marginTop: 8 }} onClick={() => setAll(!all)}>
          {all ? 'Weniger zeigen' : `Alle ${groups.length} ${single ? 'Positionen' : 'Gruppen'} zeigen`}
        </button>
      )}
    </>
  )
}

/** R86: the group at the end of the list, folded; its lines have no value and no share. */
function WithoutValue({
  items,
  excluded,
  onToggle,
}: {
  items: AllocationData['withoutValue']
  excluded: Set<string>
  onToggle: (keys: string[], on: boolean) => void
}) {
  const [open, setOpen] = useState(false)
  const selected = items.filter((i) => !excluded.has(i.key)).length
  return (
    <>
      <li className={selected > 0 ? undefined : 'off'}>
        <input
          type="checkbox"
          aria-label={`${WITHOUT_VALUE} einbeziehen`}
          checked={selected > 0}
          ref={(el) => {
            if (el) {
              el.indeterminate = selected > 0 && selected < items.length
            }
          }}
          onChange={(e) =>
            onToggle(
              items.map((i) => i.key),
              e.target.checked,
            )
          }
        />
        <button type="button" className="nm fold" aria-expanded={open} onClick={() => setOpen(!open)}>
          <span className="chev">
            <WealthIcon name="chevron" size={14} />
          </span>
          {WITHOUT_VALUE}
          <span className="w-badge">{items.length}</span>
        </button>
        <span className="num">–</span>
      </li>
      {open &&
        items.map((i) => (
          <li key={i.key} className={excluded.has(i.key) ? 'sub off' : 'sub'}>
            <input type="checkbox" aria-label={`${i.label} einbeziehen`} checked={!excluded.has(i.key)} onChange={(e) => onToggle([i.key], e.target.checked)} />
            <span className="nm">{i.label}</span>
            <span className="num">–</span>
          </li>
        ))}
    </>
  )
}
