import type { ReactNode } from 'react'
import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import type { EvaluationData, Insight, IstStage, PlanArea } from '../../api/types'
import { FlowSankey, type SankeyGroup } from '../../components/PlanSankey'
import { InfoTip } from '../../components/ui/InfoTip'
import {
  formatAmount,
  formatDate,
  formatEuro,
  formatMonth,
  formatMonthShort,
  formatPercent,
  formatWholeNumber,
  shiftMonth,
} from '../../format'
import { TOOLTIP, valueAxis } from './chart'
import { ROUTES } from '../../router'
import { Card, MonthLabel, Tile } from './common'

/** R43, R44: the Rückblick of the chosen period. */
export function HistoryTab({ data, stage }: { data: EvaluationData; stage: IstStage }) {
  const a = data.averages
  if (a === null) {
    return null
  }
  const previous = data.previous
  const first = data.history[0].month
  const last = data.history[data.history.length - 1].month
  return (
    <>
      <dl className="eval-tiles">
        <Tile label="Ø Einnahmen" value={formatEuro(a.income)} color="var(--income)">
          <Change value={previous?.changes.income ?? null} months={previous?.months ?? 0} badWhen="down" />
        </Tile>
        <Tile label="Ø Ausgaben" value={formatEuro(a.expenses)} color="var(--chart-expense)">
          <Change value={previous?.changes.expenses ?? null} months={previous?.months ?? 0} badWhen="up" />
        </Tile>
        <Tile label="Ø gespart" value={formatEuro(a.saving)} color="var(--saving)">
          {a.savingRate !== null && `Sparquote ${formatPercent(a.savingRate)}`}
          {previous?.averages.savingRate != null &&
            ` · in ${monthsBefore(previous.months)} ${formatPercent(previous.averages.savingRate)}`}
        </Tile>
        <Tile label="Ø übrig" value={formatEuro(a.rest)} color="var(--plan-rest)">
          <Change value={previous?.changes.rest ?? null} months={previous?.months ?? 0} badWhen="down" />
        </Tile>
      </dl>

      <Card
        title="Dein durchschnittlicher Monat"
        note={`Ø pro Monat aus ${data.months === 1 ? '1 Monat' : `${data.months} Monaten`} (${formatMonth(first)} bis ${formatMonth(last)}), nur echte Buchungen. Den geplanten Monat zeigt die Seite Plan. ${SANKEY_NOTE[stage]}`}
      >
        <FlowSankey
          total={{ name: 'Einnahmen', value: a.income }}
          sources={data.flows.income.map((f) => ({ name: f.name, value: f.average }))}
          groups={groupsOf(data, stage)}
          label="Wohin dein Geld im Schnitt geflossen ist"
          empty="In diesem Zeitraum gibt es keine Ausgaben."
        />
      </Card>

      <MonthByMonth data={data} />

      <div className="eval-grid">
        {data.plan && <PlanAndActual data={data} stage={stage} />}
        {data.accounts.length > 0 && <Accounts data={data} />}
      </div>

      {data.insights.length > 0 && (
        <Card title="Gut zu wissen" note="Was in deinen Zahlen auffällt, aus dem gewählten Zeitraum.">
          <ul className="insights" aria-label="Gut zu wissen">
            {data.insights.map((insight) => (
              <InsightCard key={insight.type} insight={insight} />
            ))}
          </ul>
        </Card>
      )}
    </>
  )
}

const SANKEY_NOTE: Record<IstStage, string> = {
  1: '',
  2: 'Variable Kosten sind in Stufe 2 eine Summe.',
  3: 'Variable Kosten nach Gegenseite, weil Buchungen in Stufe 3 keine Kategorie haben.',
  4: 'Variable Kosten nach Kategorie.',
}

function groupsOf(data: EvaluationData, stage: IstStage): SankeyGroup[] {
  const a = data.averages!
  const groups: SankeyGroup[] = [
    {
      name: 'Fixkosten',
      kind: 'fixed',
      value: a.fixed,
      children: data.flows.fixed.map((f) => ({ name: f.name, value: f.average })),
    },
    {
      name: stage === 2 ? 'Variabel ausgegeben' : 'Variable Kosten',
      kind: 'budget',
      value: a.variable,
      children: data.flows.variable.map((f) => ({ name: f.name, value: f.average })),
    },
    { name: 'Gespart', kind: 'saving', value: a.saving, children: [] },
  ]
  if (a.rest > 0) {
    groups.push({ name: 'Übrig', kind: 'rest', value: a.rest, children: [] })
  }
  return groups
}

function monthsBefore(months: number): string {
  return months === 1 ? 'dem Monat davor' : `den ${months} Monaten davor`
}

/** R43: "+5 % ggü. den 12 Monaten davor", "gleich wie …"; nothing without a comparison. */
function Change({ value, months, badWhen }: { value: number | null; months: number; badWhen: 'up' | 'down' }) {
  if (value === null) {
    return null
  }
  if (value === 0) {
    return <>gleich wie in {monthsBefore(months)}</>
  }
  const bad = badWhen === 'up' ? value > 0 : value < 0
  return (
    <span className={bad ? 'negative' : undefined}>
      {value > 0 ? '+' : '−'}
      {Math.abs(value)} % ggü. {monthsBefore(months)}
    </span>
  )
}

/** R43: income and expenses per month as a chart, with saving and rest in the table. */
function MonthByMonth({ data }: { data: EvaluationData }) {
  const a = data.averages!
  return (
    <Card title="Monat für Monat" note="Einnahmen und Ausgaben je Monat. Fahr über einen Monat für Details.">
      <div className="history-chart" role="img" aria-label="Diagramm Einnahmen und Ausgaben je Monat">
        <ResponsiveContainer width="100%" height={220}>
          <BarChart data={data.history} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
            <CartesianGrid strokeDasharray="3 3" vertical={false} />
            <XAxis dataKey="month" tickFormatter={formatMonthShort} fontSize={12} />
            <YAxis {...valueAxis(data.history.flatMap((m) => [m.income, m.expenses]))} tickFormatter={formatWholeNumber} fontSize={12} width={56} />
            <Tooltip
              {...TOOLTIP}
              formatter={(value) => formatEuro(Number(value))}
              labelFormatter={(label) => formatMonth(String(label))}
              cursor={{ fill: 'var(--surface-3)', opacity: 0.6 }}
            />
            <Legend itemSorter={null} />
            <Bar dataKey="income" name="Einnahmen" fill="var(--chart-income)" radius={[4, 4, 0, 0]} />
            <Bar dataKey="expenses" name="Ausgaben" fill="var(--chart-expense)" radius={[4, 4, 0, 0]} />
          </BarChart>
        </ResponsiveContainer>
      </div>
      <details className="eval-details">
        <summary>Als Tabelle</summary>
        <table className="history" aria-label="Monat für Monat">
          <thead>
            <tr>
              <th>Monat</th>
              <th className="number">Einnahmen (€)</th>
              <th className="number">Ausgaben (€)</th>
              <th className="number">Gespart (€)</th>
              <th className="number">Übrig (€)</th>
            </tr>
          </thead>
          <tbody>
            {data.history.map((m) => (
              <tr key={m.month}>
                <th scope="row">
                  <MonthLabel month={m.month} />
                </th>
                <td className="number">{formatAmount(m.income)}</td>
                <td className="number">{formatAmount(m.expenses)}</td>
                <td className="number">{formatAmount(m.saving)}</td>
                <td className={`number${m.rest < 0 ? ' negative' : ''}`}>{formatAmount(m.rest)}</td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr>
              <th scope="row">Ø</th>
              <td className="number">{formatAmount(a.income)}</td>
              <td className="number">{formatAmount(a.expenses)}</td>
              <td className="number">{formatAmount(a.saving)}</td>
              <td className={`number${a.rest < 0 ? ' negative' : ''}`}>{formatAmount(a.rest)}</td>
            </tr>
          </tfoot>
        </table>
      </details>
    </Card>
  )
}

/** R43: per area the Ø plan of the months and the Ø actual; a missed area in orange. */
function PlanAndActual({ data, stage }: { data: EvaluationData; stage: IstStage }) {
  const plan = data.plan!
  const n = data.months
  const rows: { label: string; area: PlanArea; color: string; text: string; higherIsBetter: boolean }[] = [
    { label: 'Einnahmen', area: plan.income, color: 'var(--income)', text: 'mindestens wie geplant', higherIsBetter: true },
    { label: 'Fixkosten', area: plan.fixed, color: 'var(--plan-fixed)', text: 'im Plan', higherIsBetter: false },
    {
      label: stage === 2 ? 'Variabel ausgegeben' : 'Variable Kosten',
      area: plan.variable,
      color: 'var(--plan-budget)',
      text: 'unter den Budgets',
      higherIsBetter: false,
    },
    { label: 'Sparen', area: plan.saving, color: 'var(--saving)', text: 'wie geplant gespart', higherIsBetter: true },
  ]
  // Without any plan there is nothing to compare: a hint instead of rows with "Plan 0,00 €"
  if (rows.every(({ area }) => area.plan === 0)) {
    return (
      <Card title="Plan und Ist" note="Wie nah du im Schnitt an deinem Plan liegst.">
        <p className="hint">
          In diesem Zeitraum war noch nichts geplant. Sobald du in der <a href={ROUTES.planning}>Planung</a> Einkommen
          und Kosten einträgst, siehst du hier, wie nah du daran liegst.
        </p>
      </Card>
    )
  }
  return (
    <Card title="Plan und Ist" note="Wie nah du im Schnitt an deinem Plan liegst.">
      <ul className="plan-actual">
        {rows.map(({ label, area, color, text, higherIsBetter }) => {
          // Bar lengths relative to the larger of both values, display only
          const max = Math.max(area.plan, area.actual, 0.01)
          return (
            <li key={label}>
              <div>
                <strong>{label}</strong>
                <span className="row-note">
                  {area.monthsInPlan} von {n} Monaten {text}
                </span>
              </div>
              <div className="plan-actual-bars" aria-hidden="true">
                <span className="eval-bar plan">
                  <span style={{ width: `${(area.plan / max) * 100}%` }} />
                </span>
                <span className="eval-bar">
                  <span
                    style={{
                      width: `${(area.actual / max) * 100}%`,
                      background: area.missed ? 'var(--warn)' : color,
                    }}
                  />
                </span>
              </div>
              <div className="plan-actual-value">
                <span className={area.missed ? 'negative' : undefined}>Ø {formatEuro(area.actual)}</span>
                <span className="row-note">Plan {formatEuro(area.plan)}</span>
                {area.missed && (
                  <span className="row-note negative">
                    {formatEuro(area.difference)} {higherIsBetter ? 'unter' : 'über'} Plan
                  </span>
                )}
              </div>
            </li>
          )
        })}
      </ul>
      <p className="eval-legend">
        <span>
          <i style={{ background: 'var(--plan-rest)' }} />
          Plan, Ø der Monate
        </span>
        <span>
          <i style={{ background: 'var(--ink)' }} />
          Ist, Ø pro Monat
        </span>
        <span>
          <i style={{ background: 'var(--warn)' }} />
          Plan verfehlt
        </span>
      </p>
    </Card>
  )
}

/** R43: the sum of all accounts at the end of each month and per account the change over the period. */
function Accounts({ data }: { data: EvaluationData }) {
  const first = data.history[0].month
  const last = data.history[data.history.length - 1].month
  return (
    <Card title="Dein Geld auf den Konten" note="Summe aller Konten am Monatsende.">
      <div className="history-chart small" role="img" aria-label="Diagramm Summe aller Konten am Monatsende">
        <ResponsiveContainer width="100%" height={160}>
          <LineChart data={data.history} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
            <CartesianGrid strokeDasharray="3 3" vertical={false} />
            <XAxis dataKey="month" tickFormatter={formatMonthShort} fontSize={12} />
            <YAxis {...valueAxis(data.history.map((m) => m.balance))} tickFormatter={formatWholeNumber} fontSize={12} width={56} />
            <Tooltip {...TOOLTIP} formatter={(value) => formatEuro(Number(value))} labelFormatter={(label) => formatMonth(String(label))} />
            <Line dataKey="balance" name="Summe der Konten" stroke="var(--primary)" strokeWidth={2} dot={{ r: 3 }} />
          </LineChart>
        </ResponsiveContainer>
      </div>
      <table className="history" aria-label="Konten">
        <thead>
          <tr>
            <th>Konto</th>
            <th className="number optional">Ende {formatMonthShort(shiftMonth(first, -1))}</th>
            <th className="number">Ende {formatMonthShort(last)}</th>
            <th className="number">Veränderung</th>
          </tr>
        </thead>
        <tbody>
          {data.accounts.map((account) => (
            <tr key={account.id}>
              <td>{account.name}</td>
              <td className="number nowrap optional">{formatEuro(account.start)}</td>
              <td className="number nowrap">{formatEuro(account.end)}</td>
              <td className={`number nowrap${account.change < 0 ? ' negative' : account.change > 0 ? ' positive' : ''}`}>
                {account.change > 0 ? '+' : account.change < 0 ? '−' : ''}
                {formatEuro(Math.abs(account.change))}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  )
}

interface InsightText {
  title: string
  value: ReactNode
  line: ReactNode
  note: ReactNode
  formula: string
}

/** R44: the wording of each card; the values come from the backend. */
function insightText(i: Insight): InsightText {
  const euro = (value: number | null) => formatEuro(value)
  switch (i.type) {
    case 'SAVING_RATE':
      return {
        title: 'Sparquote',
        value: formatPercent(i.share),
        line: `in ${i.count} von ${i.count2} Monaten gespart`,
        note: `Ø ${euro(i.amount)} im Monat, zusammen ${euro(i.amount2)}`,
        formula: 'Ø gespart ÷ Ø Einnahmen',
      }
    case 'FIXED_SHARE':
      return {
        title: 'Fixkosten',
        value: formatPercent(i.share),
        line: `deines Einkommens, Ø ${euro(i.amount)} im Monat`,
        note: 'fest verplant: Miete, Versicherungen, Abos und alles mit Termin',
        formula: 'Ø Fixkosten ÷ Ø Einnahmen',
      }
    case 'MOST_EXPENSIVE_MONTH':
      return {
        title: 'Teuerster Monat',
        value: i.month ? formatMonth(i.month) : '–',
        line: `${euro(i.amount)} Ausgaben`,
        note: i.month2 ? `Sparsamster: ${formatMonth(i.month2)} mit ${euro(i.amount2)}` : '',
        formula: 'Monat mit der höchsten Summe der Ausgaben',
      }
    case 'FIXED_INCREASE':
      return {
        title: 'Fixkosten gestiegen',
        value: `+${euro(i.amount)} im Monat`,
        line: risenLine(i.names, i.count ?? i.names.length),
        note: `${euro(i.amount2)} mehr im Jahr`,
        formula: 'Fixkosten im Plan des letzten Monats minus die im Plan des ersten',
      }
    case 'VARIABLE_VS_BUDGETS':
      return {
        title: 'Variabel ausgegeben',
        value: formatPercent(i.share),
        line: `deiner Budgets, Ø ${euro(i.amount)} von ${euro(i.amount2)} im Monat`,
        note: `in ${i.count} von ${i.count2} Monaten unter der Summe der Budgets`,
        formula: 'Ø variable Kosten ÷ Ø Summe der Budgets',
      }
    case 'LARGEST_EXPENSE':
      return {
        title: 'Größte Einzelausgabe',
        value: euro(i.amount),
        line: `${i.label}${i.date ? `, ${formatDate(i.date)}` : ''}`,
        note: i.names[0] ?? 'ohne Fixkosten',
        formula: 'höchste Ausgabe, die nicht fix ist',
      }
    case 'TOP_COUNTERPARTY':
      return {
        title: 'Am meisten Geld ging an',
        value: i.label,
        line: `${euro(i.amount)} in ${i.count === 1 ? '1 Buchung' : `${i.count} Buchungen`}`,
        note: `Ø ${euro(i.amount2)} pro Buchung`,
        formula: 'Gegenseite mit der höchsten Summe variabler Ausgaben',
      }
    case 'SMALL_AMOUNTS':
      return {
        title: 'Kleine Beträge unter 10 €',
        value: i.count === 1 ? '1 Buchung' : `${i.count} Buchungen`,
        line: `zusammen ${euro(i.amount)}`,
        note: `das sind ${euro(i.amount2)} im Monat`,
        formula: 'Anzahl und Summe der variablen Ausgaben unter 10 €',
      }
    case 'BIGGEST_CHANGE':
      return {
        title: 'Größte Veränderung',
        value: i.label,
        line: `${(i.amount ?? 0) >= 0 ? '+' : '−'}${euro(Math.abs(i.amount ?? 0))} pro Monat`,
        note: `gegenüber ${monthsBefore(i.count ?? 0)}`,
        formula: 'Ø pro Monat je Kategorie minus Ø der Monate davor',
      }
    case 'BUDGET_MISSED_MOST':
      return {
        title: 'Budget am häufigsten überschritten',
        value: i.label,
        line: `nur in ${i.count} von ${i.count2} Monaten im Budget`,
        note: `Budget Ø ${euro(i.amount)}, ausgegeben Ø ${euro(i.amount2)}`,
        formula: 'Kategorie mit den wenigsten Monaten im Budget',
      }
  }
}

/** E21: a long item name (e.g. from a bank import) is cut, display only. */
function shortName(name: string): string {
  return name.length > 28 ? `${name.slice(0, 27).trimEnd()}…` : name
}

/** E21: "am meisten: Miete, Handy und Strom" plus how many more rose; at most three names come from the backend. */
function risenLine(names: string[], count: number): string {
  if (names.length === 0) {
    return ''
  }
  const shown = names.map(shortName)
  const list = shown.length === 1 ? shown[0] : `${shown.slice(0, -1).join(', ')} und ${shown[shown.length - 1]}`
  const more = count - names.length
  if (more <= 0) {
    return `neu oder teurer: ${list}`
  }
  return `${count} Posten neu oder teurer, am meisten ${list}`
}

function InsightCard({ insight }: { insight: Insight }) {
  const text = insightText(insight)
  return (
    <li className="insight">
      <span className="insight-title with-info">
        {text.title}
        <InfoTip label={text.title}>{text.formula}</InfoTip>
      </span>
      <strong>{text.value}</strong>
      {text.line && <span>{text.line}</span>}
      {text.note && <span className="row-note">{text.note}</span>}
    </li>
  )
}
