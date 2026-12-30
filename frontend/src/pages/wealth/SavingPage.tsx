import { useEffect, useRef, useState } from 'react'
import { useMe } from '../../api/auth'
import { useCategories } from '../../api/categories'
import { errorText } from '../../api/client'
import { useSavingGoals } from '../../api/goals'
import { usePotAccounts } from '../../api/pots'
import { useAssets, useDepotStates, useSavingsFlow, useSavingsPlans, type PlanRun, type SavingsPlan } from '../../api/wealth'
import { SavingGoalDialog } from '../../components/SavingGoalDialog'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { Toast } from '../../components/ui/Toast'
import { DepotStateDialog } from '../../components/wealth/DepotStateDialog'
import { GoalCards, NoGoals } from '../../components/wealth/GoalCards'
import { GoalDetailsDialog, GoalStandDialog } from '../../components/wealth/GoalDetails'
import { MoneyPlaces } from '../../components/wealth/MoneyPlaces'
import { OnceDialog } from '../../components/wealth/OnceDialog'
import { OpenTasks } from '../../components/wealth/OpenTasks'
import { ReservesCard } from '../../components/wealth/ReservesCard'
import { RunDialog } from '../../components/wealth/RunDialog'
import { SavingsPlanCard } from '../../components/wealth/SavingsPlanCard'
import { SavingsPlanDialog } from '../../components/wealth/SavingsPlanDialog'
import { SavingSummary, type SavingView } from '../../components/wealth/SavingSummary'
import { seriesColor } from '../../components/wealth/wealthHelpers'
import { useGoalRates } from '../../components/wealth/useGoalRates'
import { useBookingDialog } from '../../components/useBookingDialog'
import { currentMonth, formatEuro, todayIso } from '../../format'
import { FORMER_SAVING_ROUTE, ROUTES } from '../../router'
import { hiddenPages } from '../../stages'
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
      summary: saved?.summary === 'flow' || saved?.summary === 'pie' ? saved.summary : 'bars',
      tasksOpen: saved?.tasksOpen !== false,
    }
  } catch {
    return DEFAULT_VIEW
  }
}

type Open =
  | { dialog: 'plan'; plan?: SavingsPlan }
  | { dialog: 'run'; plan: SavingsPlan; run: PlanRun }
  | { dialog: 'once' }
  | { dialog: 'state' }
  | { dialog: 'newGoal'; name?: string }
  | { dialog: 'goal' | 'goalStand' | 'goalEdit'; goalId: number }

/** Section 29 (R78 to R82) and 30 (R87 to R96): what is saved in the month, invested or set aside, and where it lies. */
export function SavingPage() {
  const plans = useSavingsPlans()
  const flow = useSavingsFlow()
  const goals = useSavingGoals()
  const places = usePotAccounts()
  const goalRates = useGoalRates()
  const assets = useAssets().data ?? []
  const booking = useBookingDialog({ categories: useCategories(currentMonth()).data, defaultDate: todayIso() })
  const newGoal = useRef<HTMLButtonElement>(null)
  const states = useDepotStates().data
  const level = useWealthLevel()
  // Stage 1 has no page Transaktionen, so nothing is booked there
  const bookings = !hiddenPages(useMe().data?.istStage ?? 4).includes('transactions')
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

  const goalList = goals.data ?? []
  const goalColor = (id: number) => seriesColor(Math.max(0, goalList.findIndex((g) => g.id === id)))
  const openGoal = open !== null && 'goalId' in open ? goalList.find((g) => g.id === open.goalId) : undefined
  const error = plans.error ?? flow.error ?? goals.error ?? places.error

  return (
    <section className="w-saving">
      <PageHeader title="Sparen">
        {level !== 'TOTAL' && (
          <button type="button" onClick={() => setOpen({ dialog: 'once' })}>
            Einmalanlage planen
          </button>
        )}
      </PageHeader>
      {plans.isPending && <Loading text="Lade Sparen …" />}
      {error && <p className="error">{errorText(error, 'Sparen konnte nicht geladen werden.')}</p>}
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
            <span className="goal-actions">
              {/* While it is due it stands in "Noch offen" */}
              {states && states.depots.length > 0 && !states.due && (
                <button type="button" onClick={() => setOpen({ dialog: 'state' })}>
                  {STATE_ACTIONS[level]}
                </button>
              )}
              {list.length > 0 && (
                <button type="button" onClick={() => setOpen({ dialog: 'plan' })}>
                  + Sparplan
                </button>
              )}
            </span>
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
      {goals.data && (
        <>
          <div className="w-section-head">
            <h2 className="w-section">
              Sparziele{' '}
              {flow.data && flow.data.goals > 0 && <span className="hint num">{formatEuro(flow.data.goals)} im Monat</span>}
            </h2>
            <button ref={newGoal} type="button" onClick={() => setOpen({ dialog: 'newGoal' })}>
              + Sparziel
            </button>
          </div>
          {goalList.length === 0 ? (
            <NoGoals onCreate={(name) => setOpen({ dialog: 'newGoal', name })} />
          ) : (
            <GoalCards goals={goalList} onOpen={(goal) => setOpen({ dialog: 'goal', goalId: goal.id })} />
          )}
        </>
      )}
      {flow.data && flow.data.reserveList.length > 0 && (
        <>
          <div className="w-section-head">
            <h2 className="w-section">
              Rücklagen <span className="hint num">{formatEuro(flow.data.reserves)} im Monat</span>
            </h2>
          </div>
          <ReservesCard reserves={flow.data.reserveList} />
        </>
      )}
      {places.data && places.data.length > 0 && (
        <>
          <h2 className="w-section">Wo das Geld liegt</h2>
          <MoneyPlaces accounts={places.data} colorOf={goalColor} onDone={setToast} />
        </>
      )}
      {open?.dialog === 'plan' && goalRates && <SavingsPlanDialog plan={open.plan} rates={goalRates} onClose={close} onDone={done} />}
      {open?.dialog === 'newGoal' && (
        <SavingGoalDialog goal={null} initialName={open.name} onClose={close} onSaved={(_, message) => done(message)} />
      )}
      {openGoal && open?.dialog === 'goal' && (
        <GoalDetailsDialog
          goal={openGoal}
          onPay={
            bookings
              ? () => {
                  close()
                  booking.openPayment(openGoal.id)
                }
              : undefined
          }
          onStand={() => setOpen({ dialog: 'goalStand', goalId: openGoal.id })}
          onEdit={() => setOpen({ dialog: 'goalEdit', goalId: openGoal.id })}
          onClose={close}
        />
      )}
      {openGoal && open?.dialog === 'goalStand' && <GoalStandDialog goal={openGoal} onClose={close} onDone={done} />}
      {openGoal && open?.dialog === 'goalEdit' && (
        <SavingGoalDialog
          goal={openGoal}
          onClose={close}
          onSaved={(_, message) => done(message)}
          onDeleted={(message) => {
            done(message)
            // Its card is gone, so the focus cannot go back there
            newGoal.current?.focus()
          }}
        />
      )}
      {booking.element}
      {open?.dialog === 'run' && <RunDialog plan={open.plan} run={open.run} onClose={close} onDone={done} />}
      {open?.dialog === 'once' && <OnceDialog onClose={close} onDone={done} />}
      {open?.dialog === 'state' && <DepotStateDialog level={level} onClose={close} onDone={done} />}
      {toast !== null && <Toast message={toast} onDone={() => setToast(null)} />}
    </section>
  )
}
