import { useState, type ReactNode } from 'react'
import type { ForecastAccount, ForecastBudget, ForecastGoal, ForecastTerm } from '../../api/types'
import { formatDate, formatDayName, formatEuro, formatMonthName, todayIso } from '../../format'
import { transactionsAccountHref } from '../../router'
import { ProgressBar } from '../ui/ProgressBar'
import { neededText, sameTerm, type TickedTerm } from './forecast'
import { ShareDonut, type Share } from './ShareDonut'

/** What the entries of the calculation open and how they are ticked off (R115). */
export interface ForecastActions {
  ticked: TickedTerm[]
  /** Without it nothing can be ticked off. */
  onTick?: (term: ForecastTerm, done: boolean) => void
  ticking: boolean
  onTerm: (itemId: number) => void
  onBudget: (budget: ForecastBudget) => void
  onReserve: (itemKey: string) => void
  onGoal: (id: number) => void
}

/** The sums of the rows; from the backend for one account and for all together. */
export interface ForecastSums {
  today: number
  incoming: number
  outgoing: number
  budgets: number
  monthEnd: number
  reserves: number
  goals: number
  free: number
}

interface Props {
  accounts: ForecastAccount[]
  sums: ForecastSums
  month: string
  actions: ForecastActions
  /** One account: "Kontostand heute", the ring (R116) and the way to its transactions. */
  single?: { belowLimit: boolean; transactions: boolean }
}

type Key = 'incoming' | 'outgoing' | 'budgets' | 'reserves' | 'goals'

const COLORS = { reserves: 'var(--alloc-2)', goals: 'var(--saving)', free: 'var(--line-strong)' }

/** R116: shades of one color, the first entry in the full one. */
function shade(color: string, index: number, count: number): string {
  const part = count < 2 ? 100 : Math.round(100 - (index * 65) / (count - 1))
  return `color-mix(in srgb, ${color} ${part}%, var(--surface))`
}

const signed = (amount: number, minus: boolean) =>
  amount === 0 ? formatEuro(0) : `${(amount < 0) !== minus ? '−' : '+'} ${formatEuro(Math.abs(amount))}`

/** R115: from the balance today to what is free at the end of the month, the same rows for one account and for all. */
export function ForecastRows({ accounts, sums, month, actions, single }: Props) {
  const [open, setOpen] = useState<Set<Key>>(() => new Set())
  const [picked, setPicked] = useState<string | null>(null)
  const monthName = formatMonthName(month)
  const all = single === undefined
  const reserves = accounts.flatMap((a) => (a.forecast?.reserves.list ?? []).map((reserve) => ({ account: a, reserve })))
  const goals = accounts.flatMap((a) => a.goals.map((goal) => ({ account: a, goal })))
  const divided = !all && (reserves.length > 0 || goals.length > 0) && sums.monthEnd > 0
  const pick = (key: string) => (!divided ? {} : { onMouseEnter: () => setPicked(key), onMouseLeave: () => setPicked(null) })
  const where = (account: ForecastAccount) => (all ? account.name : null)

  function toggle(key: Key) {
    setOpen((keys) => {
      const next = new Set(keys)
      if (!next.delete(key)) {
        next.add(key)
      }
      return next
    })
  }

  const group = (key: Key, name: string, amount: number, minus: boolean, entries: ReactNode[]) => {
    const color = divided && (key === 'reserves' || key === 'goals') ? COLORS[key] : undefined
    const label = (
      <>
        {color && <Dot color={color} />}
        {name}
      </>
    )
    if (entries.length === 0) {
      return (
        <li className="calc-row calc-none">
          <span>{label}</span>
          <span className="num">{formatEuro(0)}</span>
        </li>
      )
    }
    return (
      <li>
        <button type="button" className="calc-row" aria-expanded={open.has(key)} onClick={() => toggle(key)} {...pick(key)}>
          <span>{label}</span>
          <span className="num">{signed(amount, minus)}</span>
        </button>
        {open.has(key) && <ul className="calc-entries">{entries}</ul>}
      </li>
    )
  }

  const flow = (side: TickedTerm['side'], name: string) => {
    const terms = accounts.flatMap((account) => {
      const done = actions.ticked.filter((t) => t.accountId === account.id && t.side === side)
      // Every term is one row: one ticked off here goes before its open term and its booking of a later day
      const others = (account.forecast?.[side].terms ?? []).filter((o) => !done.some((t) => sameTerm(t.term, o)))
      return [...others.map((term) => ({ account, term, done: false })), ...done.map(({ term }) => ({ account, term, done: true }))]
    })
    terms.sort((a, b) => a.term.dueDate.localeCompare(b.term.dueDate) || a.term.name.localeCompare(b.term.name))
    return group(
      side,
      name,
      sums[side],
      side === 'outgoing',
      terms.map(({ account, term, done }) => (
        <TermEntry
          key={`${account.id}-${term.itemId}-${term.date}-${term.name}`}
          term={term}
          done={done}
          side={side}
          account={where(account)}
          actions={actions}
        />
      )),
    )
  }

  const shares: Share[] = [
    ...(open.has('reserves')
      ? reserves.map(({ reserve }, i) => ({
          key: `reserves:${reserve.itemKey}`,
          value: reserve.amount,
          color: shade(COLORS.reserves, i, reserves.length),
        }))
      : [{ key: 'reserves', value: sums.reserves, color: COLORS.reserves }]),
    ...(open.has('goals')
      ? goals.map(({ goal }, i) => ({ key: `goals:${goal.id}`, value: goal.amount, color: shade(COLORS.goals, i, goals.length) }))
      : [{ key: 'goals', value: sums.goals, color: COLORS.goals }]),
    { key: 'free', value: sums.free, color: COLORS.free },
  ]

  const rest = (
    <ul className="calc">
      {group(
        'reserves',
        'Rücklagen',
        sums.reserves,
        true,
        reserves.map(({ account, reserve }, i) => (
          <Entry
            key={`${account.id}-${reserve.itemKey}`}
            name={reserve.name}
            meta={[reserve.nextDue && `fällig ${formatDate(reserve.nextDue)}`, where(account)]}
            amount={signed(reserve.amount, true)}
            color={!divided ? undefined : shade(COLORS.reserves, i, reserves.length)}
            note={`${formatEuro(reserve.amount)} von ${formatEuro(reserve.payment)}`}
            onOpen={() => actions.onReserve(reserve.itemKey)}
            hover={pick(`reserves:${reserve.itemKey}`)}
          />
        )),
      )}
      {group(
        'goals',
        'Sparziele',
        sums.goals,
        true,
        goals.map(({ account, goal }, i) => (
          <GoalEntry
            key={goal.id}
            goal={goal}
            account={where(account)}
            amount={signed(goal.amount, true)}
            color={!divided ? undefined : shade(COLORS.goals, i, goals.length)}
            onOpen={() => actions.onGoal(goal.id)}
            hover={pick(`goals:${goal.id}`)}
          />
        )),
      )}
      <li className="calc-row calc-sum calc-free" {...pick('free')}>
        <b>
          {divided && <Dot color={COLORS.free} />}
          {sums.free < 0 ? 'Fehlbetrag' : 'Davon frei'}
        </b>
        <b className={sums.free < 0 ? 'num neg' : 'num'}>{formatEuro(Math.abs(sums.free))}</b>
      </li>
    </ul>
  )

  const today = <b className={single?.belowLimit ? 'num neg' : 'num'}>{formatEuro(sums.today)}</b>
  return (
    <>
      <ul className="calc">
        <li>
          {single?.transactions ? (
            <a className="calc-row calc-sum" href={transactionsAccountHref(accounts[0].id)}>
              <b>Kontostand heute</b>
              {today}
            </a>
          ) : (
            <div className="calc-row calc-sum">
              <b>{all ? 'Heute' : 'Kontostand heute'}</b>
              {today}
            </div>
          )}
        </li>
        {flow('incoming', 'Erwartete Einnahmen')}
        {flow('outgoing', 'Geplante Ausgaben')}
        {group(
          'budgets',
          'Offene Budgets',
          sums.budgets,
          true,
          accounts.flatMap((account) =>
            (account.forecast?.budgets.list ?? []).map((budget) => (
              <Entry
                key={`${account.id}-${budget.name}`}
                name={budget.name}
                meta={[where(account)]}
                amount={signed(budget.open, true)}
                progress={{ value: budget.planned > 0 ? (budget.planned - budget.open) / budget.planned : 0 }}
                note={`${formatEuro(budget.planned - budget.open)} von ${formatEuro(budget.planned)} ausgegeben`}
                onOpen={() => actions.onBudget(budget)}
              />
            )),
          ),
        )}
        <li className="calc-row calc-sum">
          <b>Ende {monthName}</b>
          <b className={sums.monthEnd < 0 ? 'num neg' : 'num'}>{formatEuro(sums.monthEnd)}</b>
        </li>
      </ul>
      {divided ? (
        <div className="calc-split">
          <ShareDonut label={`Ende ${monthName}`} total={sums.monthEnd} picked={picked} shares={shares} />
          {rest}
        </div>
      ) : (
        rest
      )}
    </>
  )
}

function Dot({ color }: { color: string }) {
  return <i className="calc-dot" style={{ background: color }} aria-hidden="true" />
}

/** One entry below a row; a click opens what it stands for. */
function Entry({ name, meta, amount, color, progress, note, done = false, tick, onOpen, hover }: {
  name: string
  meta: (string | null)[]
  amount: string
  color?: string
  progress?: { value: number; save?: boolean }
  note?: string
  done?: boolean
  tick?: ReactNode
  onOpen?: () => void
  hover?: { onMouseEnter?: () => void; onMouseLeave?: () => void }
}) {
  const line = meta.filter(Boolean).join(' · ')
  const content = (
    <>
      <span className="calc-text">
        <span>
          {color && <Dot color={color} />}
          <span className="calc-name">{name}</span> {line !== '' && <small>{line}</small>}
        </span>
        {progress && <ProgressBar value={progress.value} save={progress.save} />}
        {note && <small>{note}</small>}
      </span>
      <span className="num">{amount}</span>
    </>
  )
  return (
    <li className={done ? 'calc-entry done' : 'calc-entry'} {...hover}>
      {tick}
      {onOpen ? (
        <button type="button" onClick={onOpen}>
          {content}
        </button>
      ) : (
        <div>{content}</div>
      )}
    </li>
  )
}

function TermEntry({ term, done, side, account, actions }: {
  term: ForecastTerm
  done: boolean
  side: TickedTerm['side']
  account: string | null
  actions: ForecastActions
}) {
  const { onTick, ticking, onTerm } = actions
  const { itemId } = term
  const late = !done && term.tickable && term.dueDate < todayIso()
  return (
    <Entry
      name={term.name}
      meta={[
        late ? `überfällig seit ${formatDayName(term.dueDate)}` : formatDayName(term.dueDate),
        term.otherAccount === null ? null : `${side === 'incoming' ? 'vom' : 'auf'} ${term.otherAccount}`,
        itemId !== null && !term.tickable && !term.booked ? 'automatisch' : null,
        account,
      ]}
      amount={signed(term.amount, side === 'outgoing')}
      done={done}
      onOpen={itemId === null ? undefined : () => onTerm(itemId)}
      tick={
        onTick && term.tickable ? (
          <button
            type="button"
            className={done ? 'tick done' : 'tick'}
            aria-pressed={done}
            aria-label={done ? `Abhaken von ${term.name} rückgängig machen` : `${term.name} abhaken`}
            // Not disabled, so the focus stays on it
            aria-disabled={ticking}
            onClick={() => !ticking && onTick(term, done)}
          >
            {done ? '✓' : ''}
          </button>
        ) : (
          <i className="calc-no-tick" aria-hidden="true" />
        )
      }
    />
  )
}

/** R98: a saving goal with its progress; it opens its window. */
export function GoalEntry({ goal, account = null, amount, color, onOpen, hover }: {
  goal: ForecastGoal
  account?: string | null
  amount: string
  color?: string
  onOpen: () => void
  hover?: { onMouseEnter?: () => void; onMouseLeave?: () => void }
}) {
  const { targetAmount, targetDate } = goal
  return (
    <Entry
      name={goal.name}
      meta={[account]}
      amount={amount}
      color={color}
      progress={targetAmount === null ? undefined : { value: goal.amount / targetAmount, save: true }}
      note={
        targetAmount === null
          ? undefined
          : goal.reached
            ? `Ziel ${formatEuro(targetAmount)} erreicht`
            : [
                `${formatEuro(goal.amount)} von ${formatEuro(targetAmount)}`,
                targetDate === null ? null : neededText(goal.neededMonthly, targetDate),
              ]
                .filter(Boolean)
                .join(' · ')
      }
      onOpen={onOpen}
      hover={hover}
    />
  )
}
