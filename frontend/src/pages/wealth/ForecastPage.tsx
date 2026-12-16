import { useState } from 'react'
import { Area, AreaChart, CartesianGrid, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { errorText } from '../../api/client'
import { useProjection, type ProjectionData, type ProjectionInput } from '../../api/wealth'
import { parseDecimal } from '../../components/wealth/labels'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { Segmented } from '../../components/ui/Segmented'
import { formatEuro, formatPercent, formatWholeNumber } from '../../format'
import { TOOLTIP, valueAxis } from '../evaluation/chart'

const SPANS: { value: string; label: string }[] = [
  { value: '10', label: '10 J' },
  { value: '20', label: '20 J' },
  { value: '30', label: '30 J' },
  { value: '50', label: '50 J' },
]

/** A number field that sends null while empty, so the suggestion counts again. */
function NumberField({ label, value, suggestion, suffix, onChange }: {
  label: string
  value: number | null | undefined
  suggestion: number | null
  suffix: string
  onChange: (value: number | null) => void
}) {
  const [text, setText] = useState(value == null ? '' : String(value).replace('.', ','))
  const own = value != null
  return (
    <label className="forecast-field">
      <span>{label}</span>
      <span className="forecast-input">
        <input
          inputMode="decimal"
          aria-label={label}
          placeholder={suggestion == null ? '–' : String(suggestion).replace('.', ',')}
          value={text}
          onChange={(e) => {
            setText(e.target.value)
            const parsed = e.target.value.trim() === '' ? null : parseDecimal(e.target.value.replace('-', ''))
            onChange(parsed === null ? null : e.target.value.trim().startsWith('-') ? -parsed : parsed)
          }}
        />
        <span className="cell-note">{suffix}</span>
      </span>
      {own && suggestion != null && (
        <button
          type="button"
          className="link-button"
          onClick={() => {
            setText('')
            onChange(null)
          }}
        >
          Vorschlag {suffix === '%' ? formatPercent(suggestion) : formatEuro(suggestion)}
        </button>
      )}
    </label>
  )
}

/** Section 28, R66: the forecast as an example before tax with its assumptions and goals. */
export function ForecastPage() {
  const [input, setInput] = useState<ProjectionInput>({ years: 30 })
  const projection = useProjection(input)
  const data = projection.data

  function itemChange(key: string, change: { selected?: boolean; rate?: number | null }) {
    const items = [...(input.items ?? [])]
    const index = items.findIndex((i) => i.key === key)
    const current = index >= 0 ? items[index] : { key }
    const next = { ...current, ...change }
    if (index >= 0) {
      items[index] = next
    } else {
      items.push(next)
    }
    setInput({ ...input, items })
  }

  return (
    <section>
      <PageHeader title="Prognose" />
      {projection.isPending && <Loading text="Lade Prognose …" />}
      {projection.error && <p className="error">{errorText(projection.error, 'Die Prognose konnte nicht berechnet werden.')}</p>}
      {data && (
        <div className="forecast">
          <div className="card forecast-chart">
            <div className="depot-head">
              <Segmented label="Zeitraum" options={SPANS} value={String(input.years ?? 30)} onChange={(v) => setInput({ ...input, years: Number(v) })} />
              <label className="check">
                <input
                  type="checkbox"
                  checked={data.todaysMoney}
                  onChange={(e) => setInput({ ...input, todaysMoney: e.target.checked })}
                />
                in heutiger Kaufkraft
              </label>
            </div>
            <p className="forecast-total">
              <strong>{formatEuro(data.years[data.years.length - 1].total)}</strong>
              <span className="cell-note"> in {data.years.length - 1} Jahren · Rechenbeispiel vor Steuern</span>
            </p>
            <ForecastChart data={data} />
            <Goals data={data} input={input} onChange={setInput} />
          </div>

          <div className="card forecast-assumptions">
            <h2>Annahmen</h2>
            <label className="check">
              <input
                type="checkbox"
                checked={data.startWithWealth}
                onChange={(e) => setInput({ ...input, startWithWealth: e.target.checked })}
              />
              Mit Vermögen von heute starten
            </label>
            {data.startWithWealth && (
              <ul className="selection-list">
                {data.items.map((item) => (
                  <li key={item.key} className="forecast-item">
                    <input
                      type="checkbox"
                      aria-label={item.name}
                      checked={item.selected}
                      onChange={(e) => itemChange(item.key, { selected: e.target.checked })}
                    />
                    <span>{item.name}</span>
                    <span className="number">{formatEuro(item.value)}</span>
                    <NumberField
                      label={`Rendite ${item.name}`}
                      value={input.items?.find((i) => i.key === item.key)?.rate}
                      suggestion={item.suggestion}
                      suffix="%"
                      onChange={(rate) => itemChange(item.key, { rate })}
                    />
                    {item.capped && item.history !== null && (
                      <span className="cell-note">Ø {formatPercent(item.history)}, gekappt</span>
                    )}
                  </li>
                ))}
              </ul>
            )}
            <NumberField
              label="Rendite Vermögen"
              value={input.wealthRate}
              suggestion={data.wealthRateSuggestion}
              suffix="%"
              onChange={(wealthRate) => setInput({ ...input, wealthRate })}
            />
            <NumberField
              label="Rate im Monat"
              value={input.monthly}
              suggestion={data.monthlySuggestion}
              suffix="€"
              onChange={(monthly) => setInput({ ...input, monthly })}
            />
            <NumberField
              label="Rendite Sparplan"
              value={input.planRate}
              suggestion={data.planRateSuggestion ?? 5}
              suffix="%"
              onChange={(planRate) => setInput({ ...input, planRate })}
            />
          </div>
        </div>
      )}
    </section>
  )
}

function ForecastChart({ data }: { data: ProjectionData }) {
  const max = data.years.length - 1
  const lines = [
    data.wish !== null ? { y: data.wish, label: 'Wunschvermögen' } : null,
    data.needed !== null ? { y: data.needed, label: 'nötiges Vermögen' } : null,
  ].filter((l): l is { y: number; label: string } => l !== null && l.y <= Math.max(...data.years.map((y) => y.total)) * 1.5)
  return (
    <div className="chart" role="img" aria-label="Prognose des Vermögens">
      <ResponsiveContainer width="100%" height={280}>
        <AreaChart data={data.years} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid strokeDasharray="3 3" vertical={false} />
          <XAxis dataKey="year" fontSize={12} tickFormatter={(y: number) => `${y} J`} interval={max > 20 ? 9 : 4} />
          <YAxis
            {...valueAxis([...data.years.map((y) => y.total), ...lines.map((l) => l.y)])}
            tickFormatter={formatWholeNumber}
            fontSize={12}
            width={72}
          />
          <Tooltip {...TOOLTIP} formatter={(value) => formatEuro(Number(value))} labelFormatter={(label) => `nach ${label} Jahren`} />
          <Area dataKey="wealth" name="Vermögen" stackId="v" stroke="var(--plan-budget)" fill="var(--plan-budget)" fillOpacity={0.25} isAnimationActive={false} />
          <Area dataKey="plan" name="Sparplan" stackId="v" stroke="var(--saving)" fill="var(--saving)" fillOpacity={0.25} isAnimationActive={false} />
          {lines.map((l) => (
            <ReferenceLine
              key={l.label}
              y={l.y}
              ifOverflow="extendDomain"
              stroke="var(--muted)"
              strokeDasharray="4 4"
              label={{ value: l.label, position: 'insideTopLeft', fontSize: 11, fill: 'var(--muted)' }}
            />
          ))}
        </AreaChart>
      </ResponsiveContainer>
    </div>
  )
}

function Goals({ data, input, onChange }: { data: ProjectionData; input: ProjectionInput; onChange: (input: ProjectionInput) => void }) {
  return (
    <div className="forecast-goals">
      <NumberField label="Wunschvermögen" value={input.wish} suggestion={null} suffix="€" onChange={(wish) => onChange({ ...input, wish })} />
      {data.wish !== null && (
        <p className="cell-note">{data.wishYear !== null ? `erreicht in ${data.wishYear} Jahren` : 'nicht erreicht'}</p>
      )}
      <NumberField
        label="Ertrag im Monat"
        value={input.incomePerMonth}
        suggestion={null}
        suffix="€"
        onChange={(incomePerMonth) => onChange({ ...input, incomePerMonth })}
      />
      {data.incomePerMonth !== null && (
        <p className="cell-note">
          {data.needed === null
            ? 'Ohne Rendite nicht erreichbar'
            : `nötig ${formatEuro(data.needed)} · ${data.neededYear !== null ? `erreicht in ${data.neededYear} Jahren` : 'nicht erreicht'}`}
        </p>
      )}
    </div>
  )
}
