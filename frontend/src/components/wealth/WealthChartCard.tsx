import { useState, type ReactNode } from 'react'
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { errorText } from '../../api/client'
import {
  useAllocation,
  useSelectAllocation,
  useWealthHistory,
  type AllocationBy,
  type AllocationData,
  type AllocationGroup,
  type AllocationLine,
  type HistoryPeriod,
  type HistoryPoint,
} from '../../api/wealth'
import type { AccountRole } from '../../api/types'
import { formatDate, formatEuro, formatEuroWhole, formatMonthShort, formatPercent, formatSignedPercent, formatSigned, formatWholeNumber } from '../../format'
import { TOOLTIP, valueAxis } from '../../pages/evaluation/chart'
import { useWealthLevel } from '../../useWealthLevel'
import { Dialog } from '../ui/Dialog'
import { Loading } from '../ui/Loading'
import { Segmented } from '../ui/Segmented'
import { Ring, WealthIcon } from './WealthUi'
import { CLASS_COLORS, limitSlices, monthTicks, seriesColor, toneClass } from './wealthHelpers'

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

function groupColor(group: AllocationGroup, index: number): string {
  if (group.key.startsWith('S:')) {
    return `var(--sri-${group.key.slice(2)})`
  }
  return CLASS_COLORS[group.key] ?? seriesColor(index)
}

/** R86: the parts of the accounts in a group, in this order; for a depot account only its cash. */
const ROLES: { role: AccountRole; label: string }[] = [
  { role: 'EVERYDAY', label: 'Alltag' },
  { role: 'SAVINGS', label: 'Sparen' },
  { role: 'DEPOT', label: 'Depotguthaben' },
]

/** Every key of the selection list; the sold assets are only listed with the history (R86). */
function selectionKeys(data: AllocationData, view: View): string[] {
  return [
    ...new Set([...data.groups.flatMap((g) => g.items.map((i) => i.key)), ...(view === 'history' ? data.sold.map((x) => x.key) : [])]),
  ]
}

/** An account below zero adds nothing (decision 133). */
const sumOf = (items: AllocationLine[]) => items.reduce((sum, i) => sum + Math.max(0, i.value), 0)
const fullValue = (g: AllocationGroup) => sumOf(g.items)

/** Section 28 (R62 to R64): the card Aufteilung | Verlauf of the overview with the selection that holds for both. */
export function WealthChartCard({ onEdit }: { onEdit: (key: string) => void }) {
  const [view, setView] = useState<View>('allocation')
  const [chosenBy, setBy] = useState<AllocationBy>('CLASS')
  // R83: with Gesamtwert the assets are not known, only where they are
  const onlyPlace = useWealthLevel() === 'TOTAL'
  const by = onlyPlace ? 'PLACE' : chosenBy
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
  const keys = data ? selectionKeys(data, view) : []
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
                {' · '}
                <span className="hint">Rendite</span> <strong className={h.returnRate === null ? undefined : toneClass(h.returnRate)}>{formatSignedPercent(h.returnRate)}</strong>
                {h.perYear !== null && <span className="hint"> ({formatSignedPercent(h.perYear)} pro Jahr)</span>}{' '}
                <button type="button" className="w-info" aria-label="Wie wird die Rendite gerechnet?" onClick={() => setExplain(true)}>
                  ⓘ
                </button>
              </>
            )}
          </div>
        </div>
        {allocation.isPending && <Loading text="Lade Aufteilung …" />}
        {allocation.error && !data && <p className="error">{errorText(allocation.error, 'Die Aufteilung konnte nicht geladen werden.')}</p>}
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
            {history.error && !h && <p className="error">{errorText(history.error, 'Der Verlauf konnte nicht geladen werden.')}</p>}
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
          <Selection data={data} view={view} groups={groups} by={by} onBy={onlyPlace ? null : setBy} onEdit={onEdit} />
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
  view,
  groups,
  by,
  onBy,
  onEdit,
}: {
  data: AllocationData
  view: View
  groups: AllocationGroup[]
  by: AllocationBy
  /** Null when there is only one way to group. */
  onBy: ((by: AllocationBy) => void) | null
  onEdit: (key: string) => void
}) {
  const select = useSelectAllocation()
  const [open, setOpen] = useState<string[]>([])
  const [all, setAll] = useState(false)
  const excluded = new Set(data.excluded)
  // Only what is listed counts here; a saved key can belong to something that is not shown now
  const listed = selectionKeys(data, view)
  const off = listed.filter((k) => excluded.has(k))
  const soldOff = view === 'history' ? 0 : data.sold.filter((x) => excluded.has(x.key)).length
  const realKeys = data.groups.flatMap((g) => g.items.map((i) => i.key)).filter((k) => k.startsWith('R:'))
  const withoutReal = realKeys.length > 0 && soldOff === 0 && off.length === realKeys.length && realKeys.every((k) => excluded.has(k))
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
  const fold = (key: string) => setOpen(open.includes(key) ? open.filter((k) => k !== key) : [...open, key])

  function line(i: AllocationLine, deep = false) {
    const editable = !i.key.startsWith('K:')
    return (
      <li
        key={i.key}
        className={`sub${deep ? ' deep' : ''}${i.selected ? '' : ' off'}`}
        data-edit={editable ? i.key : undefined}
        title={editable ? 'Bearbeiten' : undefined}
        onClick={(e) => {
          if (editable && !(e.target as HTMLElement).closest('input,button')) {
            onEdit(i.key)
          }
        }}
      >
        <Check label={i.label} keys={[i.key]} selected={i.selected ? 1 : 0} onToggle={toggle} />
        <span className="nm">{i.label}</span>
        <Amount share={i.selected && i.value > 0 ? share(i.value) : null} value={i.value} />
      </li>
    )
  }

  /** R86: accounts of more than one role are listed by role, each part folded on its own. */
  function lines(g: AllocationGroup) {
    const parts = ROLES.map((r) => ({ ...r, items: g.items.filter((i) => i.role === r.role) })).filter((p) => p.items.length > 0)
    if (parts.length < 2) {
      return g.items.map((i) => line(i))
    }
    return [
      ...g.items.filter((i) => i.role === null).map((i) => line(i)),
      ...parts.flatMap((p) => {
        const key = `${g.key}/${p.role}`
        const on = p.items.filter((i) => i.selected)
        const value = sumOf(on.length > 0 ? on : p.items)
        return [
          <li key={key} className={`sub part${on.length > 0 ? '' : ' off'}`}>
            <Check label={p.label} keys={p.items.map((i) => i.key)} selected={on.length} onToggle={toggle} />
            <FoldButton open={open.includes(key)} onClick={() => fold(key)}>
              {p.label}
              <span className="w-badge">{p.items.length}</span>
            </FoldButton>
            <Amount share={on.length > 0 && value > 0 ? share(value) : null} value={value} />
          </li>,
          ...(open.includes(key) ? p.items.map((i) => line(i, true)) : []),
        ]
      }),
    ]
  }

  return (
    <>
      <div className="w-row">
        {onBy ? <Segmented label="Aufteilen nach" options={GROUPINGS} value={by} onChange={onBy} /> : <strong>Ort</strong>}
        <div className="w-chips">
          <button type="button" className="w-chip" aria-pressed={off.length + soldOff === 0} onClick={() => save(new Set())}>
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
        <span>
          {off.length > 0
            ? `${off.length} abgewählt · Prozente über die Auswahl`
            : soldOff > 0
              ? `im Verlauf ${soldOff} abgewählt`
              : 'alles ausgewählt'}
        </span>
      </div>
      <ul className="w-alloc">
        {shown.map((g) => {
          const color = groupColor(g, groups.indexOf(g))
          const keys = g.items.map((i) => i.key)
          const subs = !single && g.items.length > 1
          const unfolded = open.includes(g.key)
          const name = (
            <>
              <span className="dot" style={{ background: color }} />
              {g.label}
              {subs && <span className="w-badge">{g.items.length}</span>}
            </>
          )
          const amount = g.items.length === 1 ? g.items[0].value : g.selected ? g.value : fullValue(g)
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
              <Check label={g.label} keys={keys} selected={g.items.filter((i) => i.selected).length} onToggle={toggle} />
              {subs ? (
                <FoldButton open={unfolded} onClick={() => fold(g.key)}>
                  {name}
                </FoldButton>
              ) : (
                <span className="nm">
                  {!single && <span className="chev" />}
                  {name}
                </span>
              )}
              <Amount share={g.selected && amount > 0 ? share(g.value) : null} value={amount} />
              <span className="pb">
                <b style={{ width: `${g.selected ? share(g.value) : 0}%`, background: color }} />
              </span>
            </li>
          )
          if (!subs || !unfolded) {
            return row
          }
          return [row, ...lines(g)]
        })}
        {view === 'history' && data.sold.length > 0 && <SoldAssets items={data.sold} excluded={excluded} onToggle={toggle} />}
      </ul>
      {groups.length > LIMIT && (
        <button type="button" className="mini" style={{ marginTop: 8 }} onClick={() => setAll(!all)}>
          {all ? 'Weniger zeigen' : `Alle ${groups.length} ${single ? 'Positionen' : 'Gruppen'} zeigen`}
        </button>
      )}
    </>
  )
}

type Toggle = (keys: string[], on: boolean) => void

/** The checkbox of one or several keys; half set when only some of them are selected. */
function Check({ label, keys, selected, onToggle }: { label: string; keys: string[]; selected: number; onToggle: Toggle }) {
  return (
    <input
      type="checkbox"
      aria-label={`${label} einbeziehen`}
      checked={selected > 0}
      ref={(el) => {
        if (el) {
          el.indeterminate = selected > 0 && selected < keys.length
        }
      }}
      onChange={(e) => onToggle(keys, e.target.checked)}
    />
  )
}

function FoldButton({ open, onClick, children }: { open: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" className="nm fold" aria-expanded={open} onClick={onClick}>
      <span className="chev">
        <WealthIcon name="chevron" size={14} />
      </span>
      {children}
    </button>
  )
}

/** Share and amount of a line, an unselected one has no share; a dash there would read as a minus. */
function Amount({ share, value }: { share: number | null; value: number }) {
  return (
    <span className="num">
      {share !== null && formatPercent(share)}{' '}
      <span className={value < 0 ? 'neg' : 'hint'}>{formatEuroWhole(value)}</span>
    </span>
  )
}

/** R86: the sold assets at the end of the list of the history, folded; they have no value and no share today. */
function SoldAssets({ items, excluded, onToggle }: { items: AllocationData['sold']; excluded: Set<string>; onToggle: Toggle }) {
  const [open, setOpen] = useState(false)
  const selected = items.filter((i) => !excluded.has(i.key)).length
  return (
    <>
      <li className={selected > 0 ? undefined : 'off'}>
        <Check label="Verkaufte Anlagen" keys={items.map((i) => i.key)} selected={selected} onToggle={onToggle} />
        <FoldButton open={open} onClick={() => setOpen(!open)}>
          Verkaufte Anlagen
          <span className="w-badge">{items.length}</span>
        </FoldButton>
        <span />
      </li>
      {open &&
        items.map((i) => (
          <li key={i.key} className={excluded.has(i.key) ? 'sub off' : 'sub'}>
            <Check label={i.label} keys={[i.key]} selected={excluded.has(i.key) ? 0 : 1} onToggle={onToggle} />
            <span className="nm">{i.label}</span>
            <span className="hint">{i.date ? `verkauft ${formatMonthShort(i.date.slice(0, 7))}` : 'ohne Bestand'}</span>
          </li>
        ))}
    </>
  )
}
