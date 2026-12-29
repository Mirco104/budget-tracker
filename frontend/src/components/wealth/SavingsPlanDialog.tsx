import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { errorText } from '../../api/client'
import type { RhythmUnit } from '../../api/types'
import { useRemoveSavingsPlan, useSaveSavingsPlan, type AsideRate, type SavingRate, type SavingsPlan } from '../../api/wealth'
import { formatAmount, formatEuro, formatMonth, todayIso, parseDecimal } from '../../format'
import { rhythmLabel } from '../../labels'
import { dayOfAnchor, nextTerm, weekdayOf } from '../../planning'
import { useWealthLevel } from '../../useWealthLevel'
import { AccountSelect } from '../AccountSelect'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { NoDepot } from './AddWealthDialog'
import { WEEKDAYS } from './savingLabels'
import { SplitEditor } from './SplitEditor'
import { useOneAtATime } from './useOneAtATime'
import { useSplit } from './useSplit'

const NONE = 'NONE'
const NEW = 'new'

function rhythmOf(rate: SavingRate | null): string {
  return rate === null ? 'MONTH:1' : rate.rhythmUnit === null ? NONE : `${rate.rhythmUnit}:${rate.rhythmCount}`
}

function parseRhythm(rhythm: string): { unit: RhythmUnit; count: number } | null {
  if (rhythm === NONE) {
    return null
  }
  const [unit, count] = rhythm.split(':')
  return { unit: unit as RhythmUnit, count: Number(count) }
}

/** R80: "Ändern" shows the state from which a change counts, so the one that waits for the next month. */
function stateOf(rate: SavingRate | SavingsPlan) {
  const plan = 'split' in rate ? rate : null
  return { ...rate, depotAccountId: plan?.depotAccountId ?? null, split: plan?.split ?? [], ...rate.next }
}

/** The day of the month or the weekday of the first term. */
function dayOf(rate: SavingRate | null): string {
  if (!rate?.anchorDate) {
    return '1'
  }
  return String(rate.rhythmUnit === 'WEEK' ? weekdayOf(rate.anchorDate) : dayOfAnchor(rate.anchorDate).day)
}

/**
 * R80: name, amount, rhythm, day, account, depot and split of a savings plan in one dialog, saved together. With plan it
 * changes that one, with rate it invests a Sparrate, else it asks for a Sparrate of the plan (rates) or a new one. With
 * Gesamtwert there is no split (R83); a stored one stays.
 */
export function SavingsPlanDialog({ plan = null, rate = null, rates, onClose, onDone }: {
  plan?: SavingsPlan | null
  rate?: SavingRate | null
  rates: AsideRate[]
  onClose: () => void
  onDone: (message: string) => void
}) {
  const accounts = useBankAccounts().data ?? []
  const save = useSaveSavingsPlan()
  const remove = useRemoveSavingsPlan()
  const oneAtATime = useOneAtATime()
  const showsSplit = useWealthLevel() !== 'TOTAL'
  const fresh = plan === null && rate === null
  const isPlan = plan !== null || (rate !== null && rate.next !== null)
  // One that is invested from the next month on is a savings plan already
  const offered = rates.filter((r) => r.next === null)
  const opened = plan ?? rate
  // R80: only a single Sparrate is chosen already; undefined until the user has chosen
  const [source, setSource] = useState<SavingRate | null | undefined>(() =>
    opened ? stateOf(opened) : offered.length > 1 ? undefined : (offered[0] ?? null),
  )
  const starts = opened ? stateOf(opened) : null
  const [name, setName] = useState(source?.name ?? 'Sparplan')
  const [amount, setAmount] = useState(source ? formatAmount(source.rate) : '')
  const [rhythm, setRhythm] = useState(rhythmOf(source ?? null))
  const [day, setDay] = useState(dayOf(source ?? null))
  const [accountId, setAccountId] = useState(source ? String(source.accountId) : '')
  const [depotId, setDepotId] = useState(starts?.depotAccountId ? String(starts.depotAccountId) : '')
  const split = useSplit((starts?.split ?? []).map((s) => ({ assetId: s.assetId, amount: formatAmount(s.amount) })))
  const [error, setError] = useState<string | null>(null)
  // "Nur zur Seite legen" with several savings accounts asks for the one it goes to; null while it does not ask
  const [asideTo, setAsideTo] = useState<string | null>(null)

  const total = parseDecimal(amount)
  const chosen = parseRhythm(rhythm)
  const account =
    accounts.find((a) => String(a.id) === accountId) ?? accounts.find((a) => a.defaultAccount) ?? accounts.find((a) => a.role !== 'DEPOT')
  // R80: a Sparrate on a depot account is invested already and goes to no other depot
  const onDepot = account?.role === 'DEPOT'
  const fromAccounts = accounts.filter((a) => a.id === account?.id || (!a.archived && a.role !== 'DEPOT'))
  const depots = accounts.filter((a) => a.role === 'DEPOT' && !a.archived)
  const depot = depots.some((d) => String(d.id) === depotId) ? depotId : depots.length === 1 ? String(depots[0].id) : ''
  const savings = accounts.filter((a) => a.role === 'SAVINGS' && !a.archived && a.id !== opened?.accountId)
  const rhythms = [...new Set(['MONTH:1', 'WEEK:1', rhythmOf(source ?? null)])]
  // R80: the backend says from when a change counts; another split or name counts at once
  const from = source?.changesFrom ?? null
  const changed =
    source != null &&
    (total !== source.rate ||
      rhythm !== rhythmOf(source) ||
      day !== dayOf(source) ||
      (account !== undefined && account.id !== source.accountId) ||
      (!onDepot && depot !== '' && depot !== String(starts?.depotAccountId ?? '')) ||
      starts?.next != null ||
      plan?.until != null)

  function choose(next: SavingRate | null) {
    setError(null)
    setSource(next)
    setName(next?.name ?? 'Sparplan')
    setAmount(next ? formatAmount(next.rate) : '')
    setRhythm(rhythmOf(next))
    setDay(dayOf(next))
    setAccountId(next ? String(next.accountId) : '')
  }

  function chooseRhythm(next: string) {
    if (parseRhythm(next)?.unit !== chosen?.unit) {
      setDay(source && next === rhythmOf(source) ? dayOf(source) : '1')
    }
    setRhythm(next)
  }

  /** Unchanged, the first term stays; else it is the next such day, in the step of the rhythm. */
  function anchorDate(): string | null {
    if (chosen === null) {
      return null
    }
    const same = source != null && rhythm === rhythmOf(source)
    if (same && source.anchorDate !== null && day === dayOf(source)) {
      return source.anchorDate
    }
    const today = todayIso()
    return nextTerm(chosen.unit, chosen.count, Number(day), (same && source.anchorDate) || today, today)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (source === undefined) {
      setError('Bitte eine Sparrate wählen.')
      return
    }
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    if (total === null || total <= 0) {
      setError('Bitte einen Betrag wie 250,00 eingeben.')
      return
    }
    if (chosen?.unit === 'MONTH' && !/^([1-9]|[12]\d|3[01])$/.test(day.trim())) {
      setError('Bitte einen Tag von 1 bis 31 eingeben.')
      return
    }
    if (!onDepot && depot === '') {
      setError('Bitte ein Depot wählen.')
      return
    }
    const checked = showsSplit ? split.check(total) : { shares: null }
    if ('error' in checked) {
      setError(checked.error)
      return
    }
    await oneAtATime(async () => {
      try {
        await save.mutateAsync({
          change: isPlan,
          itemKey: source?.itemKey ?? null,
          input: {
            name: name.trim(),
            amount: total,
            rhythmUnit: chosen?.unit ?? null,
            rhythmCount: chosen?.count ?? null,
            anchorDate: anchorDate(),
            accountId: account?.id ?? null,
            depotAccountId: onDepot ? null : Number(depot),
            shares: checked.shares,
          },
        })
        onDone('Sparplan gespeichert.')
      } catch (e) {
        setError(errorText(e, 'Der Sparplan konnte nicht gespeichert werden.'))
      }
    })
  }

  async function onlyAside(itemKey: string, targetAccountId: number | null) {
    await oneAtATime(async () => {
      try {
        await remove.mutateAsync({ itemKey, targetAccountId })
        onDone('Die Sparrate bleibt im Plan.')
      } catch (e) {
        setError(errorText(e, 'Der Sparplan konnte nicht geändert werden.'))
      }
    })
  }

  return (
    <Dialog title={isPlan ? 'Sparplan ändern' : rate ? 'Sparrate investieren' : 'Neuer Sparplan'} onClose={onClose}>
      <form onSubmit={(e) => void submit(e)} className="booking-form" noValidate>
        {fresh && offered.length > 0 && (
          <fieldset className="radio-group w-rates">
            <legend>Welche Sparrate?</legend>
            {offered.map((r, i) => (
              <label key={r.itemKey}>
                <input
                  type="radio"
                  name="rate"
                  data-first-focus={i === 0 ? '' : undefined}
                  checked={source?.itemKey === r.itemKey}
                  onChange={() => choose(r)}
                />
                <span className="main">
                  {r.name}
                  <span className="hint">schon im Plan</span>
                </span>
                <span className="num">{formatEuro(r.rate)}</span>
              </label>
            ))}
            <label>
              <input type="radio" name="rate" value={NEW} checked={source === null} onChange={() => choose(null)} />
              <span className="main">
                Neue Sparrate
                <span className="hint">kommt zum Plan dazu</span>
              </span>
            </label>
          </fieldset>
        )}
        {source !== undefined && (
          // The question below acts on the saved savings plan, so nothing can be changed while it is open
          <fieldset className="plain-fields" disabled={asideTo !== null}>
            <label className="field">
              Name
              <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
            </label>
            <div className="field-row w-plan-row">
              <label className="field">
                Betrag
                <span className="unit-input">
                  <input inputMode="decimal" aria-label="Betrag" placeholder="0,00" value={amount} onChange={(e) => setAmount(e.target.value)} />
                  <span className="unit">€</span>
                </span>
              </label>
              <label className="field">
                Wie oft
                <select value={rhythm} onChange={(e) => chooseRhythm(e.target.value)}>
                  {rhythms.map((r) => {
                    const p = parseRhythm(r)
                    return (
                      <option key={r} value={r}>
                        {rhythmLabel(p?.unit ?? null, p?.count ?? null)}
                      </option>
                    )
                  })}
                </select>
              </label>
              {chosen?.unit === 'WEEK' && (
                <label className="field">
                  Am
                  <select value={day} onChange={(e) => setDay(e.target.value)}>
                    {WEEKDAYS.map((label, i) => ({ label, value: String(i + 1) }))
                      // Savings plans run on working days; a weekend day stays only where it is set already
                      .filter((d) => Number(d.value) <= 5 || d.value === day)
                      .map((d) => (
                        <option key={d.value} value={d.value}>
                          {d.label}
                        </option>
                      ))}
                  </select>
                </label>
              )}
              {chosen?.unit === 'MONTH' && (
                <label className="field">
                  Tag im Monat
                  <input inputMode="numeric" value={day} maxLength={2} onChange={(e) => setDay(e.target.value)} />
                </label>
              )}
            </div>
            <div className="field-row">
              <label className="field">
                Von Konto
                <select value={account ? String(account.id) : ''} onChange={(e) => setAccountId(e.target.value)}>
                  {fromAccounts.map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.name}
                    </option>
                  ))}
                </select>
              </label>
              {!onDepot && depots.length > 0 && (
                <label className="field">
                  In Depot
                  <select value={depot} onChange={(e) => setDepotId(e.target.value)}>
                    {depot === '' && <option value="">Bitte wählen</option>}
                    {depots.map((d) => (
                      <option key={d.id} value={d.id}>
                        {d.name}
                      </option>
                    ))}
                  </select>
                </label>
              )}
            </div>
            {!onDepot && depots.length === 0 && <NoDepot />}
            {showsSplit && <SplitEditor split={split} total={total} onAdded={() => setError(null)} />}
            {from !== null && changed && <span className="hint">Gilt ab {formatMonth(from)}</span>}
          </fieldset>
        )}
        {opened !== null && asideTo !== null ? (
          <div className="dialog-actions" role="group" aria-label="Nur zur Seite legen">
            <ErrorMessage>{error}</ErrorMessage>
            <div className="field">
              <span id="aside-target-label">Auf Konto</span>
              <AccountSelect
                labelledBy="aside-target-label"
                value={asideTo}
                onChange={setAsideTo}
                empty="nicht in der App"
                exclude={String(opened.accountId)}
                roles={['SAVINGS']}
              />
            </div>
            <div className="dialog-buttons">
              <button type="button" onClick={() => setAsideTo(null)}>
                Zurück
              </button>
              <button
                type="button"
                className="primary"
                disabled={remove.isPending}
                onClick={() => void onlyAside(opened.itemKey, asideTo === '' ? null : Number(asideTo))}
              >
                Nur zur Seite legen
              </button>
            </div>
          </div>
        ) : (
          <div className="dialog-actions">
            <ErrorMessage>{error}</ErrorMessage>
            {opened !== null && isPlan && plan?.until == null && !onDepot ? (
              <button
                type="button"
                disabled={remove.isPending}
                onClick={() => {
                  if (savings.length > 1) {
                    // The saved values, not what was typed: only they stay
                    choose(stateOf(opened))
                    setDepotId(starts?.depotAccountId ? String(starts.depotAccountId) : '')
                    setAsideTo(String(savings[0].id))
                  } else {
                    void onlyAside(opened.itemKey, savings[0]?.id ?? null)
                  }
                }}
              >
                Nur zur Seite legen
              </button>
            ) : (
              <div />
            )}
            <div className="dialog-buttons">
              <button type="button" onClick={onClose}>
                Abbrechen
              </button>
              <button type="submit" className="primary" disabled={save.isPending}>
                Speichern
              </button>
            </div>
          </div>
        )}
      </form>
    </Dialog>
  )
}
