import { useState } from 'react'
import { CartesianGrid, Legend, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { errorText } from '../../api/client'
import { useSpending } from '../../api/evaluation'
import type { IstStage, SpendingData } from '../../api/types'
import { Loading } from '../../components/ui/Loading'
import { currentMonth, formatAmount, formatDate, formatEuro, formatMonth, formatPercent, formatWholeNumber } from '../../format'
import { TOOLTIP, valueAxis } from './chart'
import { Card, NextStageHint, Tile } from './common'
import { CountedMonthsHint } from './period'
import { countedMonths, monthCount, type MonthPeriod } from './periodChoice'

const WEEKDAYS = ['Montag', 'Dienstag', 'Mittwoch', 'Donnerstag', 'Freitag', 'Samstag', 'Sonntag']
const WEEKDAYS_SHORT = ['Mo', 'Di', 'Mi', 'Do', 'Fr', 'Sa', 'So']

/** R45: the variable expenses of the chosen period. */
export function SpendingTab({ period, stage }: { period: MonthPeriod; stage: IstStage }) {
  const [chosen, setChosen] = useState<string | null>(null)
  // A compare month outside a newly chosen period falls back to the current month
  const compare = chosen !== null && chosen >= period.from && chosen <= period.to ? chosen : null
  const { data, error, isPending } = useSpending(period.from, period.to, compare)
  if (isPending) {
    return <Loading text="Lade Ausgaben …" />
  }
  if (error) {
    return <p className="error">Ausgaben konnten nicht geladen werden: {errorText(error, 'Unbekannter Fehler')}</p>
  }
  const requested = monthCount(period)
  const months = countedMonths(period, data.months)
  return (
    <>
      <CountedMonthsHint months={data.months} requested={requested} first={months[months.length - 1] ?? null} />
      {data.months > 0 && data.count === 0 && <p className="hint">In diesem Zeitraum gibt es keine variablen Ausgaben.</p>}
      {data.months > 0 && data.count > 0 && (
        <SpendingContent data={data} stage={stage} months={months} compare={compare} onCompare={setChosen} />
      )}
      {stage === 3 && <NextStageHint stage={stage} />}
    </>
  )
}

function SpendingContent({ data, stage, months, compare, onCompare }: {
  data: SpendingData
  stage: IstStage
  months: string[]
  compare: string | null
  onCompare: (month: string | null) => void
}) {
  const top = data.topWeekday
  // Bar lengths relative to the largest value, display only
  const largestCounterparty = data.counterparties[0]?.total ?? 0
  const largestWeekday = Math.max(...data.weekdays.map((w) => w.total), 0.01)
  const current = currentMonth()
  return (
    <>
      <dl className="eval-tiles">
        <Tile label="Buchungen pro Monat" value={formatWholeNumber(data.perMonth)} color="var(--plan-budget)">
          ohne Fixkosten und Umbuchungen
        </Tile>
        <Tile label="Ø pro Buchung" value={formatEuro(data.average)} color="var(--plan-budget)">
          Median {formatEuro(data.median)}
        </Tile>
        <Tile label="Teuerster Wochentag" value={top === null ? '–' : WEEKDAYS[top - 1]} color="var(--plan-fixed)">
          {top !== null && `${formatPercent(data.weekdays[top - 1].share)} deiner variablen Ausgaben`}
        </Tile>
        <Tile label="Bis zum 15. ausgegeben" value={formatPercent(data.shareUntil15)} color="var(--plan-budget)">
          der variablen Kosten eines Monats, im Schnitt
        </Tile>
      </dl>

      <Card title="Wo dein Geld hingeht" note="Die zehn Gegenseiten mit den höchsten variablen Ausgaben.">
        <table className="history eval-table" aria-label="Gegenseiten">
          <thead>
            <tr>
              <th>Gegenseite</th>
              {stage === 4 && <th className="optional" title="Die Kategorie mit den meisten Buchungen dieser Gegenseite">Kategorie</th>}
              <th className="number">Buchungen</th>
              <th className="number">Summe (€)</th>
              <th className="number">Ø pro Monat (€)</th>
              <th className="optional">Anteil</th>
            </tr>
          </thead>
          <tbody>
            {data.counterparties.map((c) => (
              <tr key={c.name}>
                <td>{c.name}</td>
                {stage === 4 && <td className="optional hint">{c.categoryName}</td>}
                <td className="number">{c.count}</td>
                <td className="number">{formatAmount(c.total)}</td>
                <td className="number">{formatAmount(c.averagePerMonth)}</td>
                <td className="optional">
                  <span className="eval-bar" aria-hidden="true">
                    <span style={{ width: `${largestCounterparty > 0 ? (c.total / largestCounterparty) * 100 : 0}%` }} />
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>

      <div className="eval-grid">
        <Card title="Nach Wochentag" note="Summe der variablen Ausgaben je Wochentag.">
          <ul className="weekdays" aria-label="Variable Ausgaben je Wochentag">
            {data.weekdays.map((w) => (
              <li key={w.day} className={w.day === top ? 'top' : undefined} title={`${WEEKDAYS[w.day - 1]}: ${formatEuro(w.total)}`}>
                <span className="weekday-share">{formatPercent(w.share)}</span>
                <span className="weekday-bar" style={{ height: `${(w.total / largestWeekday) * 120}px` }} aria-hidden="true" />
                <span>{WEEKDAYS_SHORT[w.day - 1]}</span>
              </li>
            ))}
          </ul>
        </Card>
        <Card
          title="Im Lauf des Monats"
          note="Variable Kosten aus dem Budget, aufsummiert vom 1. bis zum Monatsende, ein Monat im Vergleich zum Ø."
          action={
            <label className="field compact">
              Vergleichen mit
              <select value={compare ?? ''} onChange={(e) => onCompare(e.target.value === '' ? null : e.target.value)}>
                <option value="">{formatMonth(current)} (läuft)</option>
                {months.map((month) => (
                  <option key={month} value={month}>
                    {formatMonth(month)}
                  </option>
                ))}
              </select>
            </label>
          }
        >
          <Course data={data} />
        </Card>
      </div>

      <Card title="Größte Einzelausgaben" note="Ohne Fixkosten. Gut, um Ausreißer zu erkennen.">
        <table className="history date-first" aria-label="Größte Einzelausgaben">
          <tbody>
            {data.largest.map((e) => (
              <tr key={e.id}>
                <td className="nowrap hint">{formatDate(e.date)}</td>
                <td>
                  {e.counterparty}
                  {stage === 4 && <span className="row-note">{e.categoryName ?? 'Ohne Kategorie'}</span>}
                </td>
                <td className="number">{formatEuro(e.amount)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </>
  )
}

/** R45: the Ø until day d and the compare month, with the sum of its budgets as a dashed line. */
function Course({ data }: { data: SpendingData }) {
  const course = data.course
  const name = `${formatMonth(course.month)}${course.running ? ' bis heute' : ''}`
  return (
    <div className="history-chart small" role="img" aria-label={`Diagramm variable Kosten aus dem Budget im Lauf des Monats, Ø und ${name}`}>
      <ResponsiveContainer width="100%" height={200}>
        <LineChart data={course.days} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid strokeDasharray="3 3" vertical={false} />
          <XAxis dataKey="day" fontSize={12} ticks={[1, 5, 10, 15, 20, 25, 30]} interval={0} />
          <YAxis
            {...valueAxis([...course.days.flatMap((d) => [d.average, d.compare]), course.budgets])}
            tickFormatter={formatWholeNumber}
            fontSize={12}
            width={56}
          />
          <Tooltip {...TOOLTIP} formatter={(value) => formatEuro(Number(value))} labelFormatter={(label) => `${label}. Tag`} />
          <Legend itemSorter={null} />
          <Line dataKey="average" name="Ø der Monate" stroke="var(--plan-rest)" strokeWidth={2} strokeDasharray="6 3" dot={false} />
          <Line dataKey="compare" name={name} stroke="var(--plan-budget)" strokeWidth={2} dot={false} />
          {course.budgets !== null && course.budgets > 0 && (
            <ReferenceLine
              y={course.budgets}
              ifOverflow="extendDomain"
              stroke="var(--muted)"
              strokeDasharray="4 4"
              label={{ value: 'Summe der Budgets', position: 'insideTopRight', fontSize: 11, fill: 'var(--muted)' }}
            />
          )}
        </LineChart>
      </ResponsiveContainer>
    </div>
  )
}
