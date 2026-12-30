import { errorText } from '../api/client'
import { useMe } from '../api/auth'
import { useEvaluation } from '../api/evaluation'
import { useTransactionRange } from '../api/transactions'
import type { IstStage } from '../api/types'
import { Loading } from '../components/ui/Loading'
import { PageHeader } from '../components/ui/PageHeader'
import { EVALUATION_ROUTES, useEvaluationPage, type EvaluationPage as EvaluationSubPage } from '../router'
import { currentMonth } from '../format'
import { evaluationPages, evaluationStart } from '../stages'
import { CategoriesTab } from './evaluation/CategoriesTab'
import { NextStageHint } from './evaluation/common'
import { HistoryTab } from './evaluation/HistoryTab'
import { CountedMonthsHint, PeriodPicker } from './evaluation/period'
import { monthCount, usePeriodChoice, type PeriodChoice } from './evaluation/periodChoice'
import { PlanTab } from './evaluation/PlanTab'
import { SpendingTab } from './evaluation/SpendingTab'

const LABELS: Record<EvaluationSubPage, string> = {
  plan: 'Plan',
  history: 'Rückblick',
  spending: 'Ausgaben',
  categories: 'Kategorien',
}

/**
 * Auswertung per stage (R41 to R46, US46): every stage unlocks one more sub page. The period stays while switching
 * between Rückblick, Ausgaben and Kategorien; the Plan has none.
 */
export function EvaluationPage() {
  const me = useMe().data
  const chosen = useEvaluationPage()
  const period = usePeriodChoice()
  // #316: without a booking before this month there is nothing to look back on; stage 2 looks back on balances
  const available = me != null && chosen !== null && evaluationPages(me.istStage).includes(chosen)
  const range = useTransactionRange(me != null && me.istStage > 2 && !available)
  // The stage decides the sub pages; the app shell has loaded it before this page shows
  if (!me || range.isLoading) {
    return <Loading text="Lade Auswertung …" />
  }
  const stage: IstStage = me.istStage
  const pages = evaluationPages(stage)
  const first = range.data?.from ?? null
  const nothingBefore = stage > 2 && range.isSuccess && (first === null || first.slice(0, 7) >= currentMonth())
  const page = available && chosen ? chosen : nothingBefore ? 'plan' : evaluationStart(stage)
  return (
    <section className="evaluation">
      <PageHeader title="Auswertung" />
      {pages.length > 1 && (
        <nav className="subtabs" aria-label="Auswertung">
          {pages.map((target) => (
            <a key={target} href={EVALUATION_ROUTES[target]} aria-current={page === target ? 'page' : undefined}>
              {LABELS[target]}
            </a>
          ))}
        </nav>
      )}
      {page === 'plan' && <PlanTab stage={stage} />}
      {page === 'spending' && (
        <>
          <PeriodPicker choice={period} />
          {period.complete && <SpendingTab period={period.period} stage={stage} />}
        </>
      )}
      {(page === 'history' || page === 'categories') && <PeriodPage choice={period} page={page} stage={stage} />}
    </section>
  )
}

/** Rückblick and Kategorien share one request (R43, R46). */
function PeriodPage({ choice, page, stage }: { choice: PeriodChoice; page: 'history' | 'categories'; stage: IstStage }) {
  const { period, complete } = choice
  const { data, error, isPending } = useEvaluation(period.from, period.to, complete)
  return (
    <>
      <PeriodPicker choice={choice} />
      {complete && isPending && <Loading text={page === 'categories' ? 'Lade Kategorien …' : 'Lade Rückblick …'} />}
      {error && <p className="error">Auswertung konnte nicht geladen werden: {errorText(error, 'Unbekannter Fehler')}</p>}
      {complete && data && !error && (
        <>
          <CountedMonthsHint
            months={data.months}
            requested={monthCount(period)}
            first={data.history[0]?.month ?? null}
          />
          {data.months > 0 && page === 'history' && <HistoryTab data={data} stage={stage} />}
          {data.months > 0 && page === 'categories' && <CategoriesTab data={data} period={period} />}
        </>
      )}
      {page === 'history' && stage === 2 && <NextStageHint stage={stage} />}
    </>
  )
}
