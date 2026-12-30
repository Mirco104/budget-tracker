import { useEffect, useState, type ReactNode } from 'react'
import { useChangeWealthSetup } from '../../api/account'
import { errorText } from '../../api/client'
import type { Me } from '../../api/types'
import { useAccounts } from '../../api/accounts'
import { useSetupBalances } from '../../components/useSetupBalances'
import { useDepotStates, useTax, useWealth } from '../../api/wealth'
import { SetupLead, SetupOutline, SetupStepper } from '../../components/SetupParts'
import { ErrorMessage } from '../../components/ui/ErrorMessage'
import { Icon } from '../../components/ui/Icon'
import { Loading } from '../../components/ui/Loading'
import { useOneAtATime } from '../../components/wealth/useOneAtATime'
import { useSetupTax, useSetupTotals } from '../../components/wealth/useSetupInput'
import { WealthIcon } from '../../components/wealth/WealthUi'
import { ROUTES, useHash } from '../../router'
import { AssetsStep, DepotsStep, DoneStep, LevelStep, PlansStep, TaxStep, ThingsStep } from './WealthSetupSteps'

type StepKey = 'start' | 'genauigkeit' | 'depots' | 'anlagen' | 'sachwerte' | 'sparplaene' | 'freistellungsauftrag' | 'fertig'

const YEAR = new Date().getFullYear()

/** R85: the steps in their order; the key is the end of the address. */
const STEPS: { key: StepKey; label: string; icon: ReactNode; title: string; optional?: boolean }[] = [
  { key: 'start', label: 'Start', icon: <Icon name="flag" size={18} />, title: 'Dein Vermögen einrichten' },
  { key: 'genauigkeit', label: 'Genauigkeit', icon: <Icon name="planning" size={18} />, title: 'Wie genau willst du dein Vermögen verfolgen?' },
  { key: 'depots', label: 'Depots', icon: <WealthIcon name="bank" size={18} />, title: 'Wo liegen deine Anlagen?' },
  { key: 'anlagen', label: 'Anlagen', icon: <WealthIcon name="etf" size={18} />, title: 'Was liegt heute im Depot?' },
  { key: 'sachwerte', label: 'Sachwerte und Schulden', icon: <WealthIcon name="house" size={18} />, title: 'Sachwerte und Schulden', optional: true },
  { key: 'sparplaene', label: 'Sparpläne', icon: <WealthIcon name="plan" size={18} />, title: 'Was davon investierst du?' },
  { key: 'freistellungsauftrag', label: 'Freistellungsauftrag', icon: <Icon name="tax" size={18} />, title: `Freistellungsaufträge ${YEAR}`, optional: true },
  { key: 'fertig', label: 'Fertig', icon: <Icon name="check" size={18} />, title: 'Fertig' },
]

/** Decision 141: the words of a step that need a line, behind "Mehr dazu"; the other steps explain themselves. */
const TERMS: Partial<Record<StepKey, { term: string; text: string }[]>> = {
  anlagen: [
    { term: 'Stück', text: 'Wie viele Anteile du hast. Steht bei deinem Broker in der Depotübersicht.' },
    { term: 'Ø Kaufkurs', text: 'Was du im Schnitt pro Stück bezahlt hast. Heißt beim Broker oft „Einstandskurs“ oder „Kaufkurs“.' },
  ],
  sachwerte: [
    { term: 'Sachwerte', text: 'Was du verkaufen könntest, z. B. Immobilie oder Auto. Ein geschätzter Wert reicht.' },
    { term: 'Schulden', text: 'Was du noch zurückzahlst, z. B. ein Kredit. Trag die Restschuld ein.' },
  ],
  sparplaene: [
    { term: 'Investieren', text: 'Das Geld geht in ein Depot und wird in Anlagen angelegt, mit einem Sparplan.' },
    { term: 'Zur Seite legen', text: 'Das Geld bleibt auf einem Konto, z. B. Tagesgeld, für ein Sparziel oder eine Rücklage.' },
    { term: 'Sparen', text: 'Beides zusammen.' },
  ],
  freistellungsauftrag: [
    { term: 'Freistellungsauftrag', text: 'Damit zieht die Bank von Zinsen und Gewinnen bis zu diesem Betrag keine Steuern ab. Du stellst ihn bei der Bank.' },
    { term: 'Pauschbetrag', text: 'So viel an Zinsen und Gewinnen ist im Jahr insgesamt steuerfrei. Du kannst ihn auf mehrere Banken verteilen.' },
  ],
}

const iconOf = (key: StepKey) => STEPS.find((s) => s.key === key)?.icon

const OUTLINE = [
  { icon: iconOf('genauigkeit'), title: 'Genauigkeit', text: 'Wie genau du dein Vermögen verfolgst' },
  { icon: iconOf('depots'), title: 'Depots und Anlagen', text: 'Was du heute hast' },
  { icon: iconOf('sachwerte'), title: 'Sachwerte und Schulden', text: 'Optional' },
  { icon: iconOf('sparplaene'), title: 'Sparpläne', text: 'Aus deinen geplanten Sparraten' },
  { icon: iconOf('freistellungsauftrag'), title: 'Freistellungsauftrag', text: 'Optional' },
]

const hrefOf = (key: StepKey) => (key === 'start' ? ROUTES.wealthSetup : `${ROUTES.wealthSetup}/${key}`)

const REACHED = 'wealth-setup-reached'

/** The furthest step so far, as its place in STEPS; only a convenience, so without storage the steps go back only. */
function readReached(): number {
  try {
    return Number(window.sessionStorage.getItem(REACHED) ?? '0') || 0
  } catch {
    return 0
  }
}

function writeReached(place: number) {
  try {
    window.sessionStorage.setItem(REACHED, String(place))
  } catch {
    // see readReached
  }
}

function open(href: string) {
  window.location.hash = href
}

/**
 * US50, R85: the setup of the wealth part, like the one of the budget. Every step works on the real data, so going back
 * and forth or loading the page again loses nothing that was saved. onClosed gets the message for the page that follows.
 */
export function WealthSetupPage({ me, onClosed }: { me: Me; onClosed: (message: string) => void }) {
  const level = me.wealthLevel
  const hash = useHash()
  const wealth = useWealth()
  const states = useDepotStates()
  const tax = useTax(YEAR)
  const totals = useSetupTotals(states.data?.depots ?? [])
  const balances = useSetupBalances()
  // R110: the accounts whose balance the step Depots asks for; a depot with Gesamtwert has it in its value
  const lines = (useAccounts().data ?? []).flatMap((group) => group.accounts).filter((a) => !a.archived)
  const asked = lines.filter((a) => a.balanceMissing || (a.role === 'DEPOT' && a.statementDate === null && level !== 'TOTAL'))
  const orders = useSetupTax(YEAR, tax.data)
  const changeSetup = useChangeWealthSetup()
  const oneAtATime = useOneAtATime()
  const [reached, setReached] = useState(readReached)
  const [closing, setClosing] = useState(false)
  // The step the setup was to end on, its error belongs there
  const [endedOn, setEndedOn] = useState<StepKey | null>(null)

  // Only once the app knows that the setup is done; before that the address of the overview would lead back here
  const leave = closing && me.wealthSetupDone
  useEffect(() => {
    if (leave) {
      open(ROUTES.wealth)
    }
  }, [leave])

  // With Gesamtwert there are no assets (R83); their address then leads to the depots
  const steps = STEPS.filter((s) => s.key !== 'anlagen' || level !== 'TOTAL')
  const wanted = hash.slice(ROUTES.wealthSetup.length + 1)
  const step = Math.max(0, steps.findIndex((s) => s.key === (wanted === 'anlagen' && level === 'TOTAL' ? 'depots' : wanted)))
  const current = steps[step]
  const last = step === steps.length - 1
  const place = (at: number) => STEPS.indexOf(steps[at])
  const maxJump = steps.findLastIndex((_, i) => place(i) <= Math.max(reached, place(step)))

  /** What is typed on the page is saved before the step changes. */
  async function go(to: number) {
    await oneAtATime(async () => {
      if ((current.key === 'depots' && level === 'TOTAL' && !(await totals.save(to > step))) || (current.key === 'depots' && !(await balances.save(asked))) || (current.key === 'freistellungsauftrag' && !(await orders.save()))) {
        return
      }
      const furthest = Math.max(reached, place(step), place(to))
      setReached(furthest)
      writeReached(furthest)
      open(hrefOf(steps[to].key))
    })
  }

  async function finish(message: string) {
    await oneAtATime(async () => {
      setEndedOn(current.key)
      try {
        await changeSetup.mutateAsync(true)
        writeReached(0)
        onClosed(message)
        setClosing(true)
      } catch {
        // The error stands above the buttons
      }
    })
  }

  const error = wealth.error ?? states.error ?? tax.error
  if (error && !(wealth.data && states.data && tax.data)) {
    return <p className="error">{errorText(error, 'Die Einrichtung konnte nicht geladen werden.')}</p>
  }
  if (!wealth.data || !states.data || !tax.data) {
    return <Loading text="Lade Einrichtung …" />
  }

  const goTo = (key: StepKey) => void go(steps.findIndex((s) => s.key === key))
  const nothing =
    (current.key === 'sachwerte' && wealth.data.realAssetList.length + wealth.data.debtList.length === 0) ||
    (current.key === 'freistellungsauftrag' && orders.ordered === 0)

  const body = (() => {
    switch (current.key) {
      case 'start':
        return <SetupOutline rows={OUTLINE} />
      case 'genauigkeit':
        return <LevelStep level={level} />
      case 'depots':
        return <DepotsStep depots={states.data.depots} totals={level === 'TOTAL' ? totals : null} balances={balances} asked={asked} />
      case 'anlagen':
        return <AssetsStep depots={states.data.depots} wealth={wealth.data} />
      case 'sachwerte':
        return <ThingsStep wealth={wealth.data} />
      case 'sparplaene':
        return <PlansStep level={level} />
      case 'freistellungsauftrag':
        return <TaxStep data={tax.data} input={orders} />
      default:
        return <DoneStep level={level} depots={states.data.depots} wealth={wealth.data} tax={tax.data} onChange={goTo} />
    }
  })()

  return (
    <section className="setup">
      <SetupStepper steps={steps.map((s) => ({ ...s, href: hrefOf(s.key) }))} step={step} maxJump={maxJump} onGo={(to) => void go(to)} />
      {step > 0 && !last && <p className="setup-count">Schritt {step} von {steps.length - 2}</p>}
      <SetupLead title={current.title} icon={step === 0 || last ? undefined : current.icon} optional={current.optional} terms={TERMS[current.key]} />
      {body}
      <div className="setup-foot">
        <ErrorMessage>
          {(current.key === 'depots' && (totals.error ?? balances.error)) ||
            (current.key === 'freistellungsauftrag' && orders.error) ||
            (endedOn === current.key && changeSetup.isError && errorText(changeSetup.error, 'Die Einrichtung konnte nicht abgeschlossen werden.'))}
        </ErrorMessage>
        {step > 0 ? (
          <button type="button" onClick={() => void go(step - 1)}>
            Zurück
          </button>
        ) : (
          <button
            type="button"
            className="link-button muted"
            disabled={changeSetup.isPending}
            onClick={() => void finish('Die Einrichtung findest du in den Einstellungen.')}
          >
            Später einrichten
          </button>
        )}
        {last ? (
          <button type="button" className="primary" disabled={changeSetup.isPending} onClick={() => void finish('Einrichtung abgeschlossen.')}>
            Einrichtung abschließen
          </button>
        ) : (
          <button type="button" className="primary" onClick={() => void go(step + 1)}>
            {nothing ? 'Weiter ohne' : 'Weiter'}
          </button>
        )}
      </div>
    </section>
  )
}
