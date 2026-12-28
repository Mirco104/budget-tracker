import { useEffect, useState } from 'react'
import { errorText } from '../../api/client'
import { useAssets, useDepotStates, useSavingsFlow, useSavingsPlans, type PlanRun, type SavingRate, type SavingsPlan } from '../../api/wealth'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { Toast } from '../../components/ui/Toast'
import { AsideCard } from '../../components/wealth/AsideCard'
import { DepotStateDialog } from '../../components/wealth/DepotStateDialog'
import { OnceDialog } from '../../components/wealth/OnceDialog'
import { OpenTasks } from '../../components/wealth/OpenTasks'
import { RunDialog } from '../../components/wealth/RunDialog'
import { SavingsPlanCard } from '../../components/wealth/SavingsPlanCard'
import { SavingsPlanDialog } from '../../components/wealth/SavingsPlanDialog'
import { SavingSummary, type SavingView } from '../../components/wealth/SavingSummary'
import { seriesColor } from '../../components/wealth/wealthHelpers'
import { formatEuro } from '../../format'
import { FORMER_SAVING_ROUTE, ROUTES } from '../../router'
import { useWealthLevel } from '../../useWealthLevel'
import { STATE_ACTIONS } from '../../wealthLevels'

const STORE = 'budget.saving'

/** R78, R81: how the page looks in this browser. */
interface View {
  summary: SavingView
  tasksOpen: boolean
}

const DEFAULT_VIEW: View = { summary: 'bars', tasksOpen: true }

function loadView(): View {
  try {
    const saved = JSON.parse(localStorage.getItem(STORE) ?? 'null') as Partial<View> | null
    return {
      summary: saved?.summary === 'flow' ? 'flow' : 'bars',
      tasksOpen: saved?.tasksOpen !== false,
    }
  } catch {
    return DEFAULT_VIEW
  }
}

type Open =
  | { dialog: 'plan'; plan?: SavingsPlan; rate?: SavingRate }
  | { dialog: 'run'; plan: SavingsPlan; run: PlanRun }
  | { dialog: 'once' }
  | { dialog: 'state' }

/** Section 29 (R78 to R82): what is saved in the month, invested in savings plans or set aside. */
export function SavingPage() {
  const plans = useSavingsPlans()
  const flow = useSavingsFlow()
  const assets = useAssets().data ?? []
  const states = useDepotStates().data
  const level = useWealthLevel()
  const [open, setOpen] = useState<Open | null>(null)
  const [toast, setToast] = useState<string | null>(null)
  const [view, setView] = useState(loadView)
  const list = plans.data ?? []
  const colorOf = (assetId: number) => seriesColor(Math.max(0, assets.findIndex((a) => a.id === assetId)))

  // The former address of the page shows the new one
  useEffect(() => {
    if (window.location.hash === FORMER_SAVING_ROUTE) {
      window.history.replaceState(window.history.state, '', ROUTES.saving)
    }
  }, [])

  function changeView(patch: Partial<View>) {
    const next = { ...view, ...patch }
    setView(next)
    localStorage.setItem(STORE, JSON.stringify(next))
  }

  const close = () => setOpen(null)
  const done = (message: string) => {
    setOpen(null)
    setToast(message)
  }

  return (
    <section className="w-saving">
      <PageHeader title="Sparen">
        <div className="w-head-actions">
          {level !== 'TOTAL' && (
            <button type="button" onClick={() => setOpen({ dialog: 'once' })}>
              Einmalanlage planen
            </button>
          )}
          <button type="button" className="primary" onClick={() => setOpen({ dialog: 'plan' })}>
            + Sparplan
          </button>
        </div>
      </PageHeader>
      {plans.isPending && <Loading text="Lade Sparen …" />}
      {(plans.error ?? flow.error) && (
        <p className="error">{errorText(plans.error ?? flow.error, 'Sparen konnte nicht geladen werden.')}</p>
      )}
      {flow.data && flow.data.rate > 0 && (
        <SavingSummary flow={flow.data} plans={list} colorOf={colorOf} view={view.summary} onView={(summary) => changeView({ summary })} />
      )}
      <OpenTasks
        level={level}
        plans={list}
        state={states?.due ? { lastDate: states.lastDate } : null}
        open={view.tasksOpen}
        onToggle={(tasksOpen) => tasksOpen !== view.tasksOpen && changeView({ tasksOpen })}
        onConfirm={(plan, run) => setOpen({ dialog: 'run', plan, run })}
        onState={() => setOpen({ dialog: 'state' })}
        onSplit={(plan) => setOpen({ dialog: 'plan', plan })}
        onDone={setToast}
      />
      {plans.data && (
        <>
          <div className="w-section-head">
            <h2 className="w-section">
              Investieren{' '}
              {flow.data && flow.data.plans > 0 && <span className="hint num">{formatEuro(flow.data.plans)} im Monat</span>}
            </h2>
            {/* While it is due it stands in "Noch offen" */}
            {states && states.depots.length > 0 && !states.due && (
              <button type="button" className="mini" onClick={() => setOpen({ dialog: 'state' })}>
                {STATE_ACTIONS[level]}
              </button>
            )}
          </div>
          {list.length === 0 ? (
            <div className="card empty">
              <p>Noch kein Sparplan</p>
              <button type="button" className="primary" onClick={() => setOpen({ dialog: 'plan' })}>
                + Sparplan
              </button>
            </div>
          ) : (
            list.map((plan) => (
              <SavingsPlanCard key={plan.itemKey} level={level} plan={plan} colorOf={colorOf} onEdit={() => setOpen({ dialog: 'plan', plan })} />
            ))
          )}
        </>
      )}
      {flow.data && flow.data.rateList.length + flow.data.potList.length > 0 && (
        <>
          <h2 className="w-section">
            Zur Seite legen{' '}
            <span className="hint num">{formatEuro(flow.data.aside)} im Monat</span>
          </h2>
          <AsideCard flow={flow.data} onInvest={(rate) => setOpen({ dialog: 'plan', rate })} />
        </>
      )}
      {open?.dialog === 'plan' && (
        <SavingsPlanDialog plan={open.plan} rate={open.rate} rates={flow.data?.rateList ?? []} onClose={close} onDone={done} />
      )}
      {open?.dialog === 'run' && <RunDialog plan={open.plan} run={open.run} onClose={close} onDone={done} />}
      {open?.dialog === 'once' && <OnceDialog onClose={close} onDone={done} />}
      {open?.dialog === 'state' && <DepotStateDialog level={level} onClose={close} onDone={done} />}
      {toast !== null && <Toast message={toast} onDone={() => setToast(null)} />}
    </section>
  )
}
