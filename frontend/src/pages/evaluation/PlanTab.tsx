import { Fragment, useState } from 'react'
import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { errorText } from '../../api/client'
import { usePlanYear } from '../../api/evaluation'
import { usePlan } from '../../api/plan'
import { useReserves } from '../../api/reserves'
import type { IstStage, PlanYearData, ReserveData } from '../../api/types'
import { PlanSankey } from '../../components/PlanSankey'
import { CategoryIcon } from '../../components/ui/CategoryIcon'
import { Loading } from '../../components/ui/Loading'
import { ProgressBar } from '../../components/ui/ProgressBar'
import {
  currentMonth,
  formatAmount,
  formatDate,
  formatEuro,
  formatMonth,
  formatMonthShort,
  formatPercent,
  formatWholeNumber,
} from '../../format'
import { rhythmLabel } from '../../labels'
import { TOOLTIP, valueAxis } from './chart'
import { Card, MonthLabel, NextStageHint, Tile } from './common'

/** R42: the plan of the current month, per year, the next 12 months and the costs that do not come every month. */
export function PlanTab({ stage }: { stage: IstStage }) {
  const plan = usePlan(currentMonth())
  const year = usePlanYear()
  if (plan.isPending || year.isPending) {
    return <Loading text="Lade Plan …" />
  }
  if (plan.error || year.error) {
    return <p className="error">Plan konnte nicht geladen werden: {errorText(plan.error ?? year.error, 'Unbekannter Fehler')}</p>
  }
  const p = plan.data
  const y = year.data
  return (
    <>
      <dl className="eval-tiles">
        <Tile label="Einkommen" value={formatEuro(p.income)} color="var(--income)">
          pro Monat
        </Tile>
        <Tile label="Fixkosten" value={formatEuro(p.fixed)} color="var(--plan-fixed)">
          {y.fixedShare !== null && `${formatPercent(y.fixedShare)} vom Einkommen`}
        </Tile>
        <Tile label="Variable Kosten" value={formatEuro(p.budgets)} color="var(--plan-budget)">
          {y.budgetShare !== null && `${formatPercent(y.budgetShare)} in `}
          {y.budgetCount === 1 ? '1 Budget' : `${y.budgetCount} Budgets`}
        </Tile>
        <Tile label="Sparen" value={formatEuro(p.saving)} color="var(--saving)">
          {p.savingRate !== null && `Sparquote ${formatPercent(p.savingRate)}`}
        </Tile>
        <Tile label="Nicht verplant" value={formatEuro(p.unplanned)} color="var(--plan-rest)">
          für Sparen oder Sonstiges
        </Tile>
      </dl>
      <Card
        title="Dein Monat im Plan"
        note="Woher dein Geld kommt und wohin es gehen soll, Stand heute. Kosten, die nicht jeden Monat kommen, zählen mit ihrem Anteil pro Monat."
      >
        <PlanSankey plan={p} />
      </Card>
      <YearTable data={y} />
      <ForecastCard data={y} />
      <ReservesCard />
      {stage === 1 && <NextStageHint stage={stage} />}
    </>
  )
}

/** R42: per calculation category per month and per year; a row opens to its items. */
function YearTable({ data }: { data: PlanYearData }) {
  const [open, setOpen] = useState<Set<number>>(new Set())
  const largest = data.categories[0]?.yearly ?? 0
  function toggle(id: number) {
    const next = new Set(open)
    if (next.has(id)) {
      next.delete(id)
    } else {
      next.add(id)
    }
    setOpen(next)
  }
  return (
    <Card
      title="Dein Plan aufs Jahr gerechnet"
      note="Wofür im Jahr am meisten Geld vorgesehen ist. Klick auf eine Kategorie zeigt ihre geplanten Posten."
    >
      {data.categories.length === 0 ? (
        <p className="hint">Noch keine Ausgaben geplant.</p>
      ) : (
        <table className="history eval-table" aria-label="Plan aufs Jahr">
          <thead>
            <tr>
              <th>Kategorie</th>
              <th className="number">Im Monat (€)</th>
              <th className="number">Im Jahr (€)</th>
              <th className="optional">Anteil am Einkommen</th>
            </tr>
          </thead>
          <tbody>
            {data.categories.map((category) => {
              const expanded = open.has(category.id)
              return (
                <Fragment key={category.id}>
                  <tr className="history-month expandable" onClick={() => toggle(category.id)}>
                    <th scope="row">
                      <button type="button" aria-expanded={expanded}>
                        <span aria-hidden="true">{expanded ? '▾' : '▸'}</span>{' '}
                        <span className="history-category-name">
                          <CategoryIcon icon={category.icon ?? 'tag'} size={14} />
                          {category.name}
                        </span>
                      </button>
                      <span className="row-note">
                        {category.items.length} Posten
                      </span>
                    </th>
                    <td className="number">{formatAmount(category.monthly)}</td>
                    <td className="number">{formatAmount(category.yearly)}</td>
                    <td className="optional">
                      <span className="eval-bar" aria-hidden="true">
                        <span style={{ width: `${largest > 0 ? (category.yearly / largest) * 100 : 0}%` }} />
                      </span>
                      <span className="row-note">{formatPercent(category.share)}</span>
                    </td>
                  </tr>
                  {expanded &&
                    category.items.map((item) => (
                      <tr key={item.id} className="history-category">
                        <td>
                          {item.name}
                          <span className="row-note">
                            {formatEuro(item.amount)} {rhythmLabel(item.rhythmUnit, item.rhythmCount)}
                          </span>
                        </td>
                        <td className="number">{formatAmount(item.monthly)}</td>
                        <td className="number">{formatAmount(item.yearly)}</td>
                        <td className="optional" />
                      </tr>
                    ))}
                </Fragment>
              )
            })}
          </tbody>
          <tfoot>
            <tr>
              <th scope="row">Gesamt verplant</th>
              <td className="number">{formatAmount(data.monthly)}</td>
              <td className="number">{formatAmount(data.yearly)}</td>
              <td className="optional" />
            </tr>
          </tfoot>
        </table>
      )}
    </Card>
  )
}

/** R42: planned income and everything that goes out in each of the next 12 months. */
function ForecastCard({ data }: { data: PlanYearData }) {
  return (
    <Card
      title="Die nächsten 12 Monate"
      note="Geplante Einnahmen und alles, was rausgeht: Fixkosten an ihren Terminen, Budgets und Sparen. Die Spitzen sind Kosten, die nicht jeden Monat kommen."
    >
      {data.forecast.every((m) => m.plannedIncome === 0 && m.plannedOut === 0) ? (
        <p className="hint">Noch nichts geplant.</p>
      ) : (
        <>
          <div className="history-chart" role="img" aria-label="Diagramm geplante Einnahmen und Ausgaben der nächsten 12 Monate">
            <ResponsiveContainer width="100%" height={220}>
              <BarChart data={data.forecast} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
                <CartesianGrid strokeDasharray="3 3" vertical={false} />
                <XAxis dataKey="month" tickFormatter={formatMonthShort} fontSize={12} />
                <YAxis {...valueAxis(data.forecast.flatMap((m) => [m.plannedIncome, m.plannedOut]))} tickFormatter={formatWholeNumber} fontSize={12} width={56} />
                <Tooltip
                  {...TOOLTIP}
                  formatter={(value) => formatEuro(Number(value))}
                  labelFormatter={(label) => formatMonth(String(label))}
                  cursor={{ fill: 'var(--surface-3)', opacity: 0.6 }}
                />
                <Legend itemSorter={null} />
                <Bar dataKey="plannedIncome" name="Einnahmen" fill="var(--income)" radius={[4, 4, 0, 0]} />
                <Bar dataKey="plannedOut" name="Ausgaben und Sparen" fill="var(--plan-fixed)" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
          <details className="eval-details">
            <summary>Als Tabelle</summary>
            <table className="history" aria-label="Die nächsten 12 Monate">
              <thead>
                <tr>
                  <th>Monat</th>
                  <th className="number">Einnahmen (€)</th>
                  <th className="number">Ausgaben und Sparen (€)</th>
                </tr>
              </thead>
              <tbody>
                {data.forecast.map((m) => (
                  <tr key={m.month}>
                    <th scope="row">
                      <MonthLabel month={m.month} />
                    </th>
                    <td className="number">{formatAmount(m.plannedIncome)}</td>
                    <td className="number">{formatAmount(m.plannedOut)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </details>
        </>
      )}
    </Card>
  )
}

/** R42, P8: the reserves with the total progress and, per due month and item, amount, rate and amount set aside. */
function ReservesCard() {
  const { data, isPending, error } = useReserves()
  return (
    <Card
      title="Kosten, die nicht jeden Monat kommen"
      note="Zum Beispiel Versicherungen, Steuern oder der Urlaub. Damit das Geld da ist, wenn sie fällig sind, planst du jeden Monat einen Teil ein: die Rücklage."
    >
      {isPending && <Loading text="Lade Rücklagen …" />}
      {error && <p className="error">Rücklagen konnten nicht geladen werden: {errorText(error, 'Unbekannter Fehler')}</p>}
      {data && <Reserves data={data} />}
    </Card>
  )
}

/** R89: what the reserves of the items have; an item paid at once has none. */
function ReserveProgress({ lines }: { lines: ReserveData['reserves'] }) {
  const reserves = lines.filter((line) => line.reserve)
  if (reserves.length === 0) {
    return <span className="row-note">wird auf einmal bezahlt</span>
  }
  const saved = reserves.reduce((sum, line) => sum + line.saved, 0)
  const amount = reserves.reduce((sum, line) => sum + line.amount, 0)
  return (
    <>
      <ProgressBar value={amount > 0 ? saved / amount : 0} />
      <span className="row-note">
        {formatEuro(saved)} von {formatEuro(amount)}
      </span>
    </>
  )
}

/** The reserve items grouped by the month they are due next, in date order; a month row opens to its items. */
function Reserves({ data }: { data: ReserveData }) {
  const [open, setOpen] = useState<Set<string>>(new Set())
  function toggle(month: string) {
    const next = new Set(open)
    if (next.has(month)) {
      next.delete(month)
    } else {
      next.add(month)
    }
    setOpen(next)
  }
  const groups: { month: string; lines: ReserveData['reserves'] }[] = []
  for (const line of [...data.reserves].sort((a, b) => a.nextDate.localeCompare(b.nextDate))) {
    const month = line.nextDate.slice(0, 7)
    const group = groups.at(-1)
    if (group?.month === month) {
      group.lines.push(line)
    } else {
      groups.push({ month, lines: [line] })
    }
  }
  if (data.reserves.length === 0) {
    return (
      <p className="hint">
        Keine solchen Kosten in den nächsten 12 Monaten. Vierteljährliche, halbjährliche und jährliche Posten erscheinen
        hier.
      </p>
    )
  }
  return (
    <>
      <div className="reserve-total">
        <div>
          <strong>
            {formatEuro(data.reserveBalance)} von {formatEuro(data.reserveTotal)} in Rücklagen
          </strong>
          <span className="hint">Jeden Monat {formatEuro(data.monthlyReserve)} eingeplant</span>
        </div>
        <ProgressBar value={data.reserveTotal > 0 ? data.reserveBalance / data.reserveTotal : 0} />
      </div>
      <table className="history eval-table" aria-label="Kosten, die nicht jeden Monat kommen">
        <thead>
          <tr>
            <th>Fällig / Posten</th>
            <th className="number">Betrag (€)</th>
            <th className="number optional">Pro Monat (€)</th>
            <th className="reserve-progress">Rücklage</th>
          </tr>
        </thead>
        <tbody>
          {groups.map(({ month, lines }) => {
            const expanded = open.has(month)
            const amount = lines.reduce((sum, line) => sum + line.amount, 0)
            const monthly = lines.reduce((sum, line) => sum + line.monthly, 0)
            return (
              <Fragment key={month}>
                <tr className="history-month expandable" onClick={() => toggle(month)}>
                  <th scope="row">
                    <button type="button" aria-expanded={expanded}>
                      <span aria-hidden="true">{expanded ? '▾' : '▸'}</span> <MonthLabel month={month} />
                    </button>
                    <span className="row-note">{lines.length === 1 ? '1 Posten' : `${lines.length} Posten`}</span>
                  </th>
                  <td className="number">{formatAmount(amount)}</td>
                  <td className="number optional">{formatAmount(monthly)}</td>
                  <td className="reserve-progress">
                    <ReserveProgress lines={lines} />
                  </td>
                </tr>
                {expanded &&
                  lines.map((line) => (
                    <tr key={line.itemId} className="history-category">
                      <td>
                        {line.description}
                        <span className="row-note">
                          {rhythmLabel(line.rhythmUnit, line.rhythmCount)}, am {formatDate(line.nextDate)}
                        </span>
                      </td>
                      <td className="number">{formatAmount(line.amount)}</td>
                      <td className="number optional">{formatAmount(line.monthly)}</td>
                      <td className="reserve-progress">
                        <ReserveProgress lines={[line]} />
                      </td>
                    </tr>
                  ))}
              </Fragment>
            )
          })}
        </tbody>
      </table>
    </>
  )
}
