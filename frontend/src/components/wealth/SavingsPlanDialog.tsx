import { useState, type FormEvent } from 'react'
import { useBankAccounts } from '../../api/bankAccounts'
import { errorText } from '../../api/client'
import type { RhythmUnit } from '../../api/types'
import { useRemoveSavingsPlan, useSaveSavingsPlan, type AsideRate, type SavingRate, type SavingsPlan } from '../../api/wealth'
import { formatAmount, formatEuro, todayIso } from '../../format'
import { rhythmLabel } from '../../labels'
import { dayOfAnchor, nextTerm, weekdayOf } from '../../planning'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { NoDepot } from './AddWealthDialog'
import { parseDecimal } from './labels'
import { SplitEditor } from './SplitEditor'
import { useSplit } from './useSplit'

const WEEKDAYS = ['Montag', 'Dienstag', 'Mittwoch', 'Donnerstag', 'Freitag', 'Samstag', 'Sonntag']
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

/** The day of the month or the weekday of the first term. */
function dayOf(rate: SavingRate | null): string {
  if (!rate?.anchorDate) {
    return '1'
  }
  return String(rate.rhythmUnit === 'WEEK' ? weekdayOf(rate.anchorDate) : dayOfAnchor(rate.anchorDate).day)
}

/**
 * R80: name, amount, rhythm, day, account, depot and split of a savings plan in one dialog, saved together. With plan it
 * changes that one, with rate it invests a Sparrate, else it asks for a Sparrate of the plan (rates) or a new one.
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
  const fresh = plan === null && rate === null
  const [source, setSource] = useState<SavingRate | null>(plan ?? rate ?? rates[0] ?? null)
  const [name, setName] = useState(source?.name ?? 'Sparplan')
  const [amount, setAmount] = useState(source ? formatAmount(source.rate) : '')
  const [rhythm, setRhythm] = useState(rhythmOf(source))
  const [day, setDay] = useState(dayOf(source))
  const [accountId, setAccountId] = useState(source ? String(source.accountId) : '')
  const [depotId, setDepotId] = useState(plan?.depotAccountId ? String(plan.depotAccountId) : '')
  const split = useSplit((plan?.split ?? []).map((s) => ({ assetId: s.assetId, amount: formatAmount(s.amount) })))
  const [error, setError] = useState<string | null>(null)

  const total = parseDecimal(amount)
  const chosen = parseRhythm(rhythm)
  const account =
    accounts.find((a) => String(a.id) === accountId) ?? accounts.find((a) => a.defaultAccount) ?? accounts.find((a) => a.role !== 'DEPOT')
  // R80: a Sparrate on a depot account is invested already and goes to no other depot
  const onDepot = account?.role === 'DEPOT'
  const from = accounts.filter((a) => a.id === account?.id || (!a.archived && a.role !== 'DEPOT'))
  const depots = accounts.filter((a) => a.role === 'DEPOT' && (!a.archived || String(a.id) === depotId))
  const depot = depotId !== '' ? depotId : depots.length === 1 ? String(depots[0].id) : ''
  const rhythms = [...new Set(['MONTH:1', 'WEEK:1', rhythmOf(source)])]

  function choose(next: SavingRate | null) {
    setSource(next)
    setName(next?.name ?? 'Sparplan')
    setAmount(next ? formatAmount(next.rate) : '')
    setRhythm(rhythmOf(next))
    setDay(dayOf(next))
    setAccountId(next ? String(next.accountId) : '')
  }

  function chooseRhythm(next: string) {
    if (parseRhythm(next)?.unit !== chosen?.unit) {
      setDay(next === rhythmOf(source) ? dayOf(source) : '1')
    }
    setRhythm(next)
  }

  /** Unchanged, the first term stays; else it is the next such day, in the step of the rhythm. */
  function anchorDate(): string | null {
    if (chosen === null) {
      return null
    }
    const same = source !== null && rhythm === rhythmOf(source)
    if (same && source.anchorDate !== null && day === dayOf(source)) {
      return source.anchorDate
    }
    const today = todayIso()
    return nextTerm(chosen.unit, chosen.count, Number(day), (same && source.anchorDate) || today, today)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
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
    const checked = split.check(total)
    if ('error' in checked) {
      setError(checked.error)
      return
    }
    try {
      await save.mutateAsync({
        change: plan !== null,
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
  }

  async function onlyAside(itemKey: string) {
    try {
      await remove.mutateAsync(itemKey)
      onDone('Die Sparrate bleibt im Plan.')
    } catch (e) {
      setError(errorText(e, 'Der Sparplan konnte nicht geändert werden.'))
    }
  }

  return (
    <Dialog title={plan ? 'Sparplan ändern' : rate ? 'Sparrate investieren' : 'Neuer Sparplan'} onClose={onClose}>
      <form onSubmit={(e) => void submit(e)} className="booking-form" noValidate>
        {fresh && rates.length > 0 && (
          <fieldset className="radio-group w-rates">
            <legend>Welche Sparrate?</legend>
            {rates.map((r) => (
              <label key={r.itemKey}>
                <input type="radio" name="rate" checked={source?.itemKey === r.itemKey} onChange={() => choose(r)} />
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
              {from.map((a) => (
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
        <SplitEditor split={split} total={total} />
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          {plan !== null && !onDepot ? (
            <button type="button" disabled={remove.isPending} onClick={() => void onlyAside(plan.itemKey)}>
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
      </form>
    </Dialog>
  )
}
