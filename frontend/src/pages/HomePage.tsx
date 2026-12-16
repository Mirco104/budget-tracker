import { useDashboard } from '../api/dashboard'
import { useWealth } from '../api/wealth'
import { currentMonth, formatEuro, formatMonthName } from '../format'
import { ROUTES } from '../router'
import { PageHeader } from '../components/ui/PageHeader'
import { ProgressBar } from '../components/ui/ProgressBar'
import { Loading } from '../components/ui/Loading'

/** Section 28: the start page "Meine Finanzen" with one card per area and what was saved this month. */
export function HomePage() {
  const month = currentMonth()
  const dashboard = useDashboard(month)
  const wealth = useWealth()
  const data = dashboard.data
  const expenses = data?.expenses
  const share = expenses && expenses.target > 0 ? expenses.actual / expenses.target : 0
  const saving = data?.saving

  return (
    <section>
      <PageHeader title="Meine Finanzen" />
      <div className="home">
        <a className="card home-card" href={ROUTES.overview}>
          <span className="home-card-head">
            <strong>Budget {formatMonthName(month)}</strong>
            <span className="badge">Plan und Ist</span>
          </span>
          {dashboard.isPending && <Loading text="Lade Budget …" />}
          {data && (
            <>
              <span className="hint">{data.surplusLabel}</span>
              <span className="home-big">{formatEuro(data.surplus)}</span>
              {expenses && expenses.target > 0 && (
                <>
                  <ProgressBar value={share} over={share > 1} />
                  <span className="hint">
                    {formatEuro(expenses.actual)} von {formatEuro(expenses.target)} ausgegeben
                  </span>
                </>
              )}
            </>
          )}
        </a>
        <a className="card home-card" href={ROUTES.wealth}>
          <span className="home-card-head">
            <strong>Vermögen</strong>
            <span className="badge">netto</span>
          </span>
          {wealth.data ? (
            <>
              <span className="hint">Nettovermögen heute</span>
              <span className="home-big">{formatEuro(wealth.data.netWorth)}</span>
            </>
          ) : (
            <Loading text="Lade Vermögen …" />
          )}
        </a>
      </div>
      {saving && saving.actual !== undefined && (
        <div className="card home-saving">
          <strong>Diesen Monat gespart</strong>
          <span className="home-saving-value">{formatEuro(saving.actual)}</span>
          {saving.wealth !== undefined && saving.pots !== undefined && (
            <span className="hint">
              davon {formatEuro(saving.wealth)} Vermögensaufbau · {formatEuro(saving.pots)} in Rücklagen und Sparziele
            </span>
          )}
          <a href={ROUTES.savingsPlans}>Sparpläne ansehen</a>
        </div>
      )}
    </section>
  )
}
