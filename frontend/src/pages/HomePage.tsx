import { useDashboard } from '../api/dashboard'
import { Area, AreaChart, ResponsiveContainer, YAxis } from 'recharts'
import { useAccountForecast } from '../api/accounts'
import { errorText } from '../api/client'
import { useWealth, useWealthHistory } from '../api/wealth'
import { currentMonth, formatEuro, formatMonthName, formatSigned } from '../format'
import { ROUTES } from '../router'
import { ForecastTotals } from '../components/accounts/ForecastTotals'
import { PageHeader } from '../components/ui/PageHeader'
import { ProgressBar } from '../components/ui/ProgressBar'
import { Loading } from '../components/ui/Loading'
import { MissingBalances } from '../components/MissingBalances'

/** Section 28: the start page "Meine Finanzen" with one card per area and what was saved this month. */
export function HomePage() {
  const month = currentMonth()
  const dashboard = useDashboard(month)
  const wealth = useWealth()
  const forecast = useAccountForecast()
  const accounts = forecast.data
  const history = useWealthHistory('YTD', true).data
  const data = dashboard.data
  // The same sum as "Gesamt" on the Übersicht: what the budget pays, without what saving goals and reserves paid (R92)
  const budget = data ? (data.budget ?? data.expenses) : undefined
  const over = budget !== undefined && budget.difference < 0
  const saving = data?.saving

  return (
    <section>
      <PageHeader title="Meine Finanzen" />
      <div className="home">
        {forecast.error && !accounts && (
          <div className="card home-card">
            <strong>Konten</strong>
            <span className="error">{errorText(forecast.error, 'Die Konten konnten nicht geladen werden.')}</span>
          </div>
        )}
        {/* R100: the same three numbers as on Konten */}
        {accounts && accounts.total.accounts + accounts.total.missing > 0 && (
          <a className="card home-card home-accounts" href={ROUTES.accounts} aria-label="Konten">
            <ForecastTotals data={accounts} />
          </a>
        )}
        <a className="card home-card" href={ROUTES.overview}>
          <span className="home-card-head">
            <strong>Budget {formatMonthName(month)}</strong>
            <span className="badge">Plan und Ist</span>
          </span>
          {dashboard.isPending && <Loading text="Lade Budget …" />}
          {dashboard.error && !data && <span className="error">{errorText(dashboard.error, 'Das Budget konnte nicht geladen werden.')}</span>}
          {data && (
            <>
              {budget && budget.target > 0 ? (
                <>
                  <span className="hint">{over ? 'Über dem Budget' : 'Noch im Budget'}</span>
                  <span className="home-big">{formatEuro(Math.abs(budget.difference))}</span>
                  <ProgressBar value={budget.actual / budget.target} over={over} />
                  <span className="hint">
                    {formatEuro(budget.actual)} von {formatEuro(budget.target)}
                  </span>
                </>
              ) : (
                <span className="hint">Noch kein Budget geplant</span>
              )}
            </>
          )}
        </a>
        <div className="card home-card">
          <a href={ROUTES.wealth}>
            <span className="home-card-head">
              <strong>Vermögen</strong>
              <span className="badge">netto</span>
            </span>
            {wealth.data ? (
              <>
                <span className="hint">Nettovermögen heute</span>
                <span className="home-big">{formatEuro(wealth.data.netWorth)}</span>
                {history && history.points.length > 1 && (
                  <>
                    <div className="home-spark" aria-hidden="true">
                      <ResponsiveContainer width="100%" height={48}>
                        <AreaChart data={history.points} margin={{ top: 4, right: 0, bottom: 0, left: 0 }}>
                          <YAxis hide domain={['auto', 'auto']} />
                          <Area dataKey="value" stroke="var(--saving)" fill="var(--saving)" fillOpacity={0.15} strokeWidth={2} isAnimationActive={false} />
                        </AreaChart>
                      </ResponsiveContainer>
                    </div>
                    <span className="hint">
                      Wertentwicklung seit Jahresbeginn{' '}
                      <strong className={history.performance < 0 ? 'neg' : 'pos'}>{formatSigned(history.performance)}</strong>
                    </span>
                  </>
                )}
              </>
            ) : wealth.error ? (
              <span className="error">{errorText(wealth.error, 'Das Vermögen konnte nicht geladen werden.')}</span>
            ) : (
              <Loading text="Lade Vermögen …" />
            )}
          </a>
          <MissingBalances />
        </div>
      </div>
      {saving && (
        <div className="card home-saving">
          <strong>Diesen Monat gespart</strong>
          <span className="home-saving-value">{formatEuro(saving.actual)}</span>
          {saving.reserves > 0 && <span className="hint">{formatEuro(saving.reserves)} für Rücklagen eingeplant</span>}
          <a href={ROUTES.saving}>Sparen ansehen</a>
        </div>
      )}
    </section>
  )
}
