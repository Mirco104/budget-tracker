import { useId, useState } from 'react'
import type { AccountLine, ForecastAccount } from '../../api/types'
import { formatEuro } from '../../format'
import { AccountIcon } from './AccountIcon'
import { iconOf } from './accountIcons'
import { ForecastRows, GoalEntry, type ForecastActions } from './ForecastRows'
import { ShortageHint } from './ShortageHint'

/** R114: which amount every account shows. */
export type AccountView = 'today' | 'free'

interface Props {
  account: ForecastAccount
  line: AccountLine | null
  month: string
  view: AccountView
  /** The value of a depot as on Vermögen, instead of its cash. */
  depotValue?: number
  /** Stage 1 has no transactions. */
  transactions: boolean
  actions: ForecastActions
  onEdit: () => void
}

/** R114, R115: an account in one line; it opens to its calculation. Without one the line opens the window of the account. */
export function AccountItem({ account, line, month, view, depotValue, transactions, actions, onEdit }: Props) {
  const [open, setOpen] = useState(false)
  const details = useId()
  const { forecast, goals, balance, name, role } = account
  const depot = role === 'DEPOT'
  const expands = forecast !== null || goals.length > 0
  const belowLimit = line?.belowLimit ?? false
  const free = view === 'free' && forecast !== null
  const amount = depot ? depotValue : free ? Math.abs(forecast.free) : balance
  const warns = free ? forecast.free < 0 : !depot && belowLimit
  const missing = !depot && balance === null
  return (
    <li className="account" aria-label={name}>
      <div className="account-line">
        <span className="account-icon">
          <AccountIcon name={iconOf(line ?? { role })} />
        </span>
        <span className="account-name">
          <button
            type="button"
            className="account-toggle"
            {...(expands
              ? { 'aria-expanded': open, 'aria-controls': open ? details : undefined, onClick: () => setOpen((v) => !v) }
              : { 'aria-label': `Konto ${name} bearbeiten`, onClick: onEdit })}
          >
            {name}
          </button>
          <ShortageHint shortage={forecast?.shortage ?? null} />
          {line?.archived && <span className="badge">archiviert</span>}
        </span>
        {missing ? (
          <button type="button" className="link-button" onClick={onEdit}>
            Kontostand fehlt
          </button>
        ) : (
          amount !== undefined &&
          amount !== null && (
            <span className="account-amount">
              <b className={warns ? 'num neg' : 'num'}>{formatEuro(amount)}</b>
              <small>{!free ? 'heute' : forecast.free < 0 ? 'Fehlbetrag' : 'frei'}</small>
            </span>
          )
        )}
      </div>
      {open && (
        <div className="account-calc" id={details}>
          {forecast ? (
            <ForecastRows
              accounts={[account]}
              sums={{
                today: balance ?? 0,
                incoming: forecast.incoming.amount,
                outgoing: forecast.outgoing.amount,
                budgets: forecast.budgets.amount,
                monthEnd: forecast.monthEnd,
                reserves: forecast.reserves.amount,
                goals: forecast.goals,
                free: forecast.free,
              }}
              month={month}
              actions={actions}
              single={{ belowLimit, transactions }}
            />
          ) : (
            <ul className="calc-entries">
              {goals.map((goal) => (
                <GoalEntry key={goal.id} goal={goal} amount={formatEuro(goal.amount)} onOpen={() => actions.onGoal(goal.id)} />
              ))}
            </ul>
          )}
          <button type="button" className="link-button" aria-label={`Konto ${name} bearbeiten`} onClick={onEdit}>
            Konto bearbeiten
          </button>
        </div>
      )}
    </li>
  )
}
