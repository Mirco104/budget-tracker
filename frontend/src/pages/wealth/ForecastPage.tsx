import { useState, type CSSProperties } from 'react'
import { Area, AreaChart, CartesianGrid, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { errorText } from '../../api/client'
import { useProjection, type ProjectionData, type ProjectionInput } from '../../api/wealth'
import { ErrorMessage } from '../../components/ui/ErrorMessage'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { Tile } from '../../components/wealth/WealthUi'
import { toneClass } from '../../components/wealth/wealthHelpers'
import { formatEuro, formatEuroWhole, formatPercent, formatSignedWhole, formatWholeNumber, parseDecimal } from '../../format'
import { useWealthLevel } from '../../useWealthLevel'
import { TOOLTIP, valueAxis } from '../evaluation/chart'

/** With a leading minus, as for a return below 0; a minus elsewhere is an error. */
function parseSigned(text: string): number | null {
  const value = parseDecimal(text.replace(/^\s*[-−]/, ''))
  return value !== null && /^\s*[-−]/.test(text) ? -value : value
}

// The limits of the backend: a value beyond them is said at the field and not sent
const MOST = { '%': 50, '€': 9_999_999_999 }

/** A number field that sends null while empty, so the suggestion counts again. */
function NumberField({ label, value, suggestion, suffix, compact = false, onChange }: {
  label: string
  compact?: boolean
  value: number | null | undefined
  suggestion: number | null
  suffix: keyof typeof MOST
  onChange: (value: number | null) => void
}) {
  const [text, setText] = useState(value == null ? '' : String(value).replace('.', ','))
  // Said when the user leaves the field, not while typing
  const [left, setLeft] = useState(false)
  const typed = parseSigned(text)
  const tooMuch = typed !== null && Math.abs(typed) > MOST[suffix]
  // Only a return can be below 0
  const negative = typed !== null && typed < 0 && suffix === '€'
  const wrong = left && text.trim() !== '' && (typed === null || tooMuch || negative)
  const own = value != null
  return (
    <label className={compact ? 'forecast-field compact' : 'forecast-field'}>
      {!compact && <span>{label}</span>}
      <span className="forecast-input">
        <input
          inputMode="decimal"
          aria-label={label}
          placeholder={suggestion == null ? '–' : String(suggestion).replace('.', ',')}
          value={text}
          aria-invalid={wrong ? true : undefined}
          onBlur={() => setLeft(true)}
          onChange={(e) => {
            setText(e.target.value)
            setLeft(false)
            const next = parseSigned(e.target.value)
            const valid = next !== null && Math.abs(next) <= MOST[suffix] && (next >= 0 || suffix === '%')
            onChange(valid ? next : null)
          }}
        />
        <span className="cell-note">{suffix}</span>
        {/* Decision 126: next to the field, not below it; no way back to a monthly amount of 0 € */}
        {own && suggestion != null && !(suffix === '€' && suggestion === 0) && (
          <button
            type="button"
            className="link-button"
            title="Zurück zum Vorschlag"
            onClick={() => {
              setText('')
              onChange(null)
            }}
          >
            ↺ {suffix === '%' ? formatPercent(suggestion) : formatEuro(suggestion)}
          </button>
        )}
      </span>
      <ErrorMessage>
        {wrong &&
          (negative ? 'Der Betrag darf nicht negativ sein.' : tooMuch ? 'Die Zahl ist zu groß.' : 'Bitte eine Zahl wie 1.250,50 eingeben.')}
      </ErrorMessage>
    </label>
  )
}

const NOW = new Date().getFullYear()
const STORE = 'budget.forecast'
const DEFAULT_INPUT: ProjectionInput = { years: 30, todaysMoney: true }

/** Decision 126: the forecast keeps its input in this browser, like the tiles of the overview. */
function loadInput(): ProjectionInput {
  try {
    const saved = JSON.parse(localStorage.getItem(STORE) ?? 'null') as ProjectionInput | null
    if (!saved || typeof saved !== 'object') {
      return DEFAULT_INPUT
    }
    const amount = (value?: number | null) => (value != null && (value < 0 || value > MOST['€']) ? null : value)
    return {
      ...DEFAULT_INPUT,
      ...saved,
      // Versions before decision 245 stored amounts the backend refuses
      monthly: amount(saved.monthly),
      wish: amount(saved.wish),
      incomePerMonth: amount(saved.incomePerMonth),
    }
  } catch {
    return DEFAULT_INPUT
  }
}

function inYears(years: number): string {
  return years === 1 ? '1 Jahr' : `${years} Jahren`
}

function reached(year: number | null, span: number): string {
  if (year === null) {
    return `nicht erreicht in ${inYears(span)}`
  }
  return year === 0 ? 'schon heute erreicht' : `erreicht ${NOW + year} (in ${inYears(year)})`
}

/** Section 28, R66: the forecast as an example before tax with its assumptions and goals. */
export function ForecastPage() {
  // R83: with Gesamtwert a depot is one line, so no savings plan goes to an asset
  const total = useWealthLevel() === 'TOTAL'
  const [input, setStoredInput] = useState<ProjectionInput>(loadInput)

  function setInput(next: ProjectionInput) {
    setStoredInput(next)
    localStorage.setItem(STORE, JSON.stringify(next))
  }
  const [search, setSearch] = useState('')
  const projection = useProjection(input)
  const data = projection.data
  const last = data?.years[data.years.length - 1]
  const span = data ? data.years.length - 1 : (input.years ?? 30)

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

  const items = (data?.items ?? []).filter((i) => i.name.toLowerCase().includes(search.trim().toLowerCase()))

  return (
    <section className="w-cards">
      <PageHeader title="Prognose">
        <span className="hint">Rechenbeispiel vor Steuern, keine Empfehlung</span>
      </PageHeader>
      {projection.isPending && <Loading text="Lade Prognose …" />}
      {projection.error && <p className="error">{errorText(projection.error, 'Die Prognose konnte nicht berechnet werden.')}</p>}
      {data && last && (
        <>
          <div className="w-tiles net1">
            <Tile
              big
              label={`In ${inYears(span)} (${NOW + span}) · ${data.todaysMoney ? 'in heutiger Kaufkraft' : 'ohne Inflation'}`}
              value={formatEuroWhole(last.total)}
              note={`aus ${formatEuroWhole(data.startWithWealth ? data.start : 0)} heute und ${formatEuroWhole(data.monthly)} im Monat`}
            />
            <Tile label="davon eingezahlt" value={formatEuroWhole(last.paid)} />
            <Tile
              label="davon Wertentwicklung"
              value={<span className={toneClass(last.total - last.paid)}>{formatSignedWhole(last.total - last.paid)}</span>}
            />
          </div>

          <section className="card">
            <div className="w-row">
              <h2>Verlauf</h2>
              <label className="check">
                <input type="checkbox" checked={data.todaysMoney} onChange={(e) => setInput({ ...input, todaysMoney: e.target.checked })} />
                in heutiger Kaufkraft
              </label>
            </div>
            <ForecastChart data={data} />
          </section>

          <h2 className="w-group-h">Ziele</h2>
          <div className="w-grid2">
            <section className="card w-goal">
              <NumberField label="Wunschvermögen" value={input.wish} suggestion={null} suffix="€" onChange={(wish) => setInput({ ...input, wish })} />
              {data.wish !== null && (
                <p className={data.wishYear !== null ? 'pos' : 'neg'}>
                  <strong>
                    {reached(data.wishYear, span)}
                  </strong>
                </p>
              )}
            </section>
            <section className="card w-goal">
              <NumberField
                label="Ertrag im Monat"
                value={input.incomePerMonth}
                suggestion={null}
                suffix="€"
                onChange={(incomePerMonth) => setInput({ ...input, incomePerMonth })}
              />
              {data.incomePerMonth !== null && (
                <p className={data.neededYear !== null ? 'pos' : 'neg'}>
                  <strong>
                    {data.needed === null
                      ? 'Ohne Rendite nicht erreichbar'
                      : reached(data.neededYear, span)}
                  </strong>
                  {data.needed !== null && (
                    <>
                      <br />
                      <span className="hint">dafür nötig {formatEuroWhole(data.needed)}</span>
                    </>
                  )}
                </p>
              )}
            </section>
          </div>

          <section className="card forecast-assumptions">
            <h2>Annahmen</h2>
            <label className="field">
              <span>
                Jahre: <strong className="num">{span}</strong>
              </span>
              <input
                type="range"
                min={1}
                max={50}
                value={input.years ?? 30}
                aria-label="Jahre"
                onChange={(e) => setInput({ ...input, years: Number(e.target.value) })}
              />
            </label>
            <h3>Sparplan</h3>
            <div className="w-grid2">
              <NumberField
                label="Rendite Sparplan"
                value={input.planRate}
                suggestion={data.planRateSuggestion ?? 5}
                suffix="%"
                onChange={(planRate) => setInput({ ...input, planRate })}
              />
              <NumberField
                label="Sparrate im Monat"
                value={input.monthly}
                suggestion={data.monthlySuggestion}
                suffix="€"
                onChange={(monthly) => setInput({ ...input, monthly })}
              />
            </div>
            <h3>Vermögen</h3>
            <label className="check">
              <input type="checkbox" checked={data.startWithWealth} onChange={(e) => setInput({ ...input, startWithWealth: e.target.checked })} />
              Mit Vermögen von heute starten
            </label>
            {data.startWithWealth && (
              <>
                <NumberField
                  label="Rendite Vermögen"
                  value={input.wealthRate}
                  suggestion={data.wealthRateSuggestion}
                  suffix="%"
                  onChange={(wealthRate) => setInput({ ...input, wealthRate })}
                />
                {data.items.length > 8 && (
                  <input aria-label="Vermögen suchen" placeholder="Suchen" value={search} onChange={(e) => setSearch(e.target.value)} />
                )}
                {data.items.length === 0 && <p className="hint">Noch kein Vermögen.</p>}
                {data.items.length > 0 && (
                  <div className="w-scroll">
                    <table className="w-table">
                      <thead>
                        <tr>
                          <th />
                          <th>{total ? 'Depot oder Sachwert' : 'Anlage'}</th>
                          <th className="r w-hide-phone">Wert heute</th>
                          {!total && <th className="r w-hide-phone">Sparplan im Monat</th>}
                          <th className="r">Rendite im Jahr</th>
                        </tr>
                      </thead>
                      <tbody>
                        {items.map((item) => (
                          <tr key={item.key}>
                            <td>
                              <input
                                type="checkbox"
                                aria-label={item.name}
                                checked={item.selected}
                                onChange={(e) => itemChange(item.key, { selected: e.target.checked })}
                              />
                            </td>
                            <td>
                              {item.name}
                              <span className="w-phone-only hint">
                                <br />
                                {formatEuro(item.value)}
                              </span>
                              {item.capped && item.history !== null && (
                                <>
                                  <br />
                                  <span className="hint">bisher Ø {formatPercent(item.history)}, gekappt</span>
                                </>
                              )}
                            </td>
                            <td className="r num w-hide-phone">{formatEuro(item.value)}</td>
                            {!total && (
                              <td className="r num w-hide-phone">
                                {item.planMonthly !== null ? `+${formatEuro(item.planMonthly)}` : '–'}
                              </td>
                            )}
                            <td className="r">
                              <NumberField
                                label={`Rendite ${item.name}`}
                                value={input.items?.find((i) => i.key === item.key)?.rate}
                                suggestion={item.suggestion}
                                suffix="%"
                                compact
                                onChange={(rate) => itemChange(item.key, { rate })}
                              />
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </>
            )}
          </section>
        </>
      )}
    </section>
  )
}

function ForecastChart({ data }: { data: ProjectionData }) {
  const max = data.years.length - 1
  const points = data.years.map((y) => ({ year: y.year, paid: y.paid, growth: y.total - y.paid, total: y.total }))
  const lines = [
    data.wish !== null ? { y: data.wish, label: 'Wunschvermögen' } : null,
    data.needed !== null ? { y: data.needed, label: 'nötig für den Ertrag' } : null,
  ].filter((l): l is { y: number; label: string } => l !== null && l.y <= Math.max(...data.years.map((y) => y.total)) * 1.5)
  return (
    <div className="chart" role="img" aria-label="Prognose des Vermögens">
      <ResponsiveContainer width="100%" height={300}>
        <AreaChart data={points} margin={{ top: 8, right: 24, bottom: 0, left: 0 }}>
          <CartesianGrid strokeDasharray="3 3" vertical={false} />
          <XAxis dataKey="year" fontSize={12} tickFormatter={(y: number) => String(NOW + y)} interval={max > 20 ? 9 : max > 8 ? 4 : 0} />
          <YAxis
            {...valueAxis([...points.map((p) => p.total), ...lines.map((l) => l.y)])}
            tickFormatter={formatWholeNumber}
            fontSize={12}
            width={72}
          />
          <Tooltip {...TOOLTIP} formatter={(value) => formatEuro(Number(value))} labelFormatter={(label) => String(NOW + Number(label))} />
          <Area dataKey="paid" name="eingezahlt" stackId="v" stroke="var(--line-strong)" fill="var(--surface-3)" fillOpacity={0.9} isAnimationActive={false} />
          <Area dataKey="growth" name="Wertentwicklung" stackId="v" stroke="var(--saving)" fill="var(--saving)" fillOpacity={0.3} isAnimationActive={false} />
          {lines.map((l) => (
            <ReferenceLine
              key={l.label}
              y={l.y}
              ifOverflow="extendDomain"
              stroke="var(--muted)"
              strokeDasharray="4 4"
              label={{ value: l.label, position: 'insideTopLeft', fontSize: 11 }}
            />
          ))}
        </AreaChart>
      </ResponsiveContainer>
      <div className="w-legend">
        <span style={{ '--k': 'var(--line-strong)' } as CSSProperties}>eingezahlt</span>
        <span style={{ '--k': 'var(--saving)' } as CSSProperties}>Wertentwicklung</span>
      </div>
    </div>
  )
}
