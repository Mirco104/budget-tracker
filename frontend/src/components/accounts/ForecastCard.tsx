import { useState, type ReactNode } from 'react'
import type { ForecastAccount, ForecastGoal, ForecastTerm } from '../../api/types'
import { formatDate, formatDayName, formatEuro, formatMonthName, todayIso } from '../../format'
import { ProgressBar } from '../ui/ProgressBar'
import { RESERVE_COLOR } from '../wealth/savingLabels'
import { neededText, sameTerm, type TickedTerm } from './forecast'
import { ShareDonut } from './ShareDonut'
import { ShortageHint } from './ShortageHint'

interface Props {
  account: ForecastAccount
  month: string
  badge: string | null
  belowLimit: boolean
  /** The value of a depot as on Vermögen, instead of its cash. */
  depotValue?: number
  colorOf: (goalId: number) => string
  ticked: TickedTerm[]
  /** Without it nothing can be ticked off. */
  onTick?: (term: ForecastTerm, done: boolean) => void
  ticking: boolean
  onGoal: (id: number) => void
  onEdit: () => void
}

const FREE_COLOR = 'var(--surface-3)'

/** R100 to R103: the balance of an account today, what still comes and goes, and how the end of the month is divided. */
export function ForecastCard({ account, month, badge, belowLimit, depotValue, colorOf, ticked, onTick, ticking, onGoal, onEdit }: Props) {
  const [picked, setPicked] = useState<string | null>(null)
  const { forecast, goals, balance } = account
  const monthName = formatMonthName(month)
  const reserves = forecast?.reserves
  const pick = (key: string) => ({ onMouseEnter: () => setPicked(key), onMouseLeave: () => setPicked(null) })
  const terms = (side: TickedTerm['side']) => {
    const done = ticked.filter((t) => t.accountId === account.id && t.side === side)
    // Every term is one row: one ticked off here goes before its open term and its booking of a later day
    const others = (forecast?.[side].terms ?? []).filter((o) => !done.some((t) => sameTerm(t.term, o)))
    return [...others.map((term) => ({ term, done: false })), ...done.map(({ term }) => ({ term, done: true }))].sort(
      (a, b) => a.term.dueDate.localeCompare(b.term.dueDate) || a.term.name.localeCompare(b.term.name),
    )
  }
  const flow = (side: TickedTerm['side'], name: string, sign: '+' | '−') => {
    const list = terms(side)
    return (
      forecast &&
      list.length > 0 && (
        <ExpandRow mark={<Sign sign={sign} />} name={name} value={formatEuro(forecast[side].amount)}>
          <ul className="fc-sub">
            {list.map(({ term, done }) => (
              <TermRow key={`${term.itemId}-${term.date}-${term.name}`} term={term} done={done} side={side} busy={ticking} onTick={onTick} />
            ))}
          </ul>
        </ExpandRow>
      )
    )
  }
  const divided = (reserves?.amount ?? 0) > 0 || goals.length > 0
  const list = (
    <ul className="fc-list">
      {reserves && reserves.amount > 0 && (
        <ExpandRow mark={<Dot color={RESERVE_COLOR} />} name="Rücklagen" value={formatEuro(reserves.amount)} hover={pick('reserves')}>
          <ul className="fc-sub plain">
            {reserves.list.map((r) => (
              <li key={r.itemKey}>
                <span>
                  {r.name}
                  {r.nextDue !== null && <small>fällig {formatDate(r.nextDue)}</small>}
                </span>
                <span className="num">
                  {formatEuro(r.amount)} von {formatEuro(r.payment)}
                </span>
              </li>
            ))}
          </ul>
        </ExpandRow>
      )}
      {goals.map((goal) => (
        <li key={goal.id} {...pick(`goal-${goal.id}`)}>
          <GoalRow goal={goal} color={colorOf(goal.id)} onOpen={() => onGoal(goal.id)} />
        </li>
      ))}
      {forecast && (
        <li {...(forecast.free > 0 ? pick('free') : {})}>
          <div className="fc-row fc-free">
            <Dot color={FREE_COLOR} />
            <b>{forecast.free < 0 ? 'Fehlbetrag' : 'Frei'}</b>
            <b className={forecast.free < 0 ? 'num neg' : 'num'}>{formatEuro(Math.abs(forecast.free))}</b>
          </div>
        </li>
      )}
    </ul>
  )
  return (
    <section className="card fc-card" aria-label={account.name}>
      <div className="fc-head">
        <h2>{account.name}</h2>
        <ShortageHint shortage={forecast?.shortage ?? null} />
        {badge && <span className="badge">{badge}</span>}
        <button type="button" className="link-button" aria-label={`Konto ${account.name} bearbeiten`} onClick={onEdit}>
          Bearbeiten
        </button>
      </div>
      <ul className="fc-list">
        <li>
          <div className="fc-row fc-fixed">
            <b>{account.role === 'DEPOT' ? 'Wert heute' : 'Kontostand heute'}</b>
            {account.role === 'DEPOT' ? (
              depotValue !== undefined && <b className="num">{formatEuro(depotValue)}</b>
            ) : balance === null ? (
              <button type="button" className="link-button" onClick={onEdit}>
                Kontostand fehlt
              </button>
            ) : (
              <b className={belowLimit ? 'num neg' : 'num'}>{formatEuro(balance)}</b>
            )}
          </div>
        </li>
        {flow('incoming', 'Geplante Eingänge', '+')}
        {flow('outgoing', 'Geplante Ausgänge', '−')}
        {forecast && forecast.budgets.amount > 0 && (
          <ExpandRow mark={<Sign sign="−" />} name="Offene Budgets" value={formatEuro(forecast.budgets.amount)}>
            <ul className="fc-sub plain">
              {forecast.budgets.list.map((b) => (
                <li key={b.name}>
                  <span>
                    {b.name}
                    <ProgressBar value={b.planned > 0 ? (b.planned - b.open) / b.planned : 0} />
                  </span>
                  <span className="num">noch {formatEuro(b.open)}</span>
                </li>
              ))}
            </ul>
          </ExpandRow>
        )}
        {forecast && (
          <li>
            <div className="fc-row fc-fixed fc-sum">
              <b>
                Kontostand Ende {monthName} <small className="hint">voraussichtlich</small>
              </b>
              <b className={forecast.monthEnd < 0 ? 'num neg' : 'num'}>{formatEuro(forecast.monthEnd)}</b>
            </div>
          </li>
        )}
      </ul>
      {divided &&
        (forecast ? (
          <div className="fc-split">
            <ShareDonut
              label={`Ende ${monthName}`}
              total={forecast.monthEnd}
              picked={picked}
              shares={[
                { key: 'reserves', value: forecast.reserves.amount, color: RESERVE_COLOR },
                ...goals.map((g) => ({ key: `goal-${g.id}`, value: g.amount, color: colorOf(g.id) })),
                { key: 'free', value: forecast.free, color: FREE_COLOR },
              ]}
            />
            <div>
              <h3>Davon</h3>
              {list}
            </div>
          </div>
        ) : (
          list
        ))}
    </section>
  )
}

function Dot({ color }: { color: string }) {
  return <i className="fc-dot" style={{ background: color }} aria-hidden="true" />
}

function Sign({ sign }: { sign: '+' | '−' }) {
  return (
    <i className={sign === '+' ? 'fc-sign plus' : 'fc-sign'} aria-hidden="true">
      {sign}
    </i>
  )
}

function ExpandRow({ mark, name, value, hover, children }: {
  mark: ReactNode
  name: string
  value: string
  hover?: { onMouseEnter: () => void; onMouseLeave: () => void }
  children: ReactNode
}) {
  const [open, setOpen] = useState(false)
  return (
    <li {...hover}>
      <button type="button" className="fc-row" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
        {mark}
        <b>{name}</b>
        <span className="num">{value}</span>
      </button>
      {open && children}
    </li>
  )
}

function TermRow({ term, done, side, busy, onTick }: {
  term: ForecastTerm
  done: boolean
  side: TickedTerm['side']
  busy: boolean
  onTick?: (term: ForecastTerm, done: boolean) => void
}) {
  const late = !done && term.tickable && term.dueDate < todayIso()
  const meta = [
    late ? `überfällig seit ${formatDayName(term.dueDate)}` : formatDayName(term.dueDate),
    term.otherAccount === null ? null : `${side === 'incoming' ? 'vom' : 'auf'} ${term.otherAccount}`,
    term.itemId !== null && !term.tickable && !term.booked ? 'automatisch' : null,
  ].filter(Boolean)
  return (
    <li className={done ? 'done' : undefined}>
      {onTick && term.tickable ? (
        <button
          type="button"
          className={done ? 'tick done' : 'tick'}
          aria-pressed={done}
          aria-label={done ? `Abhaken von ${term.name} rückgängig machen` : `${term.name} abhaken`}
          // Not disabled, so the focus stays on it
          aria-disabled={busy}
          onClick={() => !busy && onTick(term, done)}
        >
          {done ? '✓' : ''}
        </button>
      ) : (
        <i aria-hidden="true" />
      )}
      <span>
        <span className="fc-term">{term.name}</span>
        <small>{meta.join(' · ')}</small>
      </span>
      <span className="num">{formatEuro(term.amount)}</span>
    </li>
  )
}

/** R98: a saving goal; it opens its window. */
export function GoalRow({ goal, color, onOpen }: { goal: ForecastGoal; color: string; onOpen: () => void }) {
  const { targetAmount, targetDate } = goal
  return (
    <button type="button" className="fc-row fc-goal" onClick={onOpen}>
      <Dot color={color} />
      <b>{goal.name}</b>
      <span className="num">{formatEuro(goal.amount)}</span>
      {targetAmount !== null && (
        <span className="fc-target">
          <ProgressBar value={goal.amount / targetAmount} color={color} />
          <small>
            {goal.reached
              ? `Ziel ${formatEuro(targetAmount)} erreicht`
              : [`von ${formatEuro(targetAmount)}`, targetDate === null ? null : neededText(goal.neededMonthly, targetDate)]
                  .filter(Boolean)
                  .join(' · ')}
          </small>
        </span>
      )}
    </button>
  )
}
