import { Fragment, useState } from 'react'
import {
  Bar,
  CartesianGrid,
  Cell,
  ComposedChart,
  Line,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { errorText } from '../../api/client'
import { useCategoryBookings } from '../../api/evaluation'
import type { EvaluationCategory, EvaluationData } from '../../api/types'
import { CategoryIcon } from '../../components/ui/CategoryIcon'
import { Loading } from '../../components/ui/Loading'
import { Segmented } from '../../components/ui/Segmented'
import { formatAmount, formatDate, formatEuro, formatMonth, formatMonthShort, formatWholeNumber } from '../../format'
import { transactionsPeriodHref } from '../../router'
import { Card } from './common'
import type { MonthPeriod } from './periodChoice'

type Side = 'expense' | 'income'

// R37: the row "Ohne Kategorie" has no id
function keyOf(line: { id: number | null }): string {
  return line.id === null ? 'without' : String(line.id)
}

/** R34, R46: every calculation category of the period; a row opens to its numbers, its months and its bookings. */
export function CategoriesTab({ data, period }: { data: EvaluationData; period: MonthPeriod }) {
  const [side, setSide] = useState<Side>('expense')
  const [open, setOpen] = useState<string | null>(null)
  const lines = side === 'expense' ? data.expenses : data.income
  // Bar length relative to the largest category, display only
  const largest = lines[0]?.total ?? 0
  const total = lines.reduce((sum, line) => sum + line.total, 0)
  const n = data.months
  const columns = side === 'expense' ? 6 : 5
  return (
    <Card
      title={side === 'expense' ? 'Ausgaben je Kategorie' : 'Einnahmen je Kategorie'}
      note={`${n === 1 ? '1 Monat' : `${n} Monate`} · Fixkosten und variable Kosten zusammen · Unterkategorien zählen bei ihrer Kategorie mit · Klick auf eine Kategorie zeigt sie im Detail`}
      action={
        <Segmented
          label="Art"
          options={[
            { value: 'expense', label: 'Ausgaben' },
            { value: 'income', label: 'Einnahmen' },
          ]}
          value={side}
          onChange={(next) => {
            setSide(next)
            setOpen(null)
          }}
        />
      }
    >
      {lines.length === 0 ? (
        <p className="hint">In diesem Zeitraum gibt es keine {side === 'expense' ? 'Ausgaben' : 'Einnahmen'}.</p>
      ) : (
        <table className="history eval-table" aria-label="Kategorien">
          <thead>
            <tr>
              <th>Kategorie</th>
              <th className="number">Summe (€)</th>
              <th className="number">Ø pro Monat (€)</th>
              <th className="optional">Anteil</th>
              <th className="number optional" title="Ø pro Monat ggü. dem Ø der gleich vielen Monate davor">
                ggü. davor
              </th>
              {side === 'expense' && <th className="number optional">im Budget</th>}
            </tr>
          </thead>
          <tbody>
            {lines.map((line) => {
              const key = keyOf(line)
              const expanded = open === key
              return (
                <Fragment key={key}>
                  <tr className="history-month expandable" onClick={() => setOpen(expanded ? null : key)}>
                    <th scope="row">
                      <button type="button" aria-expanded={expanded}>
                        <span aria-hidden="true">{expanded ? '▾' : '▸'}</span>{' '}
                        <span className="history-category-name">
                          <CategoryIcon icon={line.icon ?? 'tag'} size={14} />
                          {line.name}
                        </span>
                      </button>
                      <span className="row-note">
                        in {line.monthsWithAmount} von {n} Monaten
                      </span>
                    </th>
                    <td className="number">{formatAmount(line.total)}</td>
                    <td className="number">{formatAmount(line.average)}</td>
                    <td className="optional">
                      <span className={`eval-bar${side === 'income' ? ' income' : ''}`} aria-hidden="true">
                        <span style={{ width: `${largest > 0 ? (line.total / largest) * 100 : 0}%` }} />
                      </span>
                    </td>
                    <td className="number optional">
                      <ChangeCell value={line.change} warnWhenUp={side === 'expense'} />
                    </td>
                    {side === 'expense' && (
                      <td className="number optional">
                        {line.budgetMonths === null ? '–' : `${line.budgetMonths}/${line.monthsWithBudget}`}
                      </td>
                    )}
                  </tr>
                  {expanded && (
                    <tr className="category-detail-row">
                      <td colSpan={columns}>
                        <CategoryDetail line={line} side={side} period={period} />
                      </td>
                    </tr>
                  )}
                </Fragment>
              )
            })}
          </tbody>
          <tfoot>
            <tr>
              <th scope="row">Gesamt</th>
              <td className="number">{formatAmount(total)}</td>
              <td className="number">
                {formatAmount(side === 'expense' ? (data.averages?.expenses ?? null) : (data.averages?.income ?? null))}
              </td>
              <td className="optional" />
              <td className="optional" />
              {side === 'expense' && <td className="optional" />}
            </tr>
          </tfoot>
        </table>
      )}
    </Card>
  )
}

function ChangeCell({ value, warnWhenUp }: { value: number | null; warnWhenUp: boolean }) {
  if (value === null) {
    return <>–</>
  }
  if (value === 0) {
    return <>gleich</>
  }
  return (
    <span className={warnWhenUp && value > 0 ? 'negative' : undefined}>
      {value > 0 ? '+' : '−'}
      {Math.abs(value)} %
    </span>
  )
}

/** R46: the expanded row with its numbers, its months against the Ø and the budget, and its newest bookings. */
function CategoryDetail({ line, side, period }: { line: EvaluationCategory; side: Side; period: MonthPeriod }) {
  // Picking the highest and lowest month of the list is display only
  const highest = line.months.reduce((a, b) => (b.amount > a.amount ? b : a), line.months[0])
  const lowest = line.months.reduce((a, b) => (b.amount < a.amount ? b : a), line.months[0])
  return (
    <div className="category-detail">
      <dl className="category-stats">
        <div>
          <dt>Ø pro Monat</dt>
          <dd>{formatEuro(line.average)}</dd>
        </div>
        <div>
          <dt>Höchster Monat</dt>
          <dd>
            {formatEuro(highest.amount)} · {formatMonthShort(highest.month)}
          </dd>
        </div>
        <div>
          <dt>Niedrigster Monat</dt>
          <dd>
            {formatEuro(lowest.amount)} · {formatMonthShort(lowest.month)}
          </dd>
        </div>
        {line.budgetMonths !== null && (
          <div>
            <dt>Im Budget</dt>
            <dd>
              {line.budgetMonths} von {line.monthsWithBudget} Monaten
            </dd>
          </div>
        )}
        {side === 'expense' && line.averageFixed !== null && (
          <div>
            <dt>Davon fix</dt>
            <dd>Ø {formatEuro(line.averageFixed)}</dd>
          </div>
        )}
      </dl>
      <CategoryChart line={line} />
      <Bookings line={line} side={side} period={period} />
    </div>
  )
}

function CategoryChart({ line }: { line: EvaluationCategory }) {
  const withBudget = line.months.some((m) => m.budget !== null)
  return (
    <div className="history-chart small" role="img" aria-label={`Diagramm ${line.name} je Monat`}>
      <ResponsiveContainer width="100%" height={180}>
        <ComposedChart data={line.months} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid strokeDasharray="3 3" vertical={false} />
          <XAxis dataKey="month" tickFormatter={formatMonthShort} fontSize={12} />
          <YAxis tickFormatter={formatWholeNumber} fontSize={12} width={56} />
          <Tooltip formatter={(value) => formatEuro(Number(value))} labelFormatter={(label) => formatMonth(String(label))} />
          <Bar dataKey="amount" name="Betrag" radius={[4, 4, 0, 0]}>
            {line.months.map((m) => (
              <Cell
                key={m.month}
                // R46: a month whose variable part is over its budget in orange
                fill={m.budget !== null && m.variable !== null && m.variable > m.budget ? 'var(--warn)' : 'var(--plan-budget)'}
              />
            ))}
          </Bar>
          {withBudget && (
            <Line type="stepAfter" dataKey="budget" name="Budget" stroke="var(--plan-fixed)" strokeDasharray="4 4" dot={false} connectNulls={false} />
          )}
          <ReferenceLine y={line.average} stroke="var(--muted)" label={{ value: 'Ø', position: 'insideTopLeft', fontSize: 11 }} />
        </ComposedChart>
      </ResponsiveContainer>
      <p className="eval-legend">
        <span>
          <i style={{ background: 'var(--plan-budget)' }} />
          Betrag im Monat
        </span>
        {withBudget && (
          <>
            <span>
              <i style={{ background: 'var(--warn)' }} />
              variabler Teil über dem Budget
            </span>
            <span>– – Budget</span>
          </>
        )}
        <span>— Ø pro Monat</span>
      </p>
    </div>
  )
}

function Bookings({ line, side, period }: { line: EvaluationCategory; side: Side; period: MonthPeriod }) {
  const { data, isPending, error } = useCategoryBookings(period.from, period.to, line.id, side)
  if (isPending) {
    return <Loading text="Lade Buchungen …" />
  }
  if (error) {
    return <p className="error">Buchungen konnten nicht geladen werden: {errorText(error, 'Unbekannter Fehler')}</p>
  }
  // The counted months end with "Bis"; the list starts with the first counted month
  const first = line.months[0]?.month ?? period.from
  const lastDay = new Date(Number(period.to.slice(0, 4)), Number(period.to.slice(5)), 0).getDate()
  return (
    <>
      <h4 className="category-bookings-title">
        Buchungen <span className="hint">{data.count} im Zeitraum, neueste zuerst</span>
      </h4>
      <table className="history" aria-label={`Buchungen ${line.name}`}>
        <tbody>
          {data.bookings.map((b) => (
            <tr key={b.id}>
              <td className="nowrap hint">{formatDate(b.date)}</td>
              <td>
                {b.counterparty || b.description}
                {b.fix && <span className="badge">fix</span>}
              </td>
              <td className="number">{formatEuro(b.amount)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {data.count > data.bookings.length && (
        <a className="more-link" href={transactionsPeriodHref(`${first}-01`, `${period.to}-${String(lastDay).padStart(2, '0')}`)}>
          Alle {data.count} Buchungen in Transaktionen ansehen →
        </a>
      )}
    </>
  )
}
