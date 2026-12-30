import type { AccountForecast } from '../../api/types'
import { formatEuro, formatMonthName } from '../../format'

/** R100: all accounts today, at the end of the month and what is free of it; the same numbers on Konten and Meine Finanzen. */
export function ForecastTotals({ data }: { data: AccountForecast }) {
  const { today, monthEnd, free, accounts, missing } = data.total
  const numbers: [string, number][] = [
    ['Alle Konten heute', today],
    [`Ende ${formatMonthName(data.month)}, voraussichtlich`, monthEnd],
    ['Davon frei', free],
  ]
  return (
    <div className="forecast-totals">
      {accounts > 0 &&
        numbers.map(([label, value]) => (
          <div key={label}>
            <span className="hint">{label}</span>
            <b className={value < 0 ? 'num neg' : 'num'}>{formatEuro(value)}</b>
          </div>
        ))}
      {/* R110: they are not in the sums */}
      {missing > 0 && (
        <span className="hint forecast-missing">
          {missing === 1 ? '1 Kontostand fehlt' : `${missing} Kontostände fehlen`}
        </span>
      )}
    </div>
  )
}
